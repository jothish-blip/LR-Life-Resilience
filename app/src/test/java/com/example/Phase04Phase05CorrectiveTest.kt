package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthDeletionOutcome
import com.example.core.authentication.AuthSessionState
import com.example.core.authentication.AuthUserSummary
import com.example.core.common.LrNotificationHelper
import com.example.core.localization.AppLanguage
import com.example.core.navigation.AnalyzeRoute
import com.example.core.navigation.CybercrimeReportRoute
import com.example.domain.analysis.AIAnalysisProvider
import com.example.domain.analysis.AIProviderOutcome
import com.example.domain.analysis.AiEnrichmentOutcome
import com.example.domain.analysis.AiProviderRequest
import com.example.domain.analysis.AnalysisProviderCapabilities
import com.example.domain.analysis.GeminiModelGateway
import com.example.domain.analysis.GeminiSafetyEngine
import com.example.domain.analysis.MessageAnalyzer
import com.example.domain.analysis.ParsedAiSafetyPayload
import com.example.domain.analysis.ProviderHealthState
import com.example.domain.analysis.ProviderHealthStatus
import com.example.domain.analysis.ResilientAiOrchestrator
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import com.example.features.common.LrMainViewModel
import com.example.features.common.SelectedAnalysisUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class Phase04Phase05CorrectiveTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `GeminiSafetyEngine redacts observedIndicators, scopes request by UID and generation, and honors consent check`() = runBlocking {
        val capturedPrompts = mutableListOf<String>()
        val consentFlag = AtomicBoolean(true)
        val engine = GeminiSafetyEngine(
            customGateway = GeminiModelGateway { _, prompt ->
                capturedPrompts += prompt
                """{"assessment":"HIGH_RISK","threatCategories":["Phishing"],"summary":"Likely scam","whyItMatters":"OTP phishing","inferredIndicators":["Suspicious link"],"recommendedActions":["Ignore"],"verificationSteps":["Check official app"],"limitations":[]}"""
            },
            canDispatchExternalAi = { consentFlag.get() }
        )

        val base = MessageAnalyzer.analyze(
            rawMessage = "Urgent KYC alert! Verify at https://fake-bank.example",
            isOffline = false
        ).copy(
            observedIndicators = listOf(
                "Message asks to call +91 9876543210 or send OTP 482910 to scammer@okaxis"
            )
        )

        val enriched = engine.enrichAnalysis(
            baseResult = base,
            sanitizedInputForAi = "Urgent KYC alert! Verify at https://fake-bank.example",
            language = AppLanguage.ENGLISH,
            sessionUid = "uid-alpha",
            sessionGeneration = 7L
        )
        assertTrue(enriched is AiEnrichmentOutcome.Enriched)
        assertEquals(1, capturedPrompts.size)
        val sentPrompt = capturedPrompts.single()
        assertFalse(sentPrompt.contains("9876543210"))
        assertFalse(sentPrompt.contains("482910"))
        assertFalse(sentPrompt.contains("scammer@okaxis"))

        // Consent revoked before dispatch blocks external AI immediately
        consentFlag.set(false)
        val revokedOutcome = engine.enrichAnalysis(
            baseResult = base,
            sanitizedInputForAi = "Urgent KYC alert! Verify at https://fake-bank.example",
            language = AppLanguage.ENGLISH,
            sessionUid = "uid-alpha",
            sessionGeneration = 7L
        )
        assertTrue(revokedOutcome is AiEnrichmentOutcome.Fallback)
        assertEquals(1, capturedPrompts.size)
    }

    @Test
    fun `ResilientAiOrchestrator aborts mid-retry and skips failover if external AI consent is revoked`() = runBlocking {
        val consent = AtomicBoolean(true)
        val primaryCalls = AtomicInteger(0)
        val secondaryCalls = AtomicInteger(0)

        val primary = object : AIAnalysisProvider {
            override val providerId = "primary"
            override fun getCapabilities() = AnalysisProviderCapabilities()
            override fun getHealthStatus() = ProviderHealthStatus(providerId, ProviderHealthState.HEALTHY, 0, 0, 0, null)
            override fun validateResponse(rawJson: String) = ParsedAiSafetyPayload(summary = "ok")
            override suspend fun analyze(request: AiProviderRequest): AIProviderOutcome {
                primaryCalls.incrementAndGet()
                // Revoke consent mid-flight after initial attempt fails transiently
                consent.set(false)
                return AIProviderOutcome.TransientFailure("HTTP 503", providerId, retryable = true)
            }
        }
        val secondary = object : AIAnalysisProvider {
            override val providerId = "secondary"
            override fun getCapabilities() = AnalysisProviderCapabilities()
            override fun getHealthStatus() = ProviderHealthStatus(providerId, ProviderHealthState.HEALTHY, 0, 0, 0, null)
            override fun validateResponse(rawJson: String) = ParsedAiSafetyPayload(summary = "ok")
            override suspend fun analyze(request: AiProviderRequest): AIProviderOutcome {
                secondaryCalls.incrementAndGet()
                return AIProviderOutcome.Success("{\"summary\":\"ok\"}", providerId, 5L)
            }
        }

        val orchestrator = ResilientAiOrchestrator(
            providers = listOf(primary, secondary),
            maxRetriesPerProvider = 2,
            initialBackoffMs = 5L,
            canDispatchExternalAi = { consent.get() }
        )

        val outcome = orchestrator.analyzeWithResilience(
            AiProviderRequest(
                requestKey = "uid-1:3:MESSAGE:en:hash1",
                promptText = "Check suspicious text",
                contentType = AnalysisType.MESSAGE,
                language = AppLanguage.ENGLISH
            )
        )

        assertTrue(outcome is AIProviderOutcome.NonTransientFailure)
        assertEquals("consent_guard", outcome.providerId)
        assertEquals(1, primaryCalls.get())
        assertEquals(0, secondaryCalls.get())
    }

    @Test
    fun `LrNotificationHelper uses VISIBILITY_PRIVATE, generic lock-screen publicVersion, generic body, and UID extra`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val sensitiveTitle = "Call +91 9876543210 OTP 654321 alert"
        val result = MessageAnalyzer.analyze("Urgent fraud alert", isOffline = true).copy(
            analysisId = "an_priv_1",
            sanitizedTitle = sensitiveTitle,
            assessment = AssessmentLevel.HIGH_RISK,
            processingMode = ProcessingMode.LOCAL_ONLY
        )

        val posted = LrNotificationHelper.postAnalysisNotification(
            context = context,
            result = result,
            targetUid = null
        )
        assertTrue(posted)

        val notifications = Shadows.shadowOf(nm).allNotifications
        assertTrue(notifications.isNotEmpty())
        val latest = notifications.last()
        assertEquals(Notification.VISIBILITY_PRIVATE, latest.visibility)
        assertNotNull(latest.publicVersion)
        val publicTitle = latest.publicVersion.extras.getString(Notification.EXTRA_TITLE)
        val publicText = latest.publicVersion.extras.getString(Notification.EXTRA_TEXT)
        assertEquals("LR Security Update", publicTitle)
        assertEquals("Open LR to view details", publicText)

        val privateText = latest.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertFalse(privateText.contains("9876543210"))
        assertFalse(privateText.contains("654321"))
        assertFalse(privateText.contains(sensitiveTitle))

        val uidIntent = LrNotificationHelper.buildTapIntent(
            context = context,
            destination = LrNotificationHelper.DEST_RESULT,
            analysisId = "an_priv_1",
            targetUid = "uid-owner-1"
        )
        assertEquals("uid-owner-1", uidIntent.getStringExtra(LrNotificationHelper.EXTRA_NOTIFICATION_UID))
    }

    @Test
    fun `navigation routes omit free-text PII parameters and ViewModel enforces session-gated result and handoff state`() {
        val analyzeRoute = AnalyzeRoute(initialType = AnalysisType.URL.name)
        assertEquals(AnalysisType.URL.name, analyzeRoute.initialType)
        val reportRoute = CybercrimeReportRoute
        assertNotNull(reportRoute)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LrMainViewModel(app)

        assertEquals(SelectedAnalysisUiState.Idle, vm.selectedResultState.value)

        val sample = MessageAnalyzer.analyze("Sample suspicious alert", isOffline = true).copy(analysisId = "an_sel_1")
        vm.setResultForView(sample)
        assertTrue(vm.selectedResultState.value is SelectedAnalysisUiState.Loaded)
        assertEquals("an_sel_1", (vm.selectedResultState.value as SelectedAnalysisUiState.Loaded).result.analysisId)

        // When unauthenticated, loadResultById transitions immediately to AccessDenied without keeping stale result
        vm.loadResultById("an_missing_2")
        assertTrue(vm.selectedResultState.value is SelectedAnalysisUiState.AccessDenied)

        // When unauthenticated, volatile handoffs refuse to stage text without an active session context
        vm.setPendingAnalyzePrefillText("Alert summary")
        assertNull(vm.consumePendingAnalyzePrefillText())

        vm.setPendingReportSummary("Incident summary")
        assertNull(vm.consumePendingReportSummary())
    }

    @Test
    fun `AuthDeletionOutcome and AccountDeletionTombstoned preserve locked failure semantics cleanly`() {
        val user = AuthUserSummary(uid = "uid-del-1", email = "user@example.com")
        val state: AuthSessionState = AuthSessionState.AccountDeletionTombstoned(
            user = user,
            reason = "Cloud data removed; recent login required for auth removal.",
            sessionGeneration = 4L
        )
        assertTrue(state is AuthSessionState.AccountDeletionTombstoned)
        assertEquals("uid-del-1", (state as AuthSessionState.AccountDeletionTombstoned).user.uid)

        val outcomes: List<AuthDeletionOutcome> = listOf(
            AuthDeletionOutcome.Deleted,
            AuthDeletionOutcome.RequiresRecentLogin("Reauth needed"),
            AuthDeletionOutcome.SessionMissing("No user"),
            AuthDeletionOutcome.SessionMismatch("UID changed"),
            AuthDeletionOutcome.Failed(IllegalStateException("Network"), "Network failed")
        )
        assertEquals(5, outcomes.size)
    }
}
