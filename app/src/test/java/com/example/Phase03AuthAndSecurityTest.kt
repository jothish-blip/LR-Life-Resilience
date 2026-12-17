package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthValidators
import com.example.core.authentication.PhoneCodeStartResult
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.RemoteConfigHelper
import com.example.core.security.AppCheckHelper
import com.example.core.security.AppCheckProviderKind
import com.example.core.security.AppCheckStatus
import com.example.data.local.LrDatabase
import com.example.data.model.CloudUserProfile
import com.example.data.remote.CloudUserRepository
import com.example.data.remote.ProfilePhotoManager
import com.example.data.repository.LegacyMigrationExecutionResult
import com.example.data.repository.LegacyRoomMigrationManager
import com.example.data.repository.LrRepository
import com.example.domain.analysis.MessageAnalyzer
import com.example.features.common.LrMainViewModel
import com.google.firebase.auth.FirebaseAuthException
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase03AuthAndSecurityTest {

    @Test
    fun `LR-SEC-001 viewModel initializes with safe unloaded local-only preferences and resets on signOut`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LrMainViewModel(app)

        assertFalse(vm.cloudPreferencesLoaded.value)
        assertFalse(vm.preferences.value.onboardingCompleted)
        assertTrue(vm.preferences.value.localOnlyProcessing)
        assertFalse(vm.preferences.value.aiAssistedAnalysis)
        assertFalse(vm.preferences.value.externalAiConsentGranted)
        assertFalse(vm.preferences.value.saveAnalysisHistory)

        vm.signOut()

        assertFalse(vm.cloudPreferencesLoaded.value)
        assertFalse(vm.preferences.value.aiAssistedAnalysis)
        assertFalse(vm.preferences.value.saveAnalysisHistory)
        assertNull(vm.cloudProfile.value)
        assertTrue(vm.allActivity.value.isEmpty())
        assertTrue(vm.trustedContacts.value.isEmpty())
    }

    @Test
    fun `LR-SEC-005 app check permits external AI only when provider installed and token attestation verified`() {
        AppCheckHelper.resetForTest()
        assertFalse(AppCheckHelper.isExternalAiPermitted())

        AppCheckHelper.setStatusForTest(
            AppCheckStatus(
                isProviderInstalled = true,
                providerKind = AppCheckProviderKind.DEBUG,
                tokenAttestationVerified = false
            )
        )
        assertFalse(AppCheckHelper.isExternalAiPermitted())

        AppCheckHelper.setStatusForTest(
            AppCheckStatus(
                isProviderInstalled = true,
                providerKind = AppCheckProviderKind.DEBUG,
                tokenAttestationVerified = true
            )
        )
        assertTrue(AppCheckHelper.isExternalAiPermitted())
        AppCheckHelper.resetForTest()
    }

    @Test
    fun `LR-SEC-006 terminateAndClearFirestoreCache resets cached firestore singleton cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val firstInstance = FirebaseProvider.firestore(context)
        val clearResult = kotlinx.coroutines.runBlocking {
            FirebaseProvider.terminateAndClearFirestoreCache(context)
        }
        assertTrue(clearResult.isSuccess)
        val secondInstance = FirebaseProvider.firestore(context)
        assertTrue(firstInstance !== secondInstance)
    }

    @Test
    fun `LR-SEC-007 spark hard locks disable paid cloud storage uploads, functions, and live SMS remote config flags`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snapshot = RemoteConfigHelper.resolveSnapshot(
            rawValues = mapOf(
                RemoteConfigHelper.KEY_PHONE_OTP_LIVE_SMS_ENABLED to true,
                RemoteConfigHelper.KEY_PROFILE_PHOTO_UPLOAD_ENABLED to true,
                RemoteConfigHelper.KEY_CLOUD_FUNCTIONS_DELETION_ENABLED to true
            ),
            activatedFromServer = true
        )

        assertFalse(snapshot.phoneOtpLiveSmsEnabled)
        assertFalse(snapshot.profilePhotoUploadEnabled)
        assertFalse(snapshot.cloudFunctionsDeletionEnabled)

        var functionsBlocked = false
        try {
            FirebaseProvider.functions(context)
        } catch (_: UnsupportedOperationException) {
            functionsBlocked = true
        }
        assertTrue(functionsBlocked)

        val photoUploadRes = ProfilePhotoManager(context).uploadAvatarBytes("uid-1", byteArrayOf(1, 2, 3))
        assertTrue(photoUploadRes.isFailure)
        assertTrue(photoUploadRes.exceptionOrNull() is UnsupportedOperationException)
    }

    @Test
    fun `LR-SEC-008 phone verification fails closed outside configured auth emulator`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AuthRepository(context)
        val startResult = repo.startPhoneNumberVerification(context, "+919876543210")

        assertTrue(startResult is PhoneCodeStartResult.Failed)
        val failed = startResult as PhoneCodeStartResult.Failed
        assertFalse(failed.requiresConsoleActivation)
        assertTrue(failed.message.contains("Spark", ignoreCase = true) || failed.message.contains("emulator", ignoreCase = true))
    }

    @Test
    fun `LR-SEC-009 legacy unowned Room records are quarantined on device and never uploaded`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "lr_safety_database.db"
        context.deleteDatabase(dbName)

        val legacyDb = Room.databaseBuilder(context, LrDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val legacyRepo = LrRepository(legacyDb, TestCryptoEngine())
        legacyRepo.saveAnalysisResult(
            MessageAnalyzer.analyze("Urgent KYC verify at https://fake.example", isOffline = true)
        )
        legacyDb.close()

        val manager = LegacyRoomMigrationManager(context, CloudUserRepository(context))
        val res = manager.migrateWithConsent("uid-user-a")
        assertTrue(res is LegacyMigrationExecutionResult.QuarantinedUnowned)
        assertEquals(1, (res as LegacyMigrationExecutionResult.QuarantinedUnowned).localItems)

        // Clean up local test DB
        manager.deleteLegacyWithoutUpload()
    }

    @Test
    fun `password confirmation, adult age 18 to 120 validators, and CloudUserProfile age serialization enforce rules`() {
        assertNotNull(AuthValidators.validatePasswordConfirmation("StrongPass1", ""))
        assertNotNull(AuthValidators.validatePasswordConfirmation("StrongPass1", "Different1"))
        assertNull(AuthValidators.validatePasswordConfirmation("StrongPass1", "StrongPass1"))

        assertEquals("You must be at least 18 years old to register an LR account.", AuthValidators.validateAdultAgeYears("17").second)
        assertEquals("Enter an age between 18 and 120.", AuthValidators.validateAdultAgeYears("121").second)
        assertEquals("Enter a valid whole number for age.", AuthValidators.validateAdultAgeYears("abc").second)
        assertEquals(18, AuthValidators.validateAdultAgeYears("18").first)
        assertEquals(120, AuthValidators.validateAdultAgeYears("120").first)

        val profile = CloudUserProfile(
            uid = "uid-age-test",
            firstName = "Asha",
            lastName = "Rao",
            age = 31,
            ageEligible = true,
            stateOrRegion = "Telangana",
            profession = "Educator",
            onboardingCompleted = true
        )
        val payload = profile.toCreateMap()
        assertEquals(31, payload["age"])
        assertEquals(true, payload["ageEligible"])
    }

    @Test
    fun `anti-enumeration auth error messages stay uniform across wrong password, missing user, and invalid credential`() {
        val wrongPw = FirebaseProvider.classifyAuthException(
            FirebaseAuthException("ERROR_WRONG_PASSWORD", "Bad password")
        )
        val noUser = FirebaseProvider.classifyAuthException(
            FirebaseAuthException("ERROR_USER_NOT_FOUND", "No user")
        )
        val badCred = FirebaseProvider.classifyAuthException(
            FirebaseAuthException("ERROR_INVALID_CREDENTIAL", "Bad cred")
        )
        assertEquals(wrongPw, noUser)
        assertEquals(noUser, badCred)

        val disabledMsg = FirebaseProvider.classifyAuthException(
            FirebaseAuthException("ERROR_USER_DISABLED", "Account disabled")
        )
        assertTrue(disabledMsg.contains("disabled", ignoreCase = true))
    }
}
