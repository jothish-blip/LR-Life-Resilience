package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthValidators
import com.example.core.firebase.FirebaseProvider
import com.example.core.localization.AppLanguage
import com.example.data.local.DevicePreferencesRepository
import com.example.data.local.LrDatabase
import com.example.data.model.CloudAnalysisRecord
import com.example.data.model.CloudIncidentReport
import com.example.data.model.CloudTrustedContact
import com.example.data.model.CloudUserProfile
import com.example.data.remote.CloudUserRepository
import com.example.data.remote.ProfilePhotoManager
import com.example.data.repository.LegacyMigrationExecutionResult
import com.example.data.repository.LegacyRoomMigrationManager
import com.example.data.repository.LrRepository
import com.example.domain.analysis.MessageAnalyzer
import com.example.domain.model.TrustedContact
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Cycle02AuthAndCloudTest {

    @Test
    fun `phone E164 normalization handles India defaults and rejects invalid strings`() {
        assertEquals("+919876543210", AuthValidators.normalizePhoneToE164("9876543210"))
        assertEquals("+919876543210", AuthValidators.normalizePhoneToE164("09876543210"))
        assertEquals("+919876543210", AuthValidators.normalizePhoneToE164("+91 98765-43210"))
        assertEquals("+14155552671", AuthValidators.normalizePhoneToE164("+1 415 555 2671"))
        assertNull(AuthValidators.normalizePhoneToE164("123"))
        assertNull(AuthValidators.normalizePhoneToE164("not-a-phone"))
    }

    @Test
    fun `email and password validators enforce minimum strength and cooldown math`() {
        assertTrue(AuthValidators.isValidEmail("alice.smith+lr@example.co.in"))
        assertFalse(AuthValidators.isValidEmail("missing-at.com"))

        assertNotNull(AuthValidators.validatePassword("short"))
        assertNotNull(AuthValidators.validatePassword("lowercase1"))
        assertNotNull(AuthValidators.validatePassword("UppercaseOnly"))
        assertNull(AuthValidators.validatePassword("StrongPass1"))

        assertEquals(0, AuthValidators.remainingCooldownSeconds(1000L, 1000L))
        assertEquals(5, AuthValidators.remainingCooldownSeconds(6000L, 1500L))
    }

    @Test
    fun `cloud analysis map omits id field and strips OTPs tokens and PII`() {
        val raw = MessageAnalyzer.analyze(
            "Share OTP 482910 or UPI PIN 4455 at https://fake.example/?token=secretToken123 for +91 9876543210",
            isOffline = true
        ).copy(
            extractedArtifacts = listOf("https://fake.example/?token=secretToken123"),
            technicalDetails = "Sender +91 9876543210 token=secretToken123",
            isSaved = true
        )

        val createMap = CloudAnalysisRecord.toCreateMap(raw)
        assertFalse(createMap.containsKey("id"))
        assertEquals(true, createMap["saved"])
        assertFalse(createMap.containsKey("isSaved"))
        assertFalse(createMap["summary"].toString().contains("482910"))
        assertFalse(createMap["technicalDetails"].toString().contains("secretToken123"))
        assertFalse(createMap["technicalDetails"].toString().contains("9876543210"))
    }

    @Test
    fun `cloud user profile map strips null optionals and computes initials cleanly`() {
        val profile = CloudUserProfile(
            uid = "uid-abc",
            firstName = "Asha",
            lastName = "Rao",
            ageEligible = true,
            country = "India",
            stateOrRegion = "Telangana",
            cityOrTown = null,
            preferredLanguage = "te",
            profession = "Educator",
            discoverySource = null,
            photoStoragePath = null,
            photoDownloadUrl = null,
            linkedProviders = listOf("google.com"),
            onboardingCompleted = true,
            privacyAcknowledged = true,
            aiConsentGranted = false
        )
        assertEquals("Asha Rao", profile.fullName)
        assertEquals("AR", profile.initials)

        val map = profile.toCreateMap()
        assertFalse(map.containsKey("cityOrTown"))
        assertFalse(map.containsKey("discoverySource"))
        assertFalse(map.containsKey("photoStoragePath"))
        assertFalse(map.containsKey("photoDownloadUrl"))
        assertTrue(map.containsKey("onboardingCompleted"))
    }

    @Test
    fun `cloud incident report and trusted contact maps obey schema parity rules`() {
        val reportMap = CloudIncidentReport.toCreateMap(
            title = "UPI Scam",
            category = "Financial",
            rawNotes = "Shared OTP 998877 to +91 9876543210",
            referenceNumber = null
        )
        assertFalse(reportMap.containsKey("id"))
        assertFalse(reportMap.containsKey("referenceNumber"))
        assertFalse(reportMap["sanitizedSummary"].toString().contains("998877"))
        assertFalse(reportMap["sanitizedSummary"].toString().contains("9876543210"))

        val contactMap = CloudTrustedContact.toCreateMap(
            TrustedContact(name = "Meera", phoneOrHandle = "+91 9000000001", relationship = "Mother", addedAt = 1234L)
        )
        assertFalse(contactMap.containsKey("id"))
        assertEquals("Meera", contactMap["name"])
    }

    @Test
    fun `device preferences repository stores only non account theme and language`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DevicePreferencesRepository(context)
        repo.setThemeMode(ThemeMode.DARK)
        repo.setLanguage(AppLanguage.TELUGU)

        val settings = repo.settings.first()
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals(AppLanguage.TELUGU, settings.language)

        // Confirm legacy DB does not exist by default in clean cloud-only runs
        val manager = LegacyRoomMigrationManager(context, CloudUserRepository(context))
        assertFalse(manager.hasLegacyDatabaseFile())
    }

    @Test
    fun `legacy room migration deletes database cleanly only when explicitly triggered`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "lr_safety_database.db"
        context.deleteDatabase(dbName)

        val legacyDb = Room.databaseBuilder(context, LrDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val legacyRepo = LrRepository(legacyDb, TestCryptoEngine())
        legacyRepo.saveAnalysisResult(
            MessageAnalyzer.analyze("Urgent KYC click https://fake-bank.example", isOffline = true)
        )
        legacyDb.close()

        val cloudRepo = CloudUserRepository(context)
        val manager = LegacyRoomMigrationManager(context, cloudRepo)
        assertTrue(manager.hasLegacyDatabaseFile())
        val summary = manager.inspectLegacySummary()
        assertTrue(summary.hasLegacyData)
        assertEquals(1, summary.analysisCount)

        // Deleting without upload removes DB file cleanly
        val delResult = manager.deleteLegacyWithoutUpload()
        assertTrue(delResult is LegacyMigrationExecutionResult.DeletedWithoutUpload)
        assertFalse(File(context.getDatabasePath(dbName).absolutePath).exists())
    }

    @Test
    fun `profile photo preparation crops square and produces bounded JPEG bytes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val photoManager = ProfilePhotoManager(context)
        val rectBitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        val bytes = photoManager.prepareSquareExifStrippedJpeg(rectBitmap)
        rectBitmap.recycle()

        assertTrue(bytes.size in 100..(512 * 1024))
        // JPEG magic bytes FF D8
        assertEquals(0xFF.toByte(), bytes[0])
        assertEquals(0xD8.toByte(), bytes[1])
    }

    @Test
    fun `firebase auth 17006 and recaptcha enterprise errors map cleanly to console setup guidance`() {
        val (smsMsg, smsConsole) = FirebaseProvider.classifyRawAuthFailure(
            null,
            "SMS verification code request failed: unknown status code: 17006 null"
        )
        assertTrue(smsConsole)
        assertTrue(smsMsg.contains("Firebase Console", ignoreCase = true))

        val (recaptchaMsg, recaptchaConsole) = FirebaseProvider.classifyRawAuthFailure(
            null,
            "Failed to initialize reCAPTCHA config: No Recaptcha Enterprise siteKey configured for tenant/project *"
        )
        assertTrue(recaptchaConsole)
        assertTrue(recaptchaMsg.contains("reCAPTCHA", ignoreCase = true))

        val (_, opNotAllowedConsole) = FirebaseProvider.classifyRawAuthFailure("ERROR_OPERATION_NOT_ALLOWED", null)
        assertTrue(opNotAllowedConsole)
    }
}
