package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthOperationOutcome
import com.example.core.authentication.AuthProviderActivationState
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.EmailLinkAuthValidator
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.RemoteConfigHelper
import com.example.core.security.AppCheckHelper
import com.example.data.repository.DisabledCloudSyncGateway
import com.example.data.repository.toSanitizedCloudPayload
import com.example.domain.analysis.GeminiModelConfig
import com.example.domain.analysis.MessageAnalyzer
import com.google.firebase.firestore.MemoryCacheSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase02InfrastructureTest {

    @Test
    fun `remote config defaults preserve Spark zero-cost policy and reject unauthorized model overrides`() {
        RemoteConfigHelper.resetForTest()
        val defaults = RemoteConfigHelper.snapshot.value

        assertTrue(defaults.cloudSyncEnabled)
        assertTrue(defaults.aiAssistedFeatureFlag)
        assertEquals(GeminiModelConfig.PRIMARY_MODEL_NAME, defaults.primaryGeminiModel)
        assertEquals(GeminiModelConfig.FALLBACK_MODEL_NAME, defaults.fallbackGeminiModel)
        assertFalse(defaults.profilePhotoUploadEnabled)
        assertFalse(defaults.cloudFunctionsDeletionEnabled)
        assertFalse(defaults.phoneOtpLiveSmsEnabled)
        assertTrue(defaults.googleAuthEnabled)

        val hardened = RemoteConfigHelper.resolveSnapshot(
            rawValues = mapOf(
                RemoteConfigHelper.KEY_PRIMARY_GEMINI_MODEL to "gemini-paid-enterprise-ultra",
                RemoteConfigHelper.KEY_FALLBACK_GEMINI_MODEL to "gpt-4o",
                RemoteConfigHelper.KEY_MAINTENANCE_BANNER to "Scheduled\u0000Notice",
                RemoteConfigHelper.KEY_MIN_SUPPORTED_VERSION_CODE to -5L,
                "disableRedaction" to true,
                "bypassAppCheck" to true
            ),
            activatedFromServer = true
        )

        assertEquals(GeminiModelConfig.PRIMARY_MODEL_NAME, hardened.primaryGeminiModel)
        assertEquals(GeminiModelConfig.FALLBACK_MODEL_NAME, hardened.fallbackGeminiModel)
        assertEquals("Scheduled Notice", hardened.maintenanceBanner)
        assertEquals(1L, hardened.minSupportedVersionCode)
        assertTrue(hardened.lastFetchActivatedFromServer)
    }

    @Test
    fun `firebase provider enforces single named database, memory cache, and debug emulator guard`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbId = context.getString(R.string.firestore_database_id)
        assertEquals("ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad", dbId)

        val db = FirebaseProvider.firestore(context)
        assertTrue(db.firestoreSettings.cacheSettings is MemoryCacheSettings)
        assertEquals(BuildConfig.DEBUG, FirebaseProvider.isEmulatorAllowedInCurrentBuild())

        var threwOnRemoteHost = false
        try {
            FirebaseProvider.configureEmulatorForDebugOnly(context, host = "malicious.example.com")
        } catch (_: IllegalArgumentException) {
            threwOnRemoteHost = true
        }
        assertTrue(threwOnRemoteHost)
    }

    @Test
    fun `auth repository validates HTTPS email-link settings and classifies provider readiness honestly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AuthRepository(context)

        assertTrue(EmailLinkAuthValidator.isAllowedContinueUrl(AuthRepository.DEFAULT_EMAIL_LINK_CONTINUE_URL))
        assertFalse(EmailLinkAuthValidator.isAllowedContinueUrl("http://insecure.example.com/link"))
        assertFalse(EmailLinkAuthValidator.isAllowedContinueUrl("https://bad url/link"))

        val actionSettings = repo.buildEmailLinkActionCodeSettings(AuthRepository.DEFAULT_EMAIL_LINK_CONTINUE_URL)
        assertEquals(AuthRepository.DEFAULT_EMAIL_LINK_CONTINUE_URL, actionSettings.url)
        assertTrue(actionSettings.canHandleCodeInApp())

        val badEmailRes = repo.sendSignInEmailLink("invalid-email")
        assertTrue(badEmailRes is AuthOperationOutcome.Failure)

        val badLinkRes = repo.sendSignInEmailLink("user@example.com", "http://not-https.example.com")
        assertTrue(badLinkRes is AuthOperationOutcome.Failure)
        assertTrue((badLinkRes as AuthOperationOutcome.Failure).requiresConsoleActivation)

        assertFalse(repo.isSignInWithEmailLink(""))

        val catalog = repo.getProviderReadinessCatalog()
        assertEquals(5, catalog.size)
        val google = catalog.first { it.providerId == "google.com" }
        val phone = catalog.first { it.providerId == "phone" }
        val microsoft = catalog.first { it.providerId == "microsoft.com" }
        val emailLink = catalog.first { it.providerId == "emailLink" }

        assertEquals(AuthProviderActivationState.ACTIVE_PROVISIONED, google.state)
        assertEquals(AuthProviderActivationState.DEFERRED_BILLING_REQUIRED, phone.state)
        assertFalse(phone.freeTierCompatible)
        assertTrue(microsoft.freeTierCompatible)
        assertTrue(emailLink.freeTierCompatible)
    }

    @Test
    fun `disabled cloud sync gateway fails closed on every remote operation`() = runTest {
        val sample = MessageAnalyzer.analyze("Verify bank KYC now", isOffline = true)
        val payload = sample.toSanitizedCloudPayload()

        assertFalse(DisabledCloudSyncGateway.isCloudSyncConfigured())
        assertTrue(DisabledCloudSyncGateway.pushSanitizedAnalysisRecord("uid-1", payload).isFailure)
        assertTrue(DisabledCloudSyncGateway.pullSanitizedAnalysisRecords("uid-1").isFailure)
        assertTrue(DisabledCloudSyncGateway.pushTrustedContacts("uid-1", emptyList()).isFailure)
        assertTrue(DisabledCloudSyncGateway.deleteAllRemoteUserData("uid-1").isFailure)
    }

    @Test
    fun `app check blocks external AI when provider is not installed`() {
        AppCheckHelper.resetForTest()
        assertFalse(AppCheckHelper.isExternalAiPermitted())
    }
}
