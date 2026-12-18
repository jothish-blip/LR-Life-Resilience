package com.example.core.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.example.core.authentication.AuthSessionState
import com.example.core.common.LrNotificationHelper
import com.example.core.design.LrBottomNavigationBar
import com.example.core.design.LrErrorState
import com.example.core.design.LrLoadingState
import com.example.core.design.LrNavDestination
import com.example.core.design.LrNotificationsSheet
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTopBar
import com.example.core.localization.LocalizedStrings
import com.example.data.model.CloudOperationState
import com.example.domain.model.AnalysisType
import com.example.features.account.AccountDeletionScreen
import com.example.features.account.LegacyMigrationBanner
import com.example.features.account.LegacyMigrationDialog
import com.example.features.activity.ActivityScreen
import com.example.features.analyze.AnalysisResultScreen
import com.example.features.analyze.AnalyzeScreen
import com.example.features.applications.ApkInspectorScreen
import com.example.features.authentication.AuthFlowRoot
import com.example.features.common.AnalysisUiState
import com.example.features.common.LrMainViewModel
import com.example.features.common.SelectedAnalysisUiState
import com.example.features.home.HomeScreen
import com.example.features.identity.IdentitySafetyScreen
import com.example.features.onboarding.PersonalizedOnboardingScreen
import com.example.features.profile.AccountSecurityScreen
import com.example.features.profile.ProfileScreen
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
    onClearSharedIntent: () -> Unit,
    notificationDestinationFromIntent: String? = null,
    notificationAnalysisIdFromIntent: String? = null,
    notificationUidFromIntent: String? = null,
    onClearNotificationIntent: () -> Unit = {}
) {
    val context = LocalContext.current
    val deviceSettings by viewModel.deviceSettings.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val authRequiresConsole by viewModel.authRequiresConsole.collectAsStateWithLifecycle()
    val authInfoMessage by viewModel.authInfoMessage.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val cloudProfile by viewModel.cloudProfile.collectAsStateWithLifecycle()
    val memoryAvatar by viewModel.memoryAvatar.collectAsStateWithLifecycle()
    val syncBanner by viewModel.syncBanner.collectAsStateWithLifecycle()
    val recentActivity by viewModel.recentActivity.collectAsStateWithLifecycle()
    val allActivity by viewModel.allActivity.collectAsStateWithLifecycle()
    val trustedContacts by viewModel.trustedContacts.collectAsStateWithLifecycle()
    val checklistStates by viewModel.checklistStates.collectAsStateWithLifecycle()
    val analysisState by viewModel.analysisState.collectAsStateWithLifecycle()
    val selectedResultState by viewModel.selectedResultState.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
    val qrOcrState by viewModel.qrOcrState.collectAsStateWithLifecycle()
    val isOcrLoading by viewModel.isOcrLoading.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val apkError by viewModel.apkError.collectAsStateWithLifecycle()
    val contactSaveError by viewModel.contactSaveError.collectAsStateWithLifecycle()
    val profileSaveNotice by viewModel.profileSaveNotice.collectAsStateWithLifecycle()
    val isSavingOnboarding by viewModel.isSavingOnboarding.collectAsStateWithLifecycle()
    val accountDeletionStatus by viewModel.accountDeletionStatus.collectAsStateWithLifecycle()
    val cloudOperationState by viewModel.cloudOperationState.collectAsStateWithLifecycle()
    val hasMoreAnalyses by viewModel.hasMoreAnalyses.collectAsStateWithLifecycle()
    val isLoadingMoreAnalyses by viewModel.isLoadingMoreAnalyses.collectAsStateWithLifecycle()
    val analysesLoadError by viewModel.analysesLoadError.collectAsStateWithLifecycle()
    val savedOnlyFilter by viewModel.savedOnlyFilter.collectAsStateWithLifecycle()
    val cloudReports by viewModel.cloudReports.collectAsStateWithLifecycle()
    val cloudNotifications by viewModel.cloudNotifications.collectAsStateWithLifecycle()
    val legacySummary by viewModel.legacySummary.collectAsStateWithLifecycle()
    val legacyMigrationResult by viewModel.legacyMigrationResult.collectAsStateWithLifecycle()
    val draftsByType by viewModel.draftsByType.collectAsStateWithLifecycle()

    val activeTheme = if (sessionState is AuthSessionState.AuthenticatedOnboardingComplete) {
        prefs.themeMode
    } else {
        deviceSettings.themeMode
    }
    val activeLanguage = if (sessionState is AuthSessionState.AuthenticatedOnboardingComplete) {
        prefs.language
    } else {
        deviceSettings.language
    }
    val strings = LocalizedStrings.get(activeLanguage)

    var showUnauthEmergencyScreen by rememberSaveable { mutableStateOf(false) }

    LrTheme(themeMode = activeTheme) {
        val colors = LocalLrColors.current

        when (val session = sessionState) {
            is AuthSessionState.Initializing,
            is AuthSessionState.AuthenticatedProfileLoading,
            is AuthSessionState.AccountDeletionInProgress -> {
                val msg = when (session) {
                    is AuthSessionState.AccountDeletionInProgress -> session.stageMessage
                    is AuthSessionState.AuthenticatedProfileLoading -> "Verifying your cloud profile..."
                    else -> "Verifying secure session..."
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.primaryBackground)
                        .safeDrawingPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LrLoadingState(message = msg, modifier = Modifier.widthIn(max = 420.dp))
                }
            }

            is AuthSessionState.ProfileLoadFailed -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.primaryBackground)
                        .safeDrawingPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 440.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LrErrorState(
                            title = "Could not load your account profile",
                            message = session.reason,
                            retryLabel = strings.authRetryProfileLoad,
                            onRetry = { viewModel.retryLoadUserProfile() },
                            modifier = Modifier.testTag("profile_load_failed_retry_button")
                        )
                        LrSecondaryButton(
                            text = strings.logoutLabel,
                            onClick = { viewModel.signOut() },
                            modifier = Modifier.padding(top = 12.dp),
                            testTag = "profile_load_failed_signout_button"
                        )
                    }
                }
            }

            is AuthSessionState.AccountDeletionTombstoned -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.primaryBackground)
                        .safeDrawingPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 440.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LrErrorState(
                            title = "Account permanently deleted",
                            message = authError ?: session.reason,
                            retryLabel = "Finalize auth account removal",
                            onRetry = { viewModel.retryAuthDeletionOnTombstoned() },
                            modifier = Modifier.testTag("account_tombstoned_retry_button")
                        )
                        LrSecondaryButton(
                            text = strings.logoutLabel,
                            onClick = { viewModel.signOut() },
                            modifier = Modifier.padding(top = 12.dp),
                            testTag = "account_tombstoned_signout_button"
                        )
                    }
                }
            }

            is AuthSessionState.Unauthenticated,
            is AuthSessionState.Authenticating,
            is AuthSessionState.AwaitingPhoneVerification,
            is AuthSessionState.AwaitingEmailVerification,
            is AuthSessionState.SessionExpiredOrRevoked,
            is AuthSessionState.AccountDisabled,
            is AuthSessionState.AuthUnavailable -> {
                if (showUnauthEmergencyScreen) {
                    BackHandler { showUnauthEmergencyScreen = false }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(colors.primaryBackground)
                            .safeDrawingPadding()
                    ) {
                        CybercrimeReportingScreen(
                            initialSummary = null,
                            onBack = { showUnauthEmergencyScreen = false },
                            canSaveDraft = false
                        )
                    }
                } else {
                    AuthFlowRoot(
                        strings = strings,
                        currentLanguage = deviceSettings.language,
                        sessionState = session,
                        authError = authError,
                        authInfoMessage = authInfoMessage,
                        requiresConsoleSetup = authRequiresConsole,
                        onSelectLanguage = { viewModel.setLanguage(it) },
                        onClearMessages = { viewModel.clearAuthMessages() },
                        onGoogleSignIn = { viewModel.signInWithGoogle(context, silentOnly = false) },
                        onSendPhoneOtp = { phone, resend -> viewModel.startPhoneOtp(context, phone, resend) },
                        onVerifyPhoneOtp = { code -> viewModel.verifyPhoneOtp(code) },
                        onCancelPhoneVerification = { viewModel.cancelPhoneVerification() },
                        onEmailSignIn = { email, pw -> viewModel.signInWithEmail(email, pw) },
                        onEmailRegister = { email, pw -> viewModel.registerWithEmail(email, pw) },
                        onSendPasswordReset = { email -> viewModel.sendPasswordReset(email) },
                        onResendEmailVerification = { viewModel.resendVerificationEmail() },
                        onCheckEmailVerified = { viewModel.checkEmailVerifiedNow() },
                        onSignOut = { viewModel.signOut() },
                        onOpenEmergencyHelpline = { showUnauthEmergencyScreen = true }
                    )
                }
            }

            is AuthSessionState.AuthenticatedOnboardingIncomplete -> {
                key(session.user.uid) {
                    PersonalizedOnboardingScreen(
                        user = session.user,
                        initialLanguage = deviceSettings.language,
                        isSaving = isSavingOnboarding,
                        errorMessage = authError,
                        onLanguagePreview = { viewModel.setLanguage(it) },
                        onSignOut = { viewModel.signOut() },
                        onComplete = { draft -> viewModel.completePersonalizedOnboarding(draft) }
                    )
                }
            }

            is AuthSessionState.AuthenticatedOnboardingComplete -> {
                key(session.user.uid) {
                    if (legacySummary?.hasLegacyData == true) {
                        LegacyMigrationDialog(
                            summary = legacySummary!!,
                            onDeleteWithoutUploading = { viewModel.deleteLegacyDataWithoutUpload() },
                            onDismissQuarantined = { viewModel.dismissLegacyDialog() }
                        )
                    }

                    var showNotificationsSheet by rememberSaveable { mutableStateOf(false) }

                    if (showNotificationsSheet) {
                        LrNotificationsSheet(
                            title = strings.notificationsSection,
                            emptyTitle = strings.notificationsEmptyTitle,
                            emptyDescription = strings.notificationsEmptyDesc,
                            markReadLabel = strings.notificationsMarkRead,
                            deleteLabel = strings.notificationsDelete,
                            notifications = cloudNotifications,
                            onMarkRead = { viewModel.markNotificationRead(it) },
                            onDelete = { viewModel.deleteNotification(it) },
                            onDismiss = { showNotificationsSheet = false }
                        )
                    }

                    val navController = rememberNavController()
                    val backStackEntry by navController.currentBackStackEntryAsState()
                    val currentDestination = backStackEntry?.destination

                    // Handle incoming Android Share-Sheet intents inside authenticated shell only via volatile VM handoff
                    LaunchedEffect(sharedTextFromIntent, sharedImageUriFromIntent) {
                        if (!sharedTextFromIntent.isNullOrBlank()) {
                            viewModel.setPendingAnalyzePrefillText(sharedTextFromIntent)
                            navController.navigate(AnalyzeRoute()) {
                                popUpTo<HomeRoute> {
                                    inclusive = false
                                    saveState = false
                                }
                                launchSingleTop = true
                            }
                            onClearSharedIntent()
                        } else if (sharedImageUriFromIntent != null) {
                            viewModel.extractImageOcrAndQr(sharedImageUriFromIntent)
                            navController.navigate(AnalyzeRoute(initialType = AnalysisType.SCREENSHOT.name)) {
                                popUpTo<HomeRoute> {
                                    inclusive = false
                                    saveState = false
                                }
                                launchSingleTop = true
                            }
                            onClearSharedIntent()
                        }
                    }

                    fun navigateTopLevel(id: String) {
                        navigateTopLevelDestination(navController, id)
                    }

                    // Handle clickable Android notification tap deep-links with strict UID verification
                    LaunchedEffect(
                        notificationDestinationFromIntent,
                        notificationAnalysisIdFromIntent,
                        notificationUidFromIntent,
                        session.user.uid
                    ) {
                        val dest = notificationDestinationFromIntent ?: return@LaunchedEffect
                        val targetUid = notificationUidFromIntent
                        if (!targetUid.isNullOrBlank() && targetUid != session.user.uid) {
                            LrNotificationHelper.clearAccountNotifications(context)
                            onClearNotificationIntent()
                            return@LaunchedEffect
                        }
                        when (dest) {
                            LrNotificationHelper.DEST_NOTIFICATIONS -> showNotificationsSheet = true
                            LrNotificationHelper.DEST_ACTIVITY -> navigateTopLevel("activity")
                            LrNotificationHelper.DEST_SAFETY -> navigateTopLevel("safety")
                            LrNotificationHelper.DEST_ANALYZE -> navigateTopLevel("analyze")
                            LrNotificationHelper.DEST_RESULT -> {
                                val targetId = notificationAnalysisIdFromIntent
                                if (!targetId.isNullOrBlank()) {
                                    viewModel.loadResultById(targetId)
                                    navController.navigate(AnalysisResultRoute(targetId)) {
                                        launchSingleTop = true
                                    }
                                } else {
                                    navigateTopLevel("activity")
                                }
                            }
                        }
                        onClearNotificationIntent()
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
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .padding(innerPadding)
                                ) {
                                    legacyMigrationResult?.let { migrationRes ->
                                        LegacyMigrationBanner(
                                            result = migrationRes,
                                            onDismiss = { viewModel.dismissLegacyMigrationNotice() }
                                        )
                                    }

                                    val globalCloudError = when (val op = cloudOperationState) {
                                        is CloudOperationState.PermissionDenied -> op.reason
                                        is CloudOperationState.SessionExpired -> op.reason
                                        is CloudOperationState.NetworkUnavailable -> op.reason
                                        is CloudOperationState.Failed -> op.reason
                                        else -> null
                                    }
                                    if (!globalCloudError.isNullOrBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = colors.secondaryBackground,
                                            border = BorderStroke(1.dp, colors.primaryText),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 6.dp)
                                                .clickable { viewModel.clearCloudOperationState() }
                                                .testTag("global_cloud_error_banner")
                                        ) {
                                            Text(
                                                text = "$globalCloudError (Tap to dismiss)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.primaryText,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }

                                    Box(modifier = Modifier.weight(1f)) {
                                        NavHost(
                                            navController = navController,
                                            startDestination = HomeRoute
                                        ) {
                                            composable<HomeRoute> {
                                                HomeScreen(
                                                    strings = strings,
                                                    recentActivity = recentActivity,
                                                    profile = cloudProfile ?: session.profile,
                                                    memoryAvatar = memoryAvatar,
                                                    syncBanner = syncBanner,
                                                    onOpenProfile = {
                                                        navController.navigate(ProfileRoute) { launchSingleTop = true }
                                                    },
                                                    onCheckSomething = { navigateTopLevel("analyze") },
                                                    onOpenTool = { type ->
                                                        when (type) {
                                                            AnalysisType.QR_CODE -> navController.navigate(QrScannerRoute) { launchSingleTop = true }
                                                            AnalysisType.APPLICATION_APK -> navController.navigate(ApkInspectorRoute) { launchSingleTop = true }
                                                            AnalysisType.IDENTITY_LOGIN -> navController.navigate(IdentitySafetyRoute) { launchSingleTop = true }
                                                            else -> navController.navigate(AnalyzeRoute(initialType = type.name)) { launchSingleTop = true }
                                                        }
                                                    },
                                                    onOpenActivity = { navigateTopLevel("activity") },
                                                    onOpenResult = { result ->
                                                        viewModel.setResultForView(result)
                                                        navController.navigate(AnalysisResultRoute(result.analysisId)) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onOpenSafetyGuidance = {
                                                        navController.navigate(SafetyRoute(initialSection = "personal")) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onOpenReportCybercrime = {
                                                        navController.navigate(CybercrimeReportRoute) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onOpenEmergency = {
                                                        navController.navigate(SafetyRoute(initialSection = "emergency")) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onOpenSettings = { navigateTopLevel("settings") },
                                                    unreadNotificationsCount = cloudNotifications.count { !it.read },
                                                    onOpenNotifications = { showNotificationsSheet = true }
                                                )
                                            }

                                            composable<ProfileRoute> {
                                                ProfileScreen(
                                                    strings = strings,
                                                    user = session.user,
                                                    profile = cloudProfile ?: session.profile,
                                                    memoryAvatar = memoryAvatar,
                                                    syncBanner = syncBanner,
                                                    saveNotice = profileSaveNotice,
                                                    onClearSaveNotice = { viewModel.clearProfileSaveNotice() },
                                                    onSaveProfile = { fn, ln, age, c, s, city, prof, disc, lang ->
                                                        viewModel.updateProfileDetails(fn, ln, age, c, s, city, prof, disc, lang)
                                                    },
                                                    onRemoveAvatar = { viewModel.removeProfileAvatar() },
                                                    onOpenAccountSecurity = {
                                                        navController.navigate(AccountSecurityRoute) { launchSingleTop = true }
                                                    },
                                                    onSignOut = { viewModel.signOut() },
                                                    onOpenDeleteAccount = {
                                                        navController.navigate(AccountDeletionRoute) { launchSingleTop = true }
                                                    },
                                                    onBack = { navController.popBackStack() },
                                                    onResendVerificationEmail = { viewModel.resendVerificationEmail() },
                                                    onCheckEmailVerified = { viewModel.checkEmailVerifiedNow() }
                                                )
                                            }

                                            composable<AccountSecurityRoute> {
                                                AccountSecurityScreen(
                                                    strings = strings,
                                                    user = session.user,
                                                    authRepository = viewModel.authRepository,
                                                    onRefreshUserSession = {
                                                        viewModel.refreshAuthUserSession()
                                                    },
                                                    onBack = { navController.popBackStack() }
                                                )
                                            }

                                            composable<AccountDeletionRoute> {
                                                AccountDeletionScreen(
                                                    strings = strings,
                                                    user = session.user,
                                                    authRepository = viewModel.authRepository,
                                                    deletionStatus = accountDeletionStatus,
                                                    onExecuteDelete = { viewModel.executeCompleteAccountDeletion() },
                                                    onResetStatus = { viewModel.resetAccountDeletionStatus() },
                                                    onBack = { navController.popBackStack() }
                                                )
                                            }

                                            composable<AnalyzeRoute> { entry ->
                                                val args = entry.toRoute<AnalyzeRoute>()
                                                val parsedType = args.initialType?.let { name ->
                                                    AnalysisType.entries.firstOrNull { it.name == name }
                                                }
                                                val prefillText = androidx.compose.runtime.remember(entry.id) {
                                                    viewModel.consumePendingAnalyzePrefillText()
                                                }
                                                AnalyzeScreen(
                                                    strings = strings,
                                                    preferences = prefs,
                                                    analysisState = analysisState,
                                                    ocrResult = ocrState,
                                                    isOcrLoading = isOcrLoading,
                                                    initialType = parsedType,
                                                    initialText = prefillText,
                                                    draftsByType = draftsByType,
                                                    onSaveDraft = { type, p, s, h, ocr ->
                                                        viewModel.saveDraft(type, p, s, h, ocr)
                                                    },
                                                    onDiscardDraft = { type -> viewModel.discardDraft(type) },
                                                    onSelectImageForOcr = { uri -> viewModel.extractImageOcrAndQr(uri) },
                                                    onClearOcr = { viewModel.clearOcrState() },
                                                    onOpenQrScanner = {
                                                        navController.navigate(QrScannerRoute) { launchSingleTop = true }
                                                    },
                                                    onOpenApkInspector = {
                                                        navController.navigate(ApkInspectorRoute) { launchSingleTop = true }
                                                    },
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
                                                        navController.navigate(AnalysisResultRoute(result.analysisId)) {
                                                            launchSingleTop = true
                                                        }
                                                    }
                                                )
                                            }

                                            composable<AnalysisResultRoute> { entry ->
                                                BackHandler { navController.popBackStack() }
                                                val args = entry.toRoute<AnalysisResultRoute>()
                                                LaunchedEffect(args.analysisId) {
                                                    val alreadyMatches = when (val st = selectedResultState) {
                                                        is SelectedAnalysisUiState.Loaded -> st.result.analysisId == args.analysisId
                                                        is SelectedAnalysisUiState.Loading -> st.analysisId == args.analysisId
                                                        else -> false
                                                    }
                                                    if (!alreadyMatches) {
                                                        viewModel.loadResultById(args.analysisId)
                                                    }
                                                }
                                                val successState = (analysisState as? AnalysisUiState.Success)
                                                    ?.takeIf { it.result.analysisId == args.analysisId }
                                                val aiBanner = successState?.aiErrorBanner
                                                val cloudSaveError = successState?.cloudSaveError
                                                val isAiEnhancing = successState?.isAiEnhancementInProgress ?: false

                                                when (val sel = selectedResultState) {
                                                    is SelectedAnalysisUiState.Loaded -> {
                                                        if (sel.result.analysisId == args.analysisId) {
                                                            AnalysisResultScreen(
                                                                result = sel.result,
                                                                strings = strings,
                                                                language = prefs.language,
                                                                aiBanner = aiBanner,
                                                                trustedContacts = trustedContacts,
                                                                onBack = { navController.popBackStack() },
                                                                onToggleSave = { viewModel.toggleSaveResult(it) },
                                                                onAnalyzeAnother = {
                                                                    viewModel.resetAnalysisState()
                                                                    navigateTopLevel("analyze")
                                                                },
                                                                onReportActivity = { summary ->
                                                                    viewModel.setPendingReportSummary(summary)
                                                                    navController.navigate(CybercrimeReportRoute) {
                                                                        launchSingleTop = true
                                                                    }
                                                                },
                                                                cloudSaveError = cloudSaveError,
                                                                maskContactIdentifiers = prefs.redactSensitiveInfo,
                                                                isAiEnhancementInProgress = isAiEnhancing,
                                                                onRetryCloudSave = { id -> viewModel.retryCloudSave(id) },
                                                                onReanalyze = { res -> viewModel.reanalyzeResult(res) },
                                                                onViewHistory = { navigateTopLevel("activity") },
                                                                onReturnHome = { navigateTopLevel("home") },
                                                                onReportIncorrectAssessment = { res, reason, onDone ->
                                                                    viewModel.reportIncorrectAssessment(res, reason, onDone)
                                                                }
                                                            )
                                                        } else {
                                                            SelectedResultStateScreen(
                                                                title = strings.sectionAssessment,
                                                                onBack = { navController.popBackStack() }
                                                            ) {
                                                                LrLoadingState(message = "Loading safety analysis record…")
                                                            }
                                                        }
                                                    }
                                                    is SelectedAnalysisUiState.Idle,
                                                    is SelectedAnalysisUiState.Loading -> {
                                                        SelectedResultStateScreen(
                                                            title = strings.sectionAssessment,
                                                            onBack = { navController.popBackStack() }
                                                        ) {
                                                            LrLoadingState(
                                                                message = "Loading safety analysis record…",
                                                                modifier = Modifier.testTag("result_loading_state")
                                                            )
                                                        }
                                                    }
                                                    is SelectedAnalysisUiState.NotFound -> {
                                                        SelectedResultStateScreen(
                                                            title = strings.sectionAssessment,
                                                            onBack = { navController.popBackStack() }
                                                        ) {
                                                            LrErrorState(
                                                                title = "Analysis record not found",
                                                                message = "This analysis record could not be found in your account history.",
                                                                retryLabel = "Retry",
                                                                onRetry = { viewModel.loadResultById(args.analysisId) },
                                                                modifier = Modifier.testTag("result_not_found_state")
                                                            )
                                                            Spacer(modifier = Modifier.height(12.dp))
                                                            LrSecondaryButton(
                                                                text = "Back to Activity",
                                                                onClick = { navigateTopLevel("activity") },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                    is SelectedAnalysisUiState.Deleted -> {
                                                        SelectedResultStateScreen(
                                                            title = strings.sectionAssessment,
                                                            onBack = { navController.popBackStack() }
                                                        ) {
                                                            LrErrorState(
                                                                title = "Analysis record deleted",
                                                                message = "This analysis record was deleted from your account.",
                                                                modifier = Modifier.testTag("result_deleted_state")
                                                            )
                                                            Spacer(modifier = Modifier.height(12.dp))
                                                            LrSecondaryButton(
                                                                text = "Back to Activity",
                                                                onClick = { navigateTopLevel("activity") },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                    is SelectedAnalysisUiState.AccessDenied -> {
                                                        SelectedResultStateScreen(
                                                            title = strings.sectionAssessment,
                                                            onBack = { navController.popBackStack() }
                                                        ) {
                                                            LrErrorState(
                                                                title = "Access unavailable",
                                                                message = sel.message,
                                                                modifier = Modifier.testTag("result_access_denied_state")
                                                            )
                                                            Spacer(modifier = Modifier.height(12.dp))
                                                            LrSecondaryButton(
                                                                text = "Return Home",
                                                                onClick = { navigateTopLevel("home") },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                    is SelectedAnalysisUiState.OfflineUnavailable -> {
                                                        SelectedResultStateScreen(
                                                            title = strings.sectionAssessment,
                                                            onBack = { navController.popBackStack() }
                                                        ) {
                                                            LrErrorState(
                                                                title = "Offline — record unavailable",
                                                                message = sel.message,
                                                                retryLabel = "Retry",
                                                                onRetry = { viewModel.loadResultById(args.analysisId) },
                                                                modifier = Modifier.testTag("result_offline_state")
                                                            )
                                                            Spacer(modifier = Modifier.height(12.dp))
                                                            LrSecondaryButton(
                                                                text = "Back to Activity",
                                                                onClick = { navigateTopLevel("activity") },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                    is SelectedAnalysisUiState.Error -> {
                                                        SelectedResultStateScreen(
                                                            title = strings.sectionAssessment,
                                                            onBack = { navController.popBackStack() }
                                                        ) {
                                                            LrErrorState(
                                                                title = "Unable to load record",
                                                                message = sel.message,
                                                                retryLabel = "Retry",
                                                                onRetry = { viewModel.loadResultById(args.analysisId) },
                                                                modifier = Modifier.testTag("result_error_state")
                                                            )
                                                            Spacer(modifier = Modifier.height(12.dp))
                                                            LrSecondaryButton(
                                                                text = "Back to Activity",
                                                                onClick = { navigateTopLevel("activity") },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            composable<ActivityRoute> {
                                                ActivityScreen(
                                                    strings = strings,
                                                    records = allActivity,
                                                    historyEnabled = prefs.saveAnalysisHistory,
                                                    maskContactIdentifiers = prefs.redactSensitiveInfo,
                                                    onOpenResult = { result ->
                                                        viewModel.setResultForView(result)
                                                        navController.navigate(AnalysisResultRoute(result.analysisId)) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onDeleteRecord = { viewModel.deleteActivity(it) },
                                                    onDeleteRecords = { viewModel.deleteActivities(it) },
                                                    onClearAll = { viewModel.clearHistory() },
                                                    onAnalyzeNow = { navigateTopLevel("analyze") },
                                                    savedOnlyFilter = savedOnlyFilter,
                                                    hasMoreRecords = hasMoreAnalyses,
                                                    isLoadingMore = isLoadingMoreAnalyses,
                                                    loadMoreError = analysesLoadError,
                                                    onToggleSavedOnly = { viewModel.setSavedOnlyFilter(it) },
                                                    onLoadMore = { viewModel.loadMoreAnalyses() },
                                                    onRetryLoadMore = { viewModel.retryLoadMoreAnalyses() },
                                                    operationBanner = globalCloudError,
                                                    onDismissOperationBanner = { viewModel.clearCloudOperationState() }
                                                )
                                            }

                                            composable<SafetyRoute> { entry ->
                                                val args = entry.toRoute<SafetyRoute>()
                                                SafetyCenterScreen(
                                                    strings = strings,
                                                    language = prefs.language,
                                                    initialSection = args.initialSection,
                                                    onOpenIdentityChecklists = {
                                                        navController.navigate(IdentitySafetyRoute) { launchSingleTop = true }
                                                    },
                                                    onOpenReporting = {
                                                        navController.navigate(CybercrimeReportRoute) { launchSingleTop = true }
                                                    }
                                                )
                                            }

                                            composable<SettingsRoute> {
                                                SettingsScreen(
                                                    strings = strings,
                                                    preferences = prefs,
                                                    trustedContactsCount = trustedContacts.size,
                                                    profile = cloudProfile ?: session.profile,
                                                    memoryAvatar = memoryAvatar,
                                                    syncBanner = syncBanner,
                                                    onOpenProfile = {
                                                        navController.navigate(ProfileRoute) { launchSingleTop = true }
                                                    },
                                                    onOpenAccountSecurity = {
                                                        navController.navigate(AccountSecurityRoute) { launchSingleTop = true }
                                                    },
                                                    onSignOut = { viewModel.signOut() },
                                                    onOpenDeleteAccount = {
                                                        navController.navigate(AccountDeletionRoute) { launchSingleTop = true }
                                                    },
                                                    onSetThemeMode = { viewModel.setThemeMode(it) },
                                                    onSetLanguage = { viewModel.setLanguage(it) },
                                                    onSetLocalOnly = { viewModel.setLocalOnlyProcessing(it) },
                                                    onSetAiAssisted = { viewModel.grantAiConsentAndEnable(it) },
                                                    onSetSaveHistory = { viewModel.setSaveAnalysisHistory(it) },
                                                    onSetRedactSensitive = { viewModel.setRedactSensitiveInfo(it) },
                                                    onSetRetentionDays = { viewModel.setDataRetentionDays(it) },
                                                    onClearHistory = { viewModel.clearHistory() },
                                                    onSetNotificationsEnabled = { viewModel.setNotificationsEnabled(it) },
                                                    onSetSafetyReminders = { viewModel.setSafetyRemindersEnabled(it) },
                                                    onSetAnalysisNotifications = { viewModel.setAnalysisNotificationsEnabled(it) },
                                                    onOpenTrustedContacts = {
                                                        navController.navigate(TrustedContactsRoute) { launchSingleTop = true }
                                                    },
                                                    onOpenAttackLab = {
                                                        navController.navigate(AttackLabRoute) { launchSingleTop = true }
                                                    }
                                                )
                                            }

                                            composable<QrScannerRoute> {
                                                BackHandler { navController.popBackStack() }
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
                                                        navController.navigate(AnalysisResultRoute(result.analysisId)) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onBack = { navController.popBackStack() },
                                                    onClearQrOcr = { viewModel.clearQrOcrState() }
                                                )
                                            }

                                            composable<ApkInspectorRoute> {
                                                BackHandler { navController.popBackStack() }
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
                                                        navController.navigate(AnalysisResultRoute(result.analysisId)) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onBack = { navController.popBackStack() }
                                                )
                                            }

                                            composable<IdentitySafetyRoute> {
                                                BackHandler { navController.popBackStack() }
                                                IdentitySafetyScreen(
                                                    checklistStates = checklistStates,
                                                    onToggleChecklist = { cid, iid, checked ->
                                                        viewModel.toggleChecklistItem(cid, iid, checked)
                                                    },
                                                    onAnalyzeLoginAlert = {
                                                        navController.navigate(AnalyzeRoute(initialType = AnalysisType.IDENTITY_LOGIN.name)) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    onBack = { navController.popBackStack() }
                                                )
                                            }

                                            composable<CybercrimeReportRoute> { entry ->
                                                BackHandler { navController.popBackStack() }
                                                val initialSummary = androidx.compose.runtime.remember(entry.id) {
                                                    viewModel.consumePendingReportSummary()
                                                }
                                                CybercrimeReportingScreen(
                                                    initialSummary = initialSummary,
                                                    onBack = { navController.popBackStack() },
                                                    canSaveDraft = true,
                                                    savedDrafts = cloudReports,
                                                    onSaveReportDraft = { title, cat, notes, existingId, onDone ->
                                                        viewModel.saveIncidentReportDraft(
                                                            title = title,
                                                            category = cat,
                                                            notes = notes,
                                                            existingReportId = existingId,
                                                            onDone = onDone
                                                        )
                                                    },
                                                    onDeleteReportDraft = { reportId, onDone ->
                                                        viewModel.deleteIncidentReportDraft(reportId, onDone)
                                                    }
                                                )
                                            }

                                            composable<TrustedContactsRoute> {
                                                BackHandler { navController.popBackStack() }
                                                TrustedContactsScreen(
                                                    contacts = trustedContacts,
                                                    onSaveContact = { viewModel.saveTrustedContact(it) },
                                                    onDeleteContact = { viewModel.deleteTrustedContact(it) },
                                                    onBack = { navController.popBackStack() },
                                                    contactSaveError = contactSaveError,
                                                    onDismissSaveError = { viewModel.clearContactSaveError() }
                                                )
                                            }

                                            composable<AttackLabRoute> {
                                                BackHandler { navController.popBackStack() }
                                                AttackLabScreen(onBack = { navController.popBackStack() })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun navigateTopLevelDestination(
    navController: NavHostController,
    id: String
) {
    if (id == "home") {
        val popped = navController.popBackStack<HomeRoute>(inclusive = false)
        if (!popped) {
            navController.navigate(HomeRoute) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
        return
    }
    val route: Any = when (id) {
        "analyze" -> AnalyzeRoute()
        "activity" -> ActivityRoute
        "safety" -> SafetyRoute()
        "settings" -> SettingsRoute
        else -> HomeRoute
    }
    navController.navigate(route) {
        popUpTo<HomeRoute> {
            inclusive = false
            saveState = false
        }
        launchSingleTop = true
    }
}

@Composable
private fun SelectedResultStateScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = LocalLrColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            LrTopBar(title = title, onBack = onBack)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    content()
                }
            }
        }
    }
}
