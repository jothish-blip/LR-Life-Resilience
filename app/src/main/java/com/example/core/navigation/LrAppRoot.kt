package com.example.core.navigation

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.design.LrBottomNavigationBar
import com.example.core.design.LrNavDestination
import com.example.core.localization.LocalizedStrings
import com.example.domain.model.AnalysisType
import com.example.features.activity.ActivityScreen
import com.example.features.analyze.AnalysisResultScreen
import com.example.features.analyze.AnalyzeScreen
import com.example.features.applications.ApkInspectorScreen
import com.example.features.common.AnalysisUiState
import com.example.features.common.LrMainViewModel
import com.example.features.home.HomeScreen
import com.example.features.identity.IdentitySafetyScreen
import com.example.features.onboarding.OnboardingScreen
import com.example.features.qrcode.QrScannerScreen
import com.example.features.reporting.CybercrimeReportingScreen
import com.example.features.safety.SafetyCenterScreen
import com.example.features.settings.AttackLabScreen
import com.example.features.settings.SettingsScreen
import com.example.features.trustedcontacts.TrustedContactsScreen
import com.example.ui.theme.LocalLrColors
import com.example.ui.theme.LrTheme

@Composable
fun LrAppRoot(
    viewModel: LrMainViewModel,
    sharedTextFromIntent: String?,
    sharedImageUriFromIntent: Uri?,
    onClearSharedIntent: () -> Unit
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val recentActivity by viewModel.recentActivity.collectAsStateWithLifecycle()
    val allActivity by viewModel.allActivity.collectAsStateWithLifecycle()
    val trustedContacts by viewModel.trustedContacts.collectAsStateWithLifecycle()
    val checklistStates by viewModel.checklistStates.collectAsStateWithLifecycle()
    val analysisState by viewModel.analysisState.collectAsStateWithLifecycle()
    val selectedResult by viewModel.selectedResult.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
    val qrOcrState by viewModel.qrOcrState.collectAsStateWithLifecycle()
    val isOcrLoading by viewModel.isOcrLoading.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val apkError by viewModel.apkError.collectAsStateWithLifecycle()
    val contactSaveError by viewModel.contactSaveError.collectAsStateWithLifecycle()
    val legacyMigrationNotice by viewModel.legacyMigrationNotice.collectAsStateWithLifecycle()

    val strings = LocalizedStrings.get(prefs.language)

    LrTheme(themeMode = prefs.themeMode) {
        val colors = LocalLrColors.current

        if (!prefs.onboardingCompleted) {
            OnboardingScreen(
                initialLanguage = prefs.language,
                initialThemeMode = prefs.themeMode,
                onLanguagePreview = { viewModel.setLanguage(it) },
                onThemePreview = { viewModel.setThemeMode(it) },
                onComplete = { lang, theme, notif ->
                    viewModel.completeOnboarding(lang, theme, notif)
                }
            )
            return@LrTheme
        }

        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination

        // Handle incoming Android Share-Sheet intents
        LaunchedEffect(sharedTextFromIntent, sharedImageUriFromIntent) {
            if (!sharedTextFromIntent.isNullOrBlank()) {
                navController.navigate(AnalyzeRoute(initialText = sharedTextFromIntent)) {
                    launchSingleTop = true
                }
                onClearSharedIntent()
            } else if (sharedImageUriFromIntent != null) {
                viewModel.extractImageOcrAndQr(sharedImageUriFromIntent)
                navController.navigate(AnalyzeRoute(initialType = AnalysisType.SCREENSHOT.name)) {
                    launchSingleTop = true
                }
                onClearSharedIntent()
            }
        }

        val topLevelDestinations = listOf(
            LrNavDestination("home", strings.navHome, Icons.Outlined.Home, "nav_home"),
            LrNavDestination("analyze", strings.navAnalyze, Icons.Outlined.FactCheck, "nav_analyze"),
            LrNavDestination("activity", strings.navActivity, Icons.Outlined.History, "nav_activity"),
            LrNavDestination("safety", strings.navSafety, Icons.Outlined.Security, "nav_safety"),
            LrNavDestination("settings", strings.navSettings, Icons.Outlined.Settings, "nav_settings")
        )

        val selectedTopId = when {
            currentDestination?.hasRoute<HomeRoute>() == true -> "home"
            currentDestination?.hasRoute<AnalyzeRoute>() == true -> "analyze"
            currentDestination?.hasRoute<ActivityRoute>() == true -> "activity"
            currentDestination?.hasRoute<SafetyRoute>() == true -> "safety"
            currentDestination?.hasRoute<SettingsRoute>() == true -> "settings"
            else -> ""
        }

        val showPrimaryNav = selectedTopId.isNotEmpty()

        fun navigateTopLevel(id: String) {
            val route: Any = when (id) {
                "home" -> HomeRoute
                "analyze" -> AnalyzeRoute()
                "activity" -> ActivityRoute
                "safety" -> SafetyRoute()
                "settings" -> SettingsRoute
                else -> HomeRoute
            }
            navController.navigate(route) {
                popUpTo(HomeRoute) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.primaryBackground)
        ) {
            val useNavRail = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (showPrimaryNav && useNavRail) {
                    NavigationRail(
                        containerColor = colors.primaryBackground,
                        contentColor = colors.primaryText,
                        modifier = Modifier.statusBarsPadding()
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = dest.id == selectedTopId
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.id) },
                                modifier = Modifier.testTag(dest.testTag),
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = colors.primaryButtonText,
                                    selectedTextColor = colors.primaryText,
                                    indicatorColor = colors.primaryButton,
                                    unselectedIconColor = colors.mutedText,
                                    unselectedTextColor = colors.mutedText
                                )
                            )
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = colors.border)
                }

                Scaffold(
                    containerColor = colors.primaryBackground,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (showPrimaryNav && !useNavRail) {
                            LrBottomNavigationBar(
                                destinations = topLevelDestinations,
                                selectedId = selectedTopId,
                                onSelect = ::navigateTopLevel
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(innerPadding)
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = HomeRoute
                        ) {
                            composable<HomeRoute> {
                                HomeScreen(
                                    strings = strings,
                                    recentActivity = recentActivity,
                                    onCheckSomething = { navigateTopLevel("analyze") },
                                    onOpenTool = { type ->
                                        when (type) {
                                            AnalysisType.QR_CODE -> navController.navigate(QrScannerRoute)
                                            AnalysisType.APPLICATION_APK -> navController.navigate(ApkInspectorRoute)
                                            AnalysisType.IDENTITY_LOGIN -> navController.navigate(IdentitySafetyRoute)
                                            else -> navController.navigate(AnalyzeRoute(initialType = type.name))
                                        }
                                    },
                                    onOpenActivity = { navigateTopLevel("activity") },
                                    onOpenResult = { result ->
                                        viewModel.setResultForView(result)
                                        navController.navigate(AnalysisResultRoute(result.analysisId))
                                    },
                                    onOpenSafetyGuidance = {
                                        navController.navigate(SafetyRoute(initialSection = "personal"))
                                    },
                                    onOpenReportCybercrime = {
                                        navController.navigate(CybercrimeReportRoute())
                                    },
                                    onOpenEmergency = {
                                        navController.navigate(SafetyRoute(initialSection = "emergency"))
                                    },
                                    onOpenSettings = { navigateTopLevel("settings") }
                                )
                            }

                            composable<AnalyzeRoute> { entry ->
                                val args = entry.toRoute<AnalyzeRoute>()
                                val parsedType = args.initialType?.let { name ->
                                    AnalysisType.entries.firstOrNull { it.name == name }
                                }
                                AnalyzeScreen(
                                    strings = strings,
                                    preferences = prefs,
                                    analysisState = analysisState,
                                    ocrResult = ocrState,
                                    isOcrLoading = isOcrLoading,
                                    initialType = parsedType,
                                    initialText = args.initialText,
                                    onSelectImageForOcr = { uri -> viewModel.extractImageOcrAndQr(uri) },
                                    onClearOcr = { viewModel.clearOcrState() },
                                    onOpenQrScanner = { navController.navigate(QrScannerRoute) },
                                    onOpenApkInspector = { navController.navigate(ApkInspectorRoute) },
                                    onRunAnalysis = { type, primary, secondary, headers, ocr, forceLocalOnly, onDone ->
                                        viewModel.runAnalysis(
                                            contentType = type,
                                            primaryInput = primary,
                                            secondaryInput = secondary,
                                            headersInput = headers,
                                            extractedOcrText = ocr,
                                            forceLocalOnly = forceLocalOnly,
                                            onComplete = onDone
                                        )
                                    },
                                    onCancelAnalysis = { viewModel.cancelAnalysis() },
                                    onGrantAiConsent = { granted -> viewModel.grantAiConsentAndEnable(granted) },
                                    onNavigateToResult = { result ->
                                        navController.navigate(AnalysisResultRoute(result.analysisId))
                                    }
                                )
                            }

                            composable<AnalysisResultRoute> { entry ->
                                val args = entry.toRoute<AnalysisResultRoute>()
                                LaunchedEffect(args.analysisId) {
                                    if (selectedResult?.analysisId != args.analysisId) {
                                        viewModel.loadResultById(args.analysisId)
                                    }
                                }
                                val currentResult = selectedResult
                                val aiBanner = (analysisState as? AnalysisUiState.Success)
                                    ?.takeIf { it.result.analysisId == args.analysisId }
                                    ?.aiErrorBanner
                                if (currentResult != null) {
                                    AnalysisResultScreen(
                                        result = currentResult,
                                        strings = strings,
                                        language = prefs.language,
                                        aiBanner = aiBanner,
                                        trustedContacts = trustedContacts,
                                        onBack = { navController.popBackStack() },
                                        onToggleSave = { viewModel.toggleSaveResult(it) },
                                        onAnalyzeAnother = {
                                            viewModel.resetAnalysisState()
                                            navController.navigate(AnalyzeRoute()) {
                                                popUpTo(HomeRoute)
                                            }
                                        },
                                        onReportActivity = { summary ->
                                            navController.navigate(CybercrimeReportRoute(relatedSummary = summary))
                                        }
                                    )
                                }
                            }

                            composable<ActivityRoute> {
                                ActivityScreen(
                                    strings = strings,
                                    records = allActivity,
                                    historyEnabled = prefs.saveAnalysisHistory,
                                    onOpenResult = { result ->
                                        viewModel.setResultForView(result)
                                        navController.navigate(AnalysisResultRoute(result.analysisId))
                                    },
                                    onDeleteRecord = { viewModel.deleteActivity(it) },
                                    onDeleteRecords = { viewModel.deleteActivities(it) },
                                    onClearAll = { viewModel.clearHistory() },
                                    onAnalyzeNow = { navigateTopLevel("analyze") }
                                )
                            }

                            composable<SafetyRoute> { entry ->
                                val args = entry.toRoute<SafetyRoute>()
                                SafetyCenterScreen(
                                    strings = strings,
                                    language = prefs.language,
                                    initialSection = args.initialSection,
                                    onOpenIdentityChecklists = { navController.navigate(IdentitySafetyRoute) },
                                    onOpenReporting = { navController.navigate(CybercrimeReportRoute()) }
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsScreen(
                                    strings = strings,
                                    preferences = prefs,
                                    trustedContactsCount = trustedContacts.size,
                                    onSetThemeMode = { viewModel.setThemeMode(it) },
                                    onSetLanguage = { viewModel.setLanguage(it) },
                                    onSetLocalOnly = { viewModel.setLocalOnlyProcessing(it) },
                                    onSetAiAssisted = { viewModel.grantAiConsentAndEnable(it) },
                                    onSetExternalReputation = { viewModel.setExternalReputationChecks(it) },
                                    onSetSaveHistory = { viewModel.setSaveAnalysisHistory(it) },
                                    onSetRedactSensitive = { viewModel.setRedactSensitiveInfo(it) },
                                    onSetRetentionDays = { viewModel.setDataRetentionDays(it) },
                                    onClearHistory = { viewModel.clearHistory() },
                                    onDeleteAllLocalData = { viewModel.deleteAllLocalData() },
                                    onSetNotificationsEnabled = { viewModel.setNotificationsEnabled(it) },
                                    onSetSafetyReminders = { viewModel.setSafetyRemindersEnabled(it) },
                                    onSetAnalysisNotifications = { viewModel.setAnalysisNotificationsEnabled(it) },
                                    onOpenTrustedContacts = { navController.navigate(TrustedContactsRoute) },
                                    onOpenAttackLab = { navController.navigate(AttackLabRoute) }
                                )
                            }

                            composable<QrScannerRoute> {
                                QrScannerScreen(
                                    ocrResult = qrOcrState,
                                    onSelectImageForQr = { uri -> viewModel.extractQrFromImageUri(uri) },
                                    onAnalyzeDecodedPayload = { payload, onDone ->
                                        viewModel.runAnalysis(
                                            contentType = AnalysisType.QR_CODE,
                                            primaryInput = payload,
                                            onComplete = onDone
                                        )
                                    },
                                    onNavigateToResult = { result ->
                                        navController.navigate(AnalysisResultRoute(result.analysisId))
                                    },
                                    onBack = { navController.popBackStack() },
                                    onClearQrOcr = { viewModel.clearQrOcrState() }
                                )
                            }

                            composable<ApkInspectorRoute> {
                                ApkInspectorScreen(
                                    installedApps = installedApps,
                                    apkError = apkError,
                                    onLoadInstalledApps = { viewModel.loadVisibleInstalledApps() },
                                    onInspectApkUri = { uri, onDone ->
                                        viewModel.inspectApkFileUri(uri, onDone)
                                    },
                                    onInspectMetadata = { meta, onDone ->
                                        viewModel.runAnalysis(
                                            contentType = AnalysisType.APPLICATION_APK,
                                            primaryInput = meta.packageName,
                                            apkMetadata = meta,
                                            onComplete = onDone
                                        )
                                    },
                                    onInspectManualPackage = { pkg, onDone ->
                                        viewModel.runAnalysis(
                                            contentType = AnalysisType.APPLICATION_APK,
                                            primaryInput = pkg,
                                            onComplete = onDone
                                        )
                                    },
                                    onClearApkError = { viewModel.clearApkError() },
                                    onNavigateToResult = { result ->
                                        navController.navigate(AnalysisResultRoute(result.analysisId))
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<IdentitySafetyRoute> {
                                IdentitySafetyScreen(
                                    checklistStates = checklistStates,
                                    onToggleChecklist = { cid, iid, checked ->
                                        viewModel.toggleChecklistItem(cid, iid, checked)
                                    },
                                    onAnalyzeLoginAlert = {
                                        navController.navigate(AnalyzeRoute(initialType = AnalysisType.IDENTITY_LOGIN.name))
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<CybercrimeReportRoute> { entry ->
                                val args = entry.toRoute<CybercrimeReportRoute>()
                                CybercrimeReportingScreen(
                                    initialSummary = args.relatedSummary,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<TrustedContactsRoute> {
                                TrustedContactsScreen(
                                    contacts = trustedContacts,
                                    onSaveContact = { viewModel.saveTrustedContact(it) },
                                    onDeleteContact = { viewModel.deleteTrustedContact(it) },
                                    onBack = { navController.popBackStack() },
                                    contactSaveError = contactSaveError,
                                    legacyMigrationNotice = legacyMigrationNotice,
                                    onDismissSaveError = { viewModel.clearContactSaveError() },
                                    onDismissMigrationNotice = { viewModel.clearLegacyMigrationNotice() },
                                    onMigrateLegacyContacts = { viewModel.migrateLegacyTrustedContacts() }
                                )
                            }

                            composable<AttackLabRoute> {
                                AttackLabScreen(onBack = { navController.popBackStack() })
                            }
                        }
                    }
                }
            }
        }
    }
}
