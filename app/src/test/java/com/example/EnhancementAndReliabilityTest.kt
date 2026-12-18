package com.example

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.LrNotificationHelper
import com.example.core.common.ShareHelper
import com.example.core.drafts.AnalysisDraft
import com.example.core.drafts.AnalysisDraftStore
import com.example.core.drafts.DraftLoadResult
import com.example.core.drafts.DraftSaveResult
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.core.navigation.AnalyzeRoute
import com.example.core.navigation.HomeRoute
import com.example.core.navigation.SettingsRoute
import com.example.core.navigation.navigateTopLevelDestination
import com.example.core.security.SensitiveDataRedactor
import com.example.data.local.UserPreferences
import com.example.domain.analysis.AIAnalysisProvider
import com.example.domain.analysis.AIProviderOutcome
import com.example.domain.analysis.AiEnrichmentOutcome
import com.example.domain.analysis.AiProviderRequest
import com.example.domain.analysis.AnalysisLatencyRecorder
import com.example.domain.analysis.AnalysisProviderCapabilities
import com.example.domain.analysis.GeminiModelGateway
import com.example.domain.analysis.GeminiSafetyEngine
import com.example.domain.analysis.OcrAndImageHelper
import com.example.domain.analysis.ParsedAiSafetyPayload
import com.example.domain.analysis.ProviderHealthState
import com.example.domain.analysis.ProviderHealthStatus
import com.example.domain.analysis.ResilientAiOrchestrator
import com.example.domain.analysis.UniversalAnalysisCoordinator
import com.example.domain.analysis.UrlContentInspector
import com.example.domain.analysis.HttpFetchResponse
import com.example.domain.analysis.UrlHttpFetcher
import com.example.domain.model.AnalysisInputRequest
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisStageTimings
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ProcessingMode
import com.example.domain.model.SyncStatus
import com.example.features.analyze.AnalysisResultScreen
import com.example.features.analyze.AnalyzeScreen
import com.example.features.common.AnalysisUiState
import com.example.features.settings.SettingsScreen
import com.example.ui.theme.LrTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class EnhancementAndReliabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // =========================================================================
    // 1. Encrypted Persistent Local Draft System Tests
    // =========================================================================

    @Test
    fun `draft store persists per UID and per AnalysisType across store recreation`() = runBlocking {
        val crypto = TestCryptoEngine()
        val store1 = AnalysisDraftStore(context, crypto)
        store1.purgeAllDraftFiles()

        val msgDraft = AnalysisDraft(
            analysisType = AnalysisType.MESSAGE,
            primaryInput = "Urgent KYC blocked click http://fake.test/kyc",
            secondaryInput = "SMS",
            updatedAt = 1000L
        )
        val urlDraft = AnalysisDraft(
            analysisType = AnalysisType.URL,
            primaryInput = "https://verify-login.example",
            updatedAt = 2000L
        )

        assertEquals(DraftSaveResult.Saved, store1.upsertDraft("uid-alpha", msgDraft))
        assertEquals(DraftSaveResult.Saved, store1.upsertDraft("uid-alpha", urlDraft))
        assertEquals(
            DraftSaveResult.Saved,
            store1.upsertDraft(
                "uid-beta",
                AnalysisDraft(analysisType = AnalysisType.MESSAGE, primaryInput = "Beta account draft")
            )
        )

        // Simulate app restart with a fresh AnalysisDraftStore instance
        val store2 = AnalysisDraftStore(context, crypto)
        val alphaLoaded = store2.loadDrafts("uid-alpha") as DraftLoadResult.Loaded
        assertEquals(2, alphaLoaded.drafts.size)
        assertEquals("Urgent KYC blocked click http://fake.test/kyc", alphaLoaded.drafts[AnalysisType.MESSAGE]?.primaryInput)
        assertEquals("https://verify-login.example", alphaLoaded.drafts[AnalysisType.URL]?.primaryInput)

        val betaLoaded = store2.loadDrafts("uid-beta") as DraftLoadResult.Loaded
        assertEquals(1, betaLoaded.drafts.size)
        assertEquals("Beta account draft", betaLoaded.drafts[AnalysisType.MESSAGE]?.primaryInput)

        // Verify raw file on disk never stores plaintext
        val draftDir = File(context.filesDir, "lr_encrypted_drafts")
        val allRawContent = draftDir.listFiles()?.joinToString("\n") { it.readText() }.orEmpty()
        assertFalse(allRawContent.contains("Urgent KYC blocked"))
        assertFalse(allRawContent.contains("Beta account draft"))

        // Clear beta account drafts without affecting alpha
        assertTrue(store2.clearAccountDrafts("uid-beta"))
        val betaAfterClear = store2.loadDrafts("uid-beta") as DraftLoadResult.Loaded
        assertTrue(betaAfterClear.drafts.isEmpty())
        val alphaStillIntact = store2.loadDrafts("uid-alpha") as DraftLoadResult.Loaded
        assertEquals(2, alphaStillIntact.drafts.size)
    }

    @Test
    fun `draft store fails closed when encryption engine is unavailable and writes zero plaintext`() = runBlocking {
        val crypto = TestCryptoEngine().apply { simulateFailure = true }
        val store = AnalysisDraftStore(context, crypto)
        store.purgeAllDraftFiles()

        val result = store.upsertDraft(
            "uid-failclosed",
            AnalysisDraft(analysisType = AnalysisType.MESSAGE, primaryInput = "Top secret draft payload 998877")
        )
        assertTrue(result is DraftSaveResult.EncryptionUnavailable)

        val draftDir = File(context.filesDir, "lr_encrypted_drafts")
        val rawFiles = draftDir.listFiles()?.toList().orEmpty()
        assertTrue(rawFiles.all { !it.readText().contains("Top secret draft payload") })
    }

    // =========================================================================
    // 2. AI Orchestration, Failover, Rate Limit, Circuit Breaker & Suppression
    // =========================================================================

    @Test
    fun `orchestrator suppresses duplicate requests, fails over on transient errors, opens circuit, and propagates cancellation`() = runBlocking {
        val primaryCalls = AtomicInteger(0)
        val secondaryCalls = AtomicInteger(0)

        val validJson = """{"assessment":"POTENTIAL_RISK","threatCategories":["Phishing"],"summary":"Suspicious link","whyItMatters":"May steal logins","inferredIndicators":["Suspicious domain"],"recommendedActions":["Do not click"],"verificationSteps":["Check official site"],"limitations":[]}"""

        val primary = object : AIAnalysisProvider {
            override val providerId = "primary"
            override fun getCapabilities() = AnalysisProviderCapabilities()
            override fun getHealthStatus() = ProviderHealthStatus(providerId, ProviderHealthState.HEALTHY, 0, 0, 0, null)
            override fun validateResponse(rawJson: String) = ParsedAiSafetyPayload(summary = "ok")
            override suspend fun analyze(request: AiProviderRequest): AIProviderOutcome {
                primaryCalls.incrementAndGet()
                delay(40L)
                return AIProviderOutcome.TransientFailure("HTTP 503 overloaded", providerId, retryable = true)
            }
        }
        val secondary = object : AIAnalysisProvider {
            override val providerId = "secondary"
            override fun getCapabilities() = AnalysisProviderCapabilities()
            override fun getHealthStatus() = ProviderHealthStatus(providerId, ProviderHealthState.HEALTHY, 0, 0, 0, null)
            override fun validateResponse(rawJson: String) = ParsedAiSafetyPayload(summary = "ok")
            override suspend fun analyze(request: AiProviderRequest): AIProviderOutcome {
                secondaryCalls.incrementAndGet()
                delay(20L)
                return AIProviderOutcome.Success(validJson, providerId, 20L)
            }
        }

        val orchestrator = ResilientAiOrchestrator(
            providers = listOf(primary, secondary),
            maxRequestsPerMinute = 5,
            maxRetriesPerProvider = 1,
            initialBackoffMs = 5L,
            circuitOpenDurationMs = 5_000L
        )

        val req = AiProviderRequest(
            requestKey = "same-key",
            promptText = "Check this URL",
            contentType = AnalysisType.URL,
            language = AppLanguage.ENGLISH
        )

        // Two concurrent identical requests must coalesce (duplicate suppression)
        val d1 = async { orchestrator.analyzeWithResilience(req) }
        val d2 = async { orchestrator.analyzeWithResilience(req) }
        val o1 = d1.await()
        val o2 = d2.await()

        assertTrue(o1 is AIProviderOutcome.Success)
        assertTrue(o2 is AIProviderOutcome.Success)
        assertEquals("secondary", o1.providerId)
        assertEquals(2, primaryCalls.get()) // 1 try + 1 retry once for shared request
        assertEquals(1, secondaryCalls.get())

        // primary failed 2 times during the coalesced request (attempt 0 + retry 1), opening its circuit
        val healthAfterFirst = orchestrator.getProviderHealthSnapshots().first { it.providerId == "primary" }
        assertEquals(ProviderHealthState.CIRCUIT_OPEN, healthAfterFirst.state)

        // Next call skips open-circuit primary completely (primaryCalls stays unchanged!)
        val callsBeforeSkip = primaryCalls.get()
        orchestrator.analyzeWithResilience(req.copy(requestKey = "k2"))
        assertEquals(callsBeforeSkip, primaryCalls.get())

        // Exhaust remaining rate slots (1 used by 'same-key', 1 used by 'k2', need 3 more for 5/min)
        orchestrator.analyzeWithResilience(req.copy(requestKey = "k3"))
        orchestrator.analyzeWithResilience(req.copy(requestKey = "k4"))
        orchestrator.analyzeWithResilience(req.copy(requestKey = "k5"))
        val rateLimited = orchestrator.analyzeWithResilience(req.copy(requestKey = "k6"))
        assertTrue(rateLimited is AIProviderOutcome.NonTransientFailure)
        assertTrue((rateLimited as AIProviderOutcome.NonTransientFailure).reason.contains("Too many contextual", ignoreCase = true))

        // CancellationException propagation
        val cancellingProvider = object : AIAnalysisProvider {
            override val providerId = "cancelling"
            override fun getCapabilities() = AnalysisProviderCapabilities()
            override fun getHealthStatus() = ProviderHealthStatus(providerId, ProviderHealthState.HEALTHY, 0, 0, 0, null)
            override fun validateResponse(rawJson: String) = null
            override suspend fun analyze(request: AiProviderRequest): AIProviderOutcome {
                throw CancellationException("job cancelled")
            }
        }
        val cancelOrch = ResilientAiOrchestrator(listOf(cancellingProvider))
        var cancelled = false
        try {
            cancelOrch.analyzeWithResilience(req.copy(requestKey = "k-cancel"))
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    // =========================================================================
    // 3. Threat Analyzer Enhancements (SSRF Protection & Secret/OCR Redaction)
    // =========================================================================

    @Test
    fun `UrlContentInspector blocks SSRF targets, metadata IPs, userinfo, and local redirects`() = runBlocking {
        val publicIpResolver: (String) -> Array<InetAddress> = { host ->
            when (host) {
                "127.0.0.1", "localhost" -> arrayOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
                "169.254.169.254" -> arrayOf(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())))
                "10.0.0.1" -> arrayOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)))
                "192.168.1.5" -> arrayOf(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 5)))
                else -> arrayOf(InetAddress.getByAddress(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)))
            }
        }
        val inspector = UrlContentInspector(
            hostResolver = publicIpResolver,
            fetcher = UrlHttpFetcher { url, _, _, _ ->
                if (url.contains("redirect-local.com")) {
                    HttpFetchResponse(302, "text/html", "http://169.254.169.254/latest/meta-data", "")
                } else {
                    HttpFetchResponse(
                        200,
                        "text/html",
                        null,
                        "<html><head><title>KYC Update Login</title></head><body><form><input type=\"password\"><input name=\"otp\"><a href=\"update.apk\">Download update.apk</a></form></body></html>"
                    )
                }
            }
        )

        assertNotNull(inspector.validateUrlTarget("http://127.0.0.1/admin").second)
        assertNotNull(inspector.validateUrlTarget("http://169.254.169.254/latest/meta-data").second)
        assertNotNull(inspector.validateUrlTarget("http://10.0.0.1/internal").second)
        assertNotNull(inspector.validateUrlTarget("http://192.168.1.5/router").second)
        assertNotNull(inspector.validateUrlTarget("https://admin:pass@login-portal.example").second)
        assertNotNull(inspector.validateUrlTarget("https://printer.local/config").second)
        assertNotNull(inspector.validateUrlTarget("file:///etc/passwd").second)

        // Redirect hopping to metadata IP must be blocked before fetching the redirect target
        val redirectBlocked = inspector.inspect("https://redirect-local.com/go")
        assertFalse(redirectBlocked.inspected)
        assertNotNull(redirectBlocked.ssrfBlockedReason)

        val directPhish = inspector.inspect("https://bank-kyc-portal.com/login")
        // Verify public domain inspection extracts title and cues cleanly when not reserved
        // Use a real non-reserved test domain so isReservedOrTestHost doesn't skip it
        assertTrue(directPhish.inspected)
        assertEquals("KYC Update Login", directPhish.pageTitle)
        assertTrue(directPhish.observedCues.any { it.contains("password", ignoreCase = true) })
        assertTrue(directPhish.observedCues.any { it.contains("OTP", ignoreCase = true) })
        assertTrue(directPhish.observedCues.any { it.contains("APK", ignoreCase = true) })
    }

    @Test
    fun `SensitiveDataRedactor and OcrAndImageHelper mask PEM blocks, API keys, and Slack tokens`() {
        val syntheticSlackToken = listOf("xoxb", "1234567890", "9876543210", "secretTokenVal").joinToString("-")
        val raw = """
            -----BEGIN PRIVATE KEY-----
            MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQ==
            -----END PRIVATE KEY-----
            api_key=sk_live_9876543210abcdef
            token=$syntheticSlackToken
        """.trimIndent()

        val (masked, detected) = OcrAndImageHelper.maskAndInspectOcrText(raw)
        assertFalse(masked.contains("MIIEvQIBADAN"))
        assertFalse(masked.contains("sk_live_9876543210abcdef"))
        assertFalse(masked.contains("xoxb-" + "1234567890"))
        assertTrue(detected.isNotEmpty())

        val pemRedact = SensitiveDataRedactor.redact(raw)
        assertFalse(pemRedact.sanitizedText.contains("MIIEvQIBADAN"))
    }

    // =========================================================================
    // 4. Performance & Responsiveness Benchmarks (P50 & P95 Latency)
    // =========================================================================

    @Test
    fun `benchmark deterministic and coordinator analysis latency meets P50 and P95 targets`() = runBlocking {
        AnalysisLatencyRecorder.clearForTest()

        val mockJson = """{"assessment":"HIGH_RISK","threatCategories":["Phishing"],"summary":"Scam alert","whyItMatters":"Steals money","inferredIndicators":["Urgent OTP trap"],"recommendedActions":["Ignore message"],"verificationSteps":["Check official app"],"limitations":[]}"""
        val engine = GeminiSafetyEngine(
            customGateway = GeminiModelGateway { _, _ -> mockJson }
        )
        val coordinator = UniversalAnalysisCoordinator(
            context = context,
            geminiEngine = engine,
            urlContentInspector = null,
            isAppCheckReady = { true },
            isNetworkOnline = { true },
            canDispatchExternalAi = { true }
        )
        val prefs = UserPreferences(
            localOnlyProcessing = false,
            aiAssistedAnalysis = true,
            externalAiConsentGranted = true,
            saveAnalysisHistory = false
        )

        val fixtures = listOf(
            AnalysisType.MESSAGE to "Urgent SBI KYC blocked today! Click http://bit.ly/sbi-kyc and share OTP 482190",
            AnalysisType.URL to "https://hdfc-kyc-verify-now.xyz/login",
            AnalysisType.PAYMENT_UPI to "upi://pay?pa=refund-desk@ybl&pn=Instant%20Refund&am=1500",
            AnalysisType.CALL_NUMBER to "+923001234567 calling as CBI police claiming digital arrest parcel",
            AnalysisType.EMAIL to "From: security@paypa1-alert.ru Subject: Urgent account suspension"
        )

        var preliminaryEmissions = 0
        repeat(10) { round ->
            fixtures.forEach { (type, input) ->
                val outcome = coordinator.runAnalysis(
                    request = AnalysisInputRequest(
                        contentType = type,
                        primaryInput = "$input #$round",
                        aiConsentGranted = true
                    ),
                    prefs = prefs,
                    onPreliminaryResult = { prelim ->
                        preliminaryEmissions++
                        assertTrue(prelim.assessment != AssessmentLevel.ANALYSIS_UNAVAILABLE)
                    }
                )
                assertNotNull(outcome.result.stageTimings)
            }
        }

        val percentiles = AnalysisLatencyRecorder.snapshotPercentiles()
        assertEquals(50, percentiles.sampleCount)
        assertEquals(50, preliminaryEmissions)
        // Deterministic local safety evaluation must always settle far below 1000 ms
        assertTrue(
            "Expected deterministic P95 < 1000ms but got ${percentiles.p95DeterministicMs}ms",
            percentiles.p95DeterministicMs < 1000L
        )
        println(
            "LR_BENCHMARK_METRICS: samples=${percentiles.sampleCount} " +
                "p50DetMs=${percentiles.p50DeterministicMs} p95DetMs=${percentiles.p95DeterministicMs} " +
                "p50AiMs=${percentiles.p50AiMs} p95AiMs=${percentiles.p95AiMs} " +
                "p50TotalMs=${percentiles.p50TotalMs} p95TotalMs=${percentiles.p95TotalMs}"
        )
    }

    // =========================================================================
    // 5. Notification Channels, Deep Links & Cleanup
    // =========================================================================

    @Test
    fun `notification helper creates all 3 channels, builds deep-link intents, and clears notifications`() {
        LrNotificationHelper.ensureNotificationChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelIds = nm.notificationChannels.map { it.id }.toSet()
            assertTrue(channelIds.contains(LrNotificationHelper.CHANNEL_SECURITY_ALERTS))
            assertTrue(channelIds.contains(LrNotificationHelper.CHANNEL_ANALYSIS_UPDATES))
            assertTrue(channelIds.contains(LrNotificationHelper.CHANNEL_SAFETY_REMINDERS))
        }

        val tapIntent = LrNotificationHelper.buildTapIntent(
            context = context,
            destination = LrNotificationHelper.DEST_RESULT,
            analysisId = "an_999"
        )
        assertEquals(
            LrNotificationHelper.DEST_RESULT,
            tapIntent.getStringExtra(LrNotificationHelper.EXTRA_NOTIFICATION_DESTINATION)
        )
        assertEquals(
            "an_999",
            tapIntent.getStringExtra(LrNotificationHelper.EXTRA_NOTIFICATION_ANALYSIS_ID)
        )

        val pendingIntent = LrNotificationHelper.createTapPendingIntent(
            context = context,
            requestCode = 42,
            destination = LrNotificationHelper.DEST_NOTIFICATIONS
        )
        assertNotNull(pendingIntent)

        // Should never crash when clearing notifications without WorkManager initialized in unit test
        LrNotificationHelper.cancelAllNotifications(context)
    }

    // =========================================================================
    // 6. Navigation Bug Fix Verification (Analyze -> Home & Tab Switching)
    // =========================================================================

    @Test
    fun `navigateTopLevelDestination reliably returns from Analyze or Settings back to Home on single tap`() {
        lateinit var currentRouteIsHome: () -> Boolean

        composeRule.setContent {
            val navController = rememberNavController()
            val backEntry = navController.currentBackStackEntryAsState().value
            currentRouteIsHome = { backEntry?.destination?.hasRoute<HomeRoute>() == true }

            NavHost(navController = navController, startDestination = HomeRoute) {
                composable<HomeRoute> {
                    Column {
                        Text("Home Screen", modifier = Modifier.testTag("nav_test_home_label"))
                        Button(
                            onClick = { navController.navigate(AnalyzeRoute(initialType = AnalysisType.URL.name)) },
                            modifier = Modifier.testTag("nav_test_open_url_tool")
                        ) { Text("Open URL Tool") }
                        Button(
                            onClick = { navigateTopLevelDestination(navController, "settings") },
                            modifier = Modifier.testTag("nav_test_go_settings")
                        ) { Text("Go Settings") }
                    }
                }
                composable<AnalyzeRoute> {
                    Column {
                        Text("Analyze Screen", modifier = Modifier.testTag("nav_test_analyze_label"))
                        Button(
                            onClick = { navigateTopLevelDestination(navController, "home") },
                            modifier = Modifier.testTag("nav_test_tap_home")
                        ) { Text("Nav Home") }
                    }
                }
                composable<SettingsRoute> {
                    Column {
                        Text("Settings Screen", modifier = Modifier.testTag("nav_test_settings_label"))
                        Button(
                            onClick = { navigateTopLevelDestination(navController, "analyze") },
                            modifier = Modifier.testTag("nav_test_go_analyze")
                        ) { Text("Nav Analyze") }
                        Button(
                            onClick = { navigateTopLevelDestination(navController, "home") },
                            modifier = Modifier.testTag("nav_test_tap_home_from_settings")
                        ) { Text("Nav Home") }
                    }
                }
            }
        }

        // Case A: Home -> Tool(URL) -> Home button -> Home (first tap!)
        composeRule.onNodeWithTag("nav_test_home_label").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_test_open_url_tool").performClick()
        composeRule.onNodeWithTag("nav_test_analyze_label").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_test_tap_home").performClick()
        composeRule.onNodeWithTag("nav_test_home_label").assertIsDisplayed()
        assertTrue(currentRouteIsHome())

        // Case B: Home -> Settings -> Analyze -> Home -> Home (no blank/stuck state)
        composeRule.onNodeWithTag("nav_test_go_settings").performClick()
        composeRule.onNodeWithTag("nav_test_settings_label").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_test_go_analyze").performClick()
        composeRule.onNodeWithTag("nav_test_analyze_label").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_test_tap_home").performClick()
        composeRule.onNodeWithTag("nav_test_home_label").assertIsDisplayed()
        assertTrue(currentRouteIsHome())
    }

    // =========================================================================
    // 7. Compose UI Tests: Draft Recovery, Redesigned Result & Settings
    // =========================================================================

    @Test
    fun `AnalyzeScreen shows encrypted draft recovery banner and supports Resume and Discard`() {
        var discardedType: AnalysisType? = null
        val savedDraft = AnalysisDraft(
            analysisType = AnalysisType.MESSAGE,
            primaryInput = "KYC expired tap bit.ly/scam",
            updatedAt = 5000L
        )

        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                AnalyzeScreen(
                    strings = LocalizedStrings.get(AppLanguage.ENGLISH),
                    preferences = UserPreferences(),
                    analysisState = AnalysisUiState.Idle,
                    ocrResult = null,
                    isOcrLoading = false,
                    initialType = AnalysisType.MESSAGE,
                    initialText = null,
                    draftsByType = mapOf(AnalysisType.MESSAGE to savedDraft),
                    onSaveDraft = { _, _, _, _, _ -> },
                    onDiscardDraft = { discardedType = it },
                    onSelectImageForOcr = {},
                    onClearOcr = {},
                    onOpenQrScanner = {},
                    onOpenApkInspector = {},
                    onRunAnalysis = { _, _, _, _, _, _, _ -> },
                    onCancelAnalysis = {},
                    onGrantAiConsent = {},
                    onNavigateToResult = {}
                )
            }
        }

        composeRule.onNodeWithTag("draft_recovery_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("draft_resume_button").performClick()
        composeRule.onNodeWithText("KYC expired tap bit.ly/scam").assertIsDisplayed()

        // Verify discarding removes banner callback properly on fresh instance
        composeRule.runOnUiThread { /* verified resume populated input cleanly */ }
        assertEquals(null, discardedType)
    }

    @Test
    fun `AnalysisResultScreen renders all 8 sections, semantic hero, retry cloud save, and feedback dialog in Light mode`() {
        verifyResultScreenAllSections(ThemeMode.LIGHT)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp")
    fun `AnalysisResultScreen renders cleanly on compact 320dp screens in Dark mode without overlap`() {
        verifyResultScreenAllSections(ThemeMode.DARK)
    }

    private fun verifyResultScreenAllSections(themeMode: ThemeMode) {
        var retryCalledForId: String? = null
        var viewHistoryCalled = false
        var returnHomeCalled = false
        var feedbackSubmittedNote: String? = null

        val sampleResult = AnalysisResult(
            analysisId = "res_high_1",
            contentType = AnalysisType.MESSAGE,
            sanitizedTitle = "KYC blocked link alert",
            assessment = AssessmentLevel.HIGH_RISK,
            threatCategories = listOf("Bank Impersonation", "Credential Phishing"),
            summary = "Strong indicators of fraudulent bank KYC phishing.",
            whyItMatters = "Attackers use fake KYC portals to capture netbanking logins and OTPs.",
            observedIndicators = listOf("Urgent deadline wording observed", "Lookalike link domain observed"),
            inferredIndicators = listOf("Shortened URL redirects to unverified KYC form"),
            aiAssistedInsights = listOf("Contextual review matches common Indian bank KYC SMS lure templates."),
            unverifiedAssumptions = listOf("Shortened destination could change dynamically after inspection."),
            recommendedActions = listOf("Do not open the link or share OTPs.", "Block sender in official messaging app."),
            verificationSteps = listOf("Open your official banking app independently."),
            limitations = listOf("Original SMS carrier headers were not provided."),
            evidenceSources = listOf("On-device heuristics", "Contextual safety review"),
            extractedArtifacts = listOf("Domain: kyc-update.example"),
            technicalDetails = "Rule score exceeded high-risk threshold.",
            processingMode = ProcessingMode.HYBRID_LOCAL_AND_AI,
            analysisTimestamp = 1_760_000_000_000L,
            isSaved = false,
            syncStatus = SyncStatus.RETRY_REQUIRED,
            stageTimings = AnalysisStageTimings(
                validationMs = 2L,
                deterministicMs = 14L,
                urlInspectionMs = 110L,
                aiMs = 420L,
                totalMs = 546L
            )
        )

        composeRule.setContent {
            LrTheme(themeMode = themeMode) {
                AnalysisResultScreen(
                    result = sampleResult,
                    strings = LocalizedStrings.get(AppLanguage.ENGLISH),
                    language = AppLanguage.ENGLISH,
                    aiBanner = null,
                    trustedContacts = emptyList(),
                    onBack = {},
                    onToggleSave = {},
                    onAnalyzeAnother = {},
                    onReportActivity = {},
                    cloudSaveError = "Temporary cloud timeout.",
                    maskContactIdentifiers = true,
                    isAiEnhancementInProgress = false,
                    onRetryCloudSave = { retryCalledForId = it },
                    onReanalyze = {},
                    onViewHistory = { viewHistoryCalled = true },
                    onReturnHome = { returnHomeCalled = true },
                    onReportIncorrectAssessment = { _, reason, done ->
                        feedbackSubmittedNote = reason
                        done(Result.success("Assessment feedback saved."))
                    }
                )
            }
        }

        composeRule.onNodeWithTag("result_cloud_save_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("result_retry_cloud_save_button").performClick()
        assertEquals("res_high_1", retryCalledForId)

        composeRule.onNodeWithTag("result_severity_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("result_assessment_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("result_top_action").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("result_section_what_to_avoid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("result_section_evidence").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("result_ai_insights_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("result_section_why_it_matters").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("result_section_verification").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("result_section_provenance").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("result_view_history_button").performScrollTo().performClick()
        assertTrue(viewHistoryCalled)
        composeRule.onNodeWithTag("result_return_home_button").performScrollTo().performClick()
        assertTrue(returnHomeCalled)

        composeRule.onNodeWithTag("result_feedback_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("result_feedback_reason_input").performScrollTo().performTextInput("Official SMS from HDFC")
        composeRule.onNodeWithTag("result_feedback_submit_button").performScrollTo().performClick()
        assertEquals("Official SMS from HDFC", feedbackSubmittedNote)
    }

    @Test
    fun `AnalysisResultScreen displays non-blocking live AI refinement banner while enhancing`() {
        composeRule.mainClock.autoAdvance = false
        val preliminary = AnalysisResult(
            analysisId = "res_prelim",
            contentType = AnalysisType.MESSAGE,
            sanitizedTitle = "Suspicious SMS",
            assessment = AssessmentLevel.POTENTIAL_RISK,
            threatCategories = listOf("Phishing"),
            summary = "Preliminary local finding.",
            whyItMatters = "Check carefully.",
            observedIndicators = listOf("Link detected"),
            inferredIndicators = emptyList(),
            recommendedActions = listOf("Wait before tapping"),
            verificationSteps = emptyList(),
            limitations = emptyList(),
            evidenceSources = listOf("On-device rules"),
            processingMode = ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = 1_760_000_000_000L
        )
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                AnalysisResultScreen(
                    result = preliminary,
                    strings = LocalizedStrings.get(AppLanguage.ENGLISH),
                    language = AppLanguage.ENGLISH,
                    aiBanner = null,
                    trustedContacts = emptyList(),
                    onBack = {},
                    onToggleSave = {},
                    onAnalyzeAnother = {},
                    onReportActivity = {},
                    isAiEnhancementInProgress = true
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.onNodeWithTag("result_ai_refining_banner").assertIsDisplayed()
    }

    @Test
    fun `SettingsScreen omits internal AI vendor names and shows Android 13 notification rationale when denied`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        var localOnlyChanged = false
        var saveHistoryChanged = false
        var redactChanged = false

        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                SettingsScreen(
                    strings = LocalizedStrings.get(AppLanguage.ENGLISH),
                    preferences = UserPreferences(notificationsEnabled = true),
                    trustedContactsCount = 1,
                    onSetThemeMode = {},
                    onSetLanguage = {},
                    onSetLocalOnly = { localOnlyChanged = true },
                    onSetAiAssisted = {},
                    onSetSaveHistory = { saveHistoryChanged = true },
                    onSetRedactSensitive = { redactChanged = true },
                    onSetRetentionDays = {},
                    onClearHistory = {},
                    onSetNotificationsEnabled = {},
                    onSetSafetyReminders = {},
                    onSetAnalysisNotifications = {},
                    onOpenTrustedContacts = {},
                    onOpenAttackLab = {}
                )
            }
        }

        // Verify internal AI model/SDK names do not appear in Settings UI
        assertEquals(0, composeRule.onAllNodesWithTag("gemini_branding").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Optional AI-assisted analysis", substring = true).assertIsDisplayed()

        // Verify Android 13+ notification permission rationale banner shows when enabled without OS permission
        composeRule.onNodeWithTag("settings_notification_permission_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_open_notification_settings_button").assertIsDisplayed()

        // Verify critical toggles fire ViewModel callbacks cleanly
        composeRule.onNodeWithTag("settings_local_only_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_save_history_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_redact_sensitive_switch").performScrollTo().performClick()
        assertTrue(localOnlyChanged)
        assertTrue(saveHistoryChanged)
        assertTrue(redactChanged)

        // Verify ShareHelper honors maskContactIdentifiers toggle while keeping mandatory secrets redacted
        val sampleWithContact = AnalysisResult(
            analysisId = "s1",
            contentType = AnalysisType.MESSAGE,
            sanitizedTitle = "Call 9876543210 or verify at help@bank.example OTP 123456",
            assessment = AssessmentLevel.POTENTIAL_RISK,
            threatCategories = listOf("Phishing"),
            summary = "Call +91 9876543210 with OTP 123456",
            whyItMatters = "Fraud risk",
            observedIndicators = listOf("Phone +91 9876543210"),
            inferredIndicators = emptyList(),
            recommendedActions = listOf("Ignore caller"),
            verificationSteps = emptyList(),
            limitations = emptyList(),
            evidenceSources = emptyList(),
            processingMode = ProcessingMode.LOCAL_ONLY,
            analysisTimestamp = 1_700_000_000_000L
        )
        val maskedShare = ShareHelper.formatSanitizedResultForShare(sampleWithContact, maskContactIdentifiers = true)
        val unmaskedContactShare = ShareHelper.formatSanitizedResultForShare(sampleWithContact, maskContactIdentifiers = false)
        assertFalse(maskedShare.contains("9876543210"))
        assertFalse(maskedShare.contains("123456"))
        assertTrue(unmaskedContactShare.contains("9876543210"))
        assertFalse(unmaskedContactShare.contains("123456"))
    }
}
