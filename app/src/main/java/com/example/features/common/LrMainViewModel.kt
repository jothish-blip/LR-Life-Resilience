package com.example.features.common

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.authentication.AuthOperationOutcome
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthSessionState
import com.example.core.authentication.AuthUserSummary
import com.example.core.authentication.AuthValidators
import com.example.core.authentication.PhoneCodeStartResult
import com.example.core.common.LrNotificationHelper
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.RemoteConfigHelper
import com.example.core.firebase.RemoteConfigSnapshot
import com.example.core.localization.AppLanguage
import com.example.data.local.DeviceOnlySettings
import com.example.data.local.DevicePreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.model.CloudIncidentReport
import com.example.data.model.CloudNotificationRecord
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserPreferences
import com.example.data.model.CloudUserProfile
import com.example.data.remote.AvatarUploadState
import com.example.data.remote.CloudStreamState
import com.example.data.remote.CloudUserRepository
import com.example.data.remote.ProfileFetchResult
import com.example.data.remote.ProfilePhotoManager
import com.example.data.repository.LegacyMigrationExecutionResult
import com.example.data.repository.LegacyRecordSummary
import com.example.data.repository.LegacyRoomMigrationManager
import com.example.domain.analysis.ApkAnalyzer
import com.example.domain.analysis.GeminiSafetyEngine
import com.example.domain.analysis.ImageExtractionResult
import com.example.domain.analysis.OcrAndImageHelper
import com.example.domain.analysis.UniversalAnalysisCoordinator
import com.example.domain.model.AnalysisInputRequest
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.ApkInspectionMetadata
import com.example.domain.model.ConsentRecord
import com.example.domain.model.TrustedContact
import com.example.ui.theme.ThemeMode
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

sealed interface AnalysisUiState {
    data object Idle : AnalysisUiState
    data object Loading : AnalysisUiState
    data class Success(
        val result: AnalysisResult,
        val aiErrorBanner: String? = null,
        val redactedTypes: List<String> = emptyList()
    ) : AnalysisUiState
    data class Error(val message: String) : AnalysisUiState
}

data class PersonalizedOnboardingDraft(
    val firstName: String = "",
    val lastName: String = "",
    val age: Int = 18,
    val ageEligible: Boolean = age in AuthValidators.MIN_ADULT_AGE_YEARS..AuthValidators.MAX_ADULT_AGE_YEARS,
    val country: String = "India",
    val stateOrRegion: String = "",
    val cityOrTown: String = "",
    val preferredLanguage: AppLanguage = AppLanguage.ENGLISH,
    val profession: String = "",
    val discoverySource: String = "",
    val privacyAcknowledged: Boolean = false,
    val aiConsentGranted: Boolean = false
)

sealed interface AccountDeletionStatus {
    data object Idle : AccountDeletionStatus
    data class Running(val stepDescription: String) : AccountDeletionStatus
    data object RequiresReauthentication : AccountDeletionStatus
    data class Failed(val reason: String, val partialDetails: String? = null) : AccountDeletionStatus
    data object Completed : AccountDeletionStatus
}

class LrMainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context
        get() = getApplication<Application>().applicationContext

    private val devicePrefsRepo = DevicePreferencesRepository(application.applicationContext)
    val authRepository = AuthRepository(application.applicationContext)
    val cloudRepo = CloudUserRepository(application.applicationContext)
    val photoManager = ProfilePhotoManager(application.applicationContext)
    private val legacyMigrationManager = LegacyRoomMigrationManager(application.applicationContext, cloudRepo)
    private val geminiEngine = GeminiSafetyEngine()

    private val coordinator = UniversalAnalysisCoordinator(
        context = application.applicationContext,
        repository = null,
        geminiEngine = geminiEngine,
        onSaveResult = { sanitizedResult ->
            val uid = activeUid
            val gen = sessionGeneration.get()
            if (!uid.isNullOrBlank() &&
                sessionGeneration.get() == gen &&
                _cloudPreferencesLoaded.value &&
                _preferences.value.saveAnalysisHistory
            ) {
                cloudRepo.saveAnalysis(uid, sanitizedResult)
            }
        }
    )

    private val sessionGeneration = AtomicLong(0L)
    @Volatile
    private var activeUid: String? = null
    private var sessionJobs = mutableListOf<Job>()
    private var lastResendToken: PhoneAuthProvider.ForceResendingToken? = null

    val deviceSettings: StateFlow<DeviceOnlySettings> = devicePrefsRepo.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = DeviceOnlySettings()
    )

    private val _sessionState = MutableStateFlow<AuthSessionState>(AuthSessionState.Initializing)
    val sessionState: StateFlow<AuthSessionState> = _sessionState.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authRequiresConsole = MutableStateFlow(false)
    val authRequiresConsole: StateFlow<Boolean> = _authRequiresConsole.asStateFlow()

    private val _authInfoMessage = MutableStateFlow<String?>(null)
    val authInfoMessage: StateFlow<String?> = _authInfoMessage.asStateFlow()

    private fun defaultUnloadedPreferences(): UserPreferences = UserPreferences(
        onboardingCompleted = false,
        localOnlyProcessing = true,
        aiAssistedAnalysis = false,
        externalAiConsentGranted = false,
        saveAnalysisHistory = false,
        notificationsEnabled = false
    )

    private val _preferences = MutableStateFlow(defaultUnloadedPreferences())
    val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

    private val _cloudPreferencesLoaded = MutableStateFlow(false)
    val cloudPreferencesLoaded: StateFlow<Boolean> = _cloudPreferencesLoaded.asStateFlow()

    private val _cloudProfile = MutableStateFlow<CloudUserProfile?>(null)
    val cloudProfile: StateFlow<CloudUserProfile?> = _cloudProfile.asStateFlow()

    private val _syncBanner = MutableStateFlow(CloudSyncStatusBanner.SYNCED)
    val syncBanner: StateFlow<CloudSyncStatusBanner> = _syncBanner.asStateFlow()

    private val _allActivity = MutableStateFlow<List<AnalysisResult>>(emptyList())
    val allActivity: StateFlow<List<AnalysisResult>> = _allActivity.asStateFlow()

    private val _recentActivity = MutableStateFlow<List<AnalysisResult>>(emptyList())
    val recentActivity: StateFlow<List<AnalysisResult>> = _recentActivity.asStateFlow()

    private val _trustedContacts = MutableStateFlow<List<TrustedContact>>(emptyList())
    val trustedContacts: StateFlow<List<TrustedContact>> = _trustedContacts.asStateFlow()

    private val _checklistStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val checklistStates: StateFlow<Map<String, Boolean>> = _checklistStates.asStateFlow()

    private val _consentRecords = MutableStateFlow<List<ConsentRecord>>(emptyList())
    val consentRecords: StateFlow<List<ConsentRecord>> = _consentRecords.asStateFlow()

    private val _cloudReports = MutableStateFlow<List<CloudIncidentReport>>(emptyList())
    val cloudReports: StateFlow<List<CloudIncidentReport>> = _cloudReports.asStateFlow()

    private val _cloudNotifications = MutableStateFlow<List<CloudNotificationRecord>>(emptyList())
    val cloudNotifications: StateFlow<List<CloudNotificationRecord>> = _cloudNotifications.asStateFlow()

    val memoryAvatar: StateFlow<ImageBitmap?> = photoManager.memoryAvatar
    val avatarUploadState: StateFlow<AvatarUploadState> = photoManager.uploadState

    private val _legacySummary = MutableStateFlow<LegacyRecordSummary?>(null)
    val legacySummary: StateFlow<LegacyRecordSummary?> = _legacySummary.asStateFlow()

    private val _legacyMigrationResult = MutableStateFlow<LegacyMigrationExecutionResult?>(null)
    val legacyMigrationResult: StateFlow<LegacyMigrationExecutionResult?> = _legacyMigrationResult.asStateFlow()

    private val _analysisState = MutableStateFlow<AnalysisUiState>(AnalysisUiState.Idle)
    val analysisState: StateFlow<AnalysisUiState> = _analysisState.asStateFlow()

    private val _selectedResult = MutableStateFlow<AnalysisResult?>(null)
    val selectedResult: StateFlow<AnalysisResult?> = _selectedResult.asStateFlow()

    private val _ocrState = MutableStateFlow<ImageExtractionResult?>(null)
    val ocrState: StateFlow<ImageExtractionResult?> = _ocrState.asStateFlow()

    private val _qrOcrState = MutableStateFlow<ImageExtractionResult?>(null)
    val qrOcrState: StateFlow<ImageExtractionResult?> = _qrOcrState.asStateFlow()

    private val _isOcrLoading = MutableStateFlow(false)
    val isOcrLoading: StateFlow<Boolean> = _isOcrLoading.asStateFlow()

    private val _installedApps = MutableStateFlow<List<ApkInspectionMetadata>>(emptyList())
    val installedApps: StateFlow<List<ApkInspectionMetadata>> = _installedApps.asStateFlow()

    private val _apkError = MutableStateFlow<String?>(null)
    val apkError: StateFlow<String?> = _apkError.asStateFlow()

    private val _contactSaveError = MutableStateFlow<String?>(null)
    val contactSaveError: StateFlow<String?> = _contactSaveError.asStateFlow()

    private val _profileSaveNotice = MutableStateFlow<String?>(null)
    val profileSaveNotice: StateFlow<String?> = _profileSaveNotice.asStateFlow()

    private val _isSavingOnboarding = MutableStateFlow(false)
    val isSavingOnboarding: StateFlow<Boolean> = _isSavingOnboarding.asStateFlow()

    private val _accountDeletionStatus = MutableStateFlow<AccountDeletionStatus>(AccountDeletionStatus.Idle)
    val accountDeletionStatus: StateFlow<AccountDeletionStatus> = _accountDeletionStatus.asStateFlow()

    val remoteConfig: StateFlow<RemoteConfigSnapshot> = RemoteConfigHelper.snapshot

    private var activeAnalysisJob: Job? = null

    init {
        viewModelScope.launch {
            RemoteConfigHelper.fetchAndActivateSafe(appContext)
        }
        viewModelScope.launch {
            authRepository.observeAuthUser().collect { user ->
                handleAuthUserChanged(user)
            }
        }
    }

    private fun isSameSession(originUid: String?, originGen: Long): Boolean =
        !originUid.isNullOrBlank() && activeUid == originUid && sessionGeneration.get() == originGen

    private suspend fun handleAuthUserChanged(user: AuthUserSummary?) {
        val currentState = _sessionState.value
        if (user == null) {
            if (currentState is AuthSessionState.AccountDeletionInProgress) return
            teardownAccountScope()
            if (currentState !is AuthSessionState.AwaitingPhoneVerification &&
                currentState !is AuthSessionState.SessionExpiredOrRevoked &&
                currentState !is AuthSessionState.AccountDisabled &&
                currentState !is AuthSessionState.AuthUnavailable
            ) {
                _sessionState.value = AuthSessionState.Unauthenticated()
            }
            return
        }

        val emailOnlyUnverified = user.linkedProviderIds == listOf("password") && !user.emailVerified
        if (emailOnlyUnverified) {
            teardownAccountScope()
            _sessionState.value = AuthSessionState.AwaitingEmailVerification(user)
            return
        }

        if (activeUid == user.uid &&
            (currentState is AuthSessionState.AuthenticatedOnboardingComplete ||
                currentState is AuthSessionState.AuthenticatedOnboardingIncomplete ||
                currentState is AuthSessionState.AuthenticatedProfileLoading)
        ) {
            when (currentState) {
                is AuthSessionState.AuthenticatedOnboardingComplete -> {
                    _sessionState.value = currentState.copy(user = user)
                }
                is AuthSessionState.AuthenticatedOnboardingIncomplete -> {
                    _sessionState.value = currentState.copy(user = user)
                }
                is AuthSessionState.AuthenticatedProfileLoading -> {
                    _sessionState.value = currentState.copy(user = user)
                }
                else -> {}
            }
            return
        }

        // Clean account switch / fresh login isolation (LR-SEC-001, LR-SEC-004)
        teardownAccountScope()
        val gen = sessionGeneration.incrementAndGet()
        activeUid = user.uid
        _sessionState.value = AuthSessionState.AuthenticatedProfileLoading(user, gen)

        when (val statusCheck = authRepository.verifyActiveSessionNotRevokedOrDisabled()) {
            is AuthOperationOutcome.AccountDisabled -> {
                if (isSameSession(user.uid, gen)) {
                    teardownAccountScope()
                    authRepository.signOutCompletely()
                    _sessionState.value = AuthSessionState.AccountDisabled(statusCheck.message)
                }
                return
            }
            is AuthOperationOutcome.RequiresRecentLogin -> {
                if (isSameSession(user.uid, gen)) {
                    teardownAccountScope()
                    authRepository.signOutCompletely()
                    _sessionState.value = AuthSessionState.SessionExpiredOrRevoked(statusCheck.message)
                }
                return
            }
            else -> {}
        }

        if (!isSameSession(user.uid, gen)) return

        when (val profileRes = cloudRepo.fetchUserProfileDetailed(user.uid)) {
            is ProfileFetchResult.Found -> {
                if (!isSameSession(user.uid, gen)) return
                val fetchedProfile = profileRes.profile
                if (fetchedProfile.accountStatus.equals("DELETING", ignoreCase = true)) {
                    _cloudProfile.value = null
                    _sessionState.value = AuthSessionState.ProfileLoadFailed(
                        user = user,
                        reason = "This account is locked or awaiting deletion.",
                        sessionGeneration = gen
                    )
                    return
                }
                if (fetchedProfile.onboardingCompleted) {
                    _cloudProfile.value = fetchedProfile
                    _sessionState.value = AuthSessionState.AuthenticatedOnboardingComplete(user, fetchedProfile, gen)
                    attachAccountScopedListeners(user, gen)
                    launchAvatarLoad(user.uid, fetchedProfile.photoStoragePath, gen)
                    checkLegacyLocalDataOnce(gen)
                } else {
                    _cloudProfile.value = fetchedProfile
                    _sessionState.value = AuthSessionState.AuthenticatedOnboardingIncomplete(user, gen)
                }
            }
            ProfileFetchResult.NotCreatedYet -> {
                if (!isSameSession(user.uid, gen)) return
                _cloudProfile.value = null
                _sessionState.value = AuthSessionState.AuthenticatedOnboardingIncomplete(user, gen)
            }
            is ProfileFetchResult.Failure -> {
                if (!isSameSession(user.uid, gen)) return
                _cloudProfile.value = null
                _sessionState.value = AuthSessionState.ProfileLoadFailed(
                    user = user,
                    reason = FirebaseProvider.toUserSafeErrorMessage(
                        profileRes.error,
                        "Unable to load your cloud profile. Check connectivity and try again."
                    ),
                    sessionGeneration = gen
                )
            }
        }
    }

    fun retryLoadUserProfile() {
        viewModelScope.launch {
            val current = authRepository.currentUserSummary() ?: run {
                _sessionState.value = AuthSessionState.Unauthenticated()
                return@launch
            }
            activeUid = null
            handleAuthUserChanged(current)
        }
    }

    private fun attachAccountScopedListeners(user: AuthUserSummary, gen: Long) {
        val uid = user.uid
        fun isCurrentSession(): Boolean = isSameSession(uid, gen)

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeUserProfile(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready && state.data != null) {
                    val profile = state.data
                    _cloudProfile.value = profile
                    _syncBanner.value = state.syncBanner
                    if (profile.onboardingCompleted) {
                        _sessionState.value = AuthSessionState.AuthenticatedOnboardingComplete(user, profile, gen)
                    }
                } else if (state is CloudStreamState.Error && state.isPermissionDenied) {
                    _syncBanner.value = CloudSyncStatusBanner.PERMISSION_DENIED
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observePreferences(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _cloudPreferencesLoaded.value = true
                    val cloudPrefs = state.data
                    if (cloudPrefs != null) {
                        val domainPrefs = cloudPrefs.toUserPreferences(onboardingCompleted = true)
                        _preferences.value = domainPrefs
                        devicePrefsRepo.setThemeMode(domainPrefs.themeMode)
                        devicePrefsRepo.setLanguage(domainPrefs.language)
                        cloudRepo.pruneExpiredAnalyses(uid, domainPrefs.dataRetentionDays)
                    }
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeAnalyses(uid, 100L).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        _allActivity.value = state.data
                        _recentActivity.value = state.data.take(5)
                        _syncBanner.value = state.syncBanner
                    }
                    is CloudStreamState.Error -> {
                        _syncBanner.value = if (state.isPermissionDenied) {
                            CloudSyncStatusBanner.PERMISSION_DENIED
                        } else {
                            CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY
                        }
                    }
                    CloudStreamState.Loading -> _syncBanner.value = CloudSyncStatusBanner.SYNCING
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeTrustedContacts(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _trustedContacts.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeChecklistStates(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _checklistStates.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeConsents(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _consentRecords.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeReports(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _cloudReports.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeNotifications(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _cloudNotifications.value = state.data
                }
            }
        }
    }

    private fun launchAvatarLoad(uid: String, storagePath: String?, gen: Long) {
        sessionJobs += viewModelScope.launch {
            if (sessionGeneration.get() == gen && activeUid == uid) {
                photoManager.loadAvatarIntoMemory(uid, storagePath)
            }
        }
    }

    private fun checkLegacyLocalDataOnce(gen: Long) {
        sessionJobs += viewModelScope.launch(Dispatchers.IO) {
            if (!legacyMigrationManager.hasLegacyDatabaseFile()) return@launch
            val summary = legacyMigrationManager.inspectLegacySummary()
            if (sessionGeneration.get() == gen && summary.hasLegacyData) {
                _legacySummary.value = summary
            }
        }
    }

    private fun teardownAccountScope() {
        sessionGeneration.incrementAndGet()
        activeUid = null
        activeAnalysisJob?.cancel()
        sessionJobs.forEach { it.cancel() }
        sessionJobs.clear()
        _preferences.value = defaultUnloadedPreferences()
        _cloudPreferencesLoaded.value = false
        _allActivity.value = emptyList()
        _recentActivity.value = emptyList()
        _trustedContacts.value = emptyList()
        _checklistStates.value = emptyMap()
        _consentRecords.value = emptyList()
        _cloudReports.value = emptyList()
        _cloudNotifications.value = emptyList()
        _cloudProfile.value = null
        _selectedResult.value = null
        _legacySummary.value = null
        _legacyMigrationResult.value = null
        _contactSaveError.value = null
        _profileSaveNotice.value = null
        _isSavingOnboarding.value = false
        _accountDeletionStatus.value = AccountDeletionStatus.Idle
        _analysisState.value = AnalysisUiState.Idle
        clearOcrState()
        clearQrOcrState()
        photoManager.clearInMemoryCache()
        purgeTemporaryAppDirs()
    }

    private fun purgeTemporaryAppDirs() {
        listOf("apk_inspect", "ocr_tmp", "share_tmp", "ocr_cache").forEach { dir ->
            runCatching { File(appContext.cacheDir, dir).deleteRecursively() }
        }
    }

    // ---- Authentication Actions ----

    fun clearAuthMessages() {
        _authError.value = null
        _authRequiresConsole.value = false
        _authInfoMessage.value = null
    }

    fun signInWithGoogle(activityContext: Context, silentOnly: Boolean = false) {
        viewModelScope.launch {
            clearAuthMessages()
            if (!silentOnly) {
                _sessionState.value = AuthSessionState.Authenticating("Google")
            }
            val outcome = if (silentOnly) {
                authRepository.trySilentGoogleSignIn(activityContext)
            } else {
                authRepository.signInWithGoogleInteractive(activityContext)
            }
            handleAuthOutcome(outcome, restoreUnauthIfCancelled = !silentOnly)
        }
    }

    fun startPhoneOtp(activityContext: Context, rawPhone: String, isResend: Boolean = false) {
        val e164 = AuthValidators.normalizePhoneToE164(rawPhone)
        if (e164 == null) {
            _authError.value = "Enter a valid mobile number with country code (e.g., +91 9876543210)."
            return
        }
        viewModelScope.launch {
            clearAuthMessages()
            _sessionState.value = AuthSessionState.Authenticating("Mobile OTP")
            when (
                val res = authRepository.startPhoneNumberVerification(
                    activityContext = activityContext,
                    phoneE164 = e164,
                    forceResendingToken = if (isResend) lastResendToken else null
                )
            ) {
                is PhoneCodeStartResult.CodeSent -> {
                    lastResendToken = res.resendToken
                    _sessionState.value = AuthSessionState.AwaitingPhoneVerification(
                        phoneE164 = e164,
                        verificationId = res.verificationId,
                        resendAvailableAtEpochMs = System.currentTimeMillis() + 60_000L
                    )
                }
                is PhoneCodeStartResult.AutoVerified -> {
                    val outcome = authRepository.signInWithPhoneCredential(res.credential)
                    handleAuthOutcome(outcome, restoreUnauthIfCancelled = true)
                }
                is PhoneCodeStartResult.Failed -> {
                    _authError.value = res.message
                    _authRequiresConsole.value = res.requiresConsoleActivation
                    _sessionState.value = AuthSessionState.Unauthenticated()
                }
            }
        }
    }

    fun verifyPhoneOtp(code: String) {
        val awaiting = _sessionState.value as? AuthSessionState.AwaitingPhoneVerification ?: return
        if (code.trim().length < 6) {
            _authError.value = "Enter the 6-digit SMS verification code."
            return
        }
        viewModelScope.launch {
            clearAuthMessages()
            val outcome = authRepository.verifyPhoneOtpAndSignIn(awaiting.verificationId, code)
            if (outcome is AuthOperationOutcome.Failure) {
                _authError.value = outcome.userMessage
            }
        }
    }

    fun cancelPhoneVerification() {
        clearAuthMessages()
        _sessionState.value = AuthSessionState.Unauthenticated()
    }

    fun signInWithEmail(email: String, password: String) {
        viewModelScope.launch {
            clearAuthMessages()
            _sessionState.value = AuthSessionState.Authenticating("Email")
            val outcome = authRepository.signInWithEmail(email, password)
            handleAuthOutcome(outcome, restoreUnauthIfCancelled = true)
        }
    }

    fun registerWithEmail(email: String, password: String) {
        viewModelScope.launch {
            clearAuthMessages()
            _sessionState.value = AuthSessionState.Authenticating("Email registration")
            val outcome = authRepository.createAccountWithEmail(email, password)
            handleAuthOutcome(outcome, restoreUnauthIfCancelled = true)
        }
    }

    fun resendVerificationEmail() {
        viewModelScope.launch {
            clearAuthMessages()
            when (val res = authRepository.resendEmailVerification()) {
                is AuthOperationOutcome.VerificationEmailSent ->
                    _authInfoMessage.value = "Verification link sent. Open your inbox and verify before continuing."
                is AuthOperationOutcome.Failure -> _authError.value = res.userMessage
                else -> {}
            }
        }
    }

    fun checkEmailVerifiedNow() {
        viewModelScope.launch {
            clearAuthMessages()
            when (val res = authRepository.refreshUserVerificationStatus()) {
                is AuthOperationOutcome.Success -> {
                    if (res.user.emailVerified) {
                        handleAuthUserChanged(res.user)
                    } else {
                        _authError.value = "Email is still unverified. Click the verification link in your inbox, then tap Check Again."
                    }
                }
                is AuthOperationOutcome.Failure -> _authError.value = res.userMessage
                else -> {}
            }
        }
    }

    fun refreshAuthUserSession() {
        viewModelScope.launch {
            val res = authRepository.refreshUserVerificationStatus()
            if (res is AuthOperationOutcome.Success) {
                handleAuthUserChanged(res.user)
            }
        }
    }

    fun sendPasswordReset(email: String) {
        viewModelScope.launch {
            clearAuthMessages()
            when (val res = authRepository.sendPasswordReset(email)) {
                is AuthOperationOutcome.VerificationEmailSent ->
                    _authInfoMessage.value = "Password reset link sent if an account exists for that email."
                is AuthOperationOutcome.Failure -> _authError.value = res.userMessage
                else -> {}
            }
        }
    }

    private fun handleAuthOutcome(outcome: AuthOperationOutcome, restoreUnauthIfCancelled: Boolean) {
        when (outcome) {
            is AuthOperationOutcome.Success -> { /* AuthStateListener drives session transition */ }
            AuthOperationOutcome.Cancelled -> {
                if (restoreUnauthIfCancelled) _sessionState.value = AuthSessionState.Unauthenticated()
            }
            is AuthOperationOutcome.AccountDisabled -> {
                _authError.value = outcome.message
                _sessionState.value = AuthSessionState.AccountDisabled(outcome.message)
            }
            is AuthOperationOutcome.RequiresRecentLogin -> {
                _authError.value = outcome.message
                _sessionState.value = AuthSessionState.Unauthenticated()
            }
            is AuthOperationOutcome.Failure -> {
                _authError.value = outcome.userMessage
                _authRequiresConsole.value = outcome.requiresConsoleActivation
                _sessionState.value = AuthSessionState.Unauthenticated()
            }
            else -> {
                _sessionState.value = AuthSessionState.Unauthenticated()
            }
        }
    }

    // ---- 6-Step Personalized Onboarding Completion ----

    fun completePersonalizedOnboarding(draft: PersonalizedOnboardingDraft) {
        val state = _sessionState.value as? AuthSessionState.AuthenticatedOnboardingIncomplete ?: return
        val uid = state.user.uid
        val gen = state.sessionGeneration
        if (draft.age !in AuthValidators.MIN_ADULT_AGE_YEARS..AuthValidators.MAX_ADULT_AGE_YEARS) {
            _authError.value = "You must be between 18 and 120 years old to create an LR account."
            return
        }
        viewModelScope.launch {
            _isSavingOnboarding.value = true
            _authError.value = null
            try {
                val profile = CloudUserProfile(
                    uid = uid,
                    firstName = draft.firstName.trim(),
                    lastName = draft.lastName.trim(),
                    age = draft.age,
                    ageEligible = draft.age >= AuthValidators.MIN_ADULT_AGE_YEARS,
                    country = draft.country.trim().ifBlank { "India" },
                    stateOrRegion = draft.stateOrRegion.trim(),
                    cityOrTown = draft.cityOrTown.trim().takeIf { it.isNotBlank() },
                    preferredLanguage = draft.preferredLanguage.code,
                    profession = draft.profession.trim(),
                    discoverySource = draft.discoverySource.trim().takeIf { it.isNotBlank() },
                    photoStoragePath = null,
                    photoDownloadUrl = null,
                    linkedProviders = state.user.linkedProviderIds,
                    onboardingCompleted = true,
                    privacyAcknowledged = draft.privacyAcknowledged,
                    aiConsentGranted = draft.aiConsentGranted,
                    accountStatus = "ACTIVE"
                )

                val currentDevice = deviceSettings.value
                val cloudPrefs = CloudUserPreferences(
                    themeMode = currentDevice.themeMode.name,
                    language = draft.preferredLanguage.code,
                    localOnlyProcessing = false,
                    aiAssistedAnalysis = draft.aiConsentGranted,
                    externalAiConsentGranted = draft.aiConsentGranted,
                    saveAnalysisHistory = true,
                    redactSensitiveInfo = true,
                    dataRetentionDays = 30
                )

                cloudRepo.completeOnboardingAtomically(
                    uid = uid,
                    profile = profile,
                    preferences = cloudPrefs,
                    privacyConsentGranted = draft.privacyAcknowledged,
                    aiConsentGranted = draft.aiConsentGranted,
                    welcomeTitle = "LR Account Configured",
                    welcomeBody = "Cloud profile and UID-isolated security sync are active."
                ).getOrThrow()

                devicePrefsRepo.setLanguage(draft.preferredLanguage)

                if (isSameSession(uid, gen)) {
                    _cloudProfile.value = profile
                    _preferences.value = cloudPrefs.toUserPreferences(onboardingCompleted = true)
                    _cloudPreferencesLoaded.value = true
                    _sessionState.value = AuthSessionState.AuthenticatedOnboardingComplete(
                        user = state.user,
                        profile = profile,
                        sessionGeneration = gen
                    )
                    attachAccountScopedListeners(state.user, gen)
                    checkLegacyLocalDataOnce(gen)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _authError.value = FirebaseProvider.toUserSafeErrorMessage(
                    e,
                    "Failed to save onboarding profile to Firestore. Check connectivity and try again."
                )
            } finally {
                _isSavingOnboarding.value = false
            }
        }
    }

    // ---- Profile & Avatar Management ----

    fun updateProfileDetails(
        firstName: String,
        lastName: String,
        age: Int,
        country: String,
        stateOrRegion: String,
        cityOrTown: String,
        profession: String,
        discoverySource: String,
        preferredLanguage: AppLanguage
    ) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        if (age !in AuthValidators.MIN_ADULT_AGE_YEARS..AuthValidators.MAX_ADULT_AGE_YEARS) {
            _profileSaveNotice.value = "Age must be between 18 and 120 years."
            return
        }
        viewModelScope.launch {
            _profileSaveNotice.value = null
            val existing = _cloudProfile.value ?: return@launch
            val updated = existing.copy(
                firstName = firstName.trim(),
                lastName = lastName.trim(),
                age = age,
                ageEligible = age >= AuthValidators.MIN_ADULT_AGE_YEARS,
                country = country.trim().ifBlank { "India" },
                stateOrRegion = stateOrRegion.trim(),
                cityOrTown = cityOrTown.trim().takeIf { it.isNotBlank() },
                profession = profession.trim(),
                discoverySource = discoverySource.trim().takeIf { it.isNotBlank() },
                preferredLanguage = preferredLanguage.code
            )
            cloudRepo.saveUserProfile(uid, updated)
                .onSuccess {
                    if (!isSameSession(uid, gen)) return@onSuccess
                    _cloudProfile.value = updated
                    setLanguage(preferredLanguage)
                    _profileSaveNotice.value = "Profile saved to cloud."
                }
                .onFailure { err ->
                    if (!isSameSession(uid, gen)) return@onFailure
                    _profileSaveNotice.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to update profile.")
                }
        }
    }

    fun removeProfileAvatar() {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            photoManager.clearInMemoryCache()
            val updated = _cloudProfile.value?.copy(photoStoragePath = null, photoDownloadUrl = null)
            if (updated != null && isSameSession(uid, gen)) {
                cloudRepo.saveUserProfile(uid, updated)
                _cloudProfile.value = updated
            }
            _profileSaveNotice.value = "Using initials avatar."
        }
    }

    fun clearProfileSaveNotice() {
        _profileSaveNotice.value = null
    }

    // ---- Legacy Local Room Migration ----

    fun migrateLegacyDataWithConsent() {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            val result = legacyMigrationManager.migrateWithConsent(uid)
            if (!isSameSession(uid, gen)) return@launch
            _legacyMigrationResult.value = result
            if (result is LegacyMigrationExecutionResult.NothingToMigrate ||
                result is LegacyMigrationExecutionResult.DeletedWithoutUpload
            ) {
                _legacySummary.value = null
            }
        }
    }

    fun deleteLegacyDataWithoutUpload() {
        val uid = activeUid
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            val result = legacyMigrationManager.deleteLegacyWithoutUpload()
            if (uid != null && !isSameSession(uid, gen)) return@launch
            _legacyMigrationResult.value = result
            _legacySummary.value = null
        }
    }

    fun dismissLegacyDialog() {
        _legacySummary.value = null
    }

    fun dismissLegacyMigrationNotice() {
        _legacyMigrationResult.value = null
    }

    // ---- Logout & Complete Account Deletion ----

    fun signOut() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                teardownAccountScope()
                FirebaseProvider.terminateAndClearFirestoreCache(appContext)
                authRepository.signOutCompletely()
                _sessionState.value = AuthSessionState.Unauthenticated("Signed out securely. Local caches cleared.")
            }
        }
    }

    fun resetAccountDeletionStatus() {
        _accountDeletionStatus.value = AccountDeletionStatus.Idle
    }

    fun executeCompleteAccountDeletion() {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            _accountDeletionStatus.value = AccountDeletionStatus.Running("1/4 Verifying recent authentication...")
            _sessionState.value = AuthSessionState.AccountDeletionInProgress("Verifying recent sign-in before deletion...")

            // LR-SEC-002: Enforce recent authentication BEFORE marking DELETING or erasing Firestore records.
            val recentCheck = authRepository.hasRecentAuthentication(maxAgeSeconds = 300L)
            if (recentCheck.getOrNull() != true) {
                _accountDeletionStatus.value = AccountDeletionStatus.RequiresReauthentication
                restoreAuthenticatedSessionAfterCancelledDelete()
                return@launch
            }

            if (!isSameSession(uid, gen)) return@launch

            // Spark free-tier verified recursive client cleanup (Cloud Functions & Cloud Storage deferred/unused)
            _accountDeletionStatus.value = AccountDeletionStatus.Running("2/4 Removing cloud records...")
            _sessionState.value = AuthSessionState.AccountDeletionInProgress("Deleting cloud records...")

            val firestoreRes = cloudRepo.deleteAllUserFirestoreData(uid)
            if (firestoreRes.isFailure) {
                val reason = FirebaseProvider.toUserSafeErrorMessage(
                    firestoreRes.exceptionOrNull() ?: Exception("Firestore wipe failed."),
                    "Could not remove all cloud records. Check internet connectivity and retry."
                )
                _accountDeletionStatus.value = AccountDeletionStatus.Failed(reason = reason)
                restoreAuthenticatedSessionAfterCancelledDelete()
                return@launch
            }

            _accountDeletionStatus.value = AccountDeletionStatus.Running("3/4 Deleting authentication account...")
            val authRes = authRepository.deleteCurrentAuthUser()
            if (authRes.isFailure) {
                val err = authRes.exceptionOrNull()
                if (err is FirebaseAuthRecentLoginRequiredException ||
                    (err?.message?.contains("REQUIRES_RECENT_LOGIN", ignoreCase = true) == true)
                ) {
                    _accountDeletionStatus.value = AccountDeletionStatus.RequiresReauthentication
                } else {
                    _accountDeletionStatus.value = AccountDeletionStatus.Failed(
                        reason = FirebaseProvider.toUserSafeErrorMessage(
                            err ?: Exception("Auth deletion failed."),
                            "Cloud records deleted, but authentication removal failed. Please reauthenticate and retry."
                        )
                    )
                }
                restoreAuthenticatedSessionAfterCancelledDelete()
                return@launch
            }

            _accountDeletionStatus.value = AccountDeletionStatus.Running("4/4 Clearing memory caches & signing out...")
            withContext(NonCancellable) {
                runCatching { legacyMigrationManager.deleteLegacyWithoutUpload() }
                teardownAccountScope()
                FirebaseProvider.terminateAndClearFirestoreCache(appContext)
                authRepository.signOutCompletely()
                _accountDeletionStatus.value = AccountDeletionStatus.Completed
                _sessionState.value = AuthSessionState.Unauthenticated("Your account and all cloud records were permanently deleted.")
            }
        }
    }

    private suspend fun restoreAuthenticatedSessionAfterCancelledDelete() {
        val current = authRepository.currentUserSummary()
        if (current != null) {
            val gen = sessionGeneration.get()
            val prof = _cloudProfile.value
            _sessionState.value = if (prof != null && prof.onboardingCompleted) {
                AuthSessionState.AuthenticatedOnboardingComplete(current, prof, gen)
            } else {
                AuthSessionState.AuthenticatedOnboardingIncomplete(current, gen)
            }
        } else {
            _sessionState.value = AuthSessionState.Unauthenticated()
        }
    }

    // ---- Analysis, Activity, Contacts, Checklists & Preferences (Cloud-First) ----

    fun runAnalysis(
        contentType: AnalysisType?,
        primaryInput: String,
        secondaryInput: String = "",
        headersInput: String = "",
        extractedOcrText: String = "",
        apkMetadata: ApkInspectionMetadata? = null,
        forceLocalOnly: Boolean = false,
        onComplete: (AnalysisResult) -> Unit
    ) {
        val originUid = activeUid
        val originGen = sessionGeneration.get()
        activeAnalysisJob?.cancel()
        activeAnalysisJob = viewModelScope.launch {
            _analysisState.value = AnalysisUiState.Loading
            try {
                val currentPrefs = _preferences.value
                val request = AnalysisInputRequest(
                    contentType = contentType,
                    primaryInput = primaryInput,
                    secondaryInput = secondaryInput,
                    headersInput = headersInput,
                    extractedOcrText = extractedOcrText,
                    packageNameOrApkInfo = apkMetadata,
                    aiConsentGranted = currentPrefs.externalAiConsentGranted && _cloudPreferencesLoaded.value,
                    localOnlyMode = currentPrefs.localOnlyProcessing || !_cloudPreferencesLoaded.value,
                    forceLocalOnly = forceLocalOnly,
                    redactSensitiveData = currentPrefs.redactSensitiveInfo,
                    languageCode = currentPrefs.language.code
                )
                val outcome = coordinator.runAnalysis(request, currentPrefs)
                if (!isSameSession(originUid, originGen)) return@launch
                _selectedResult.value = outcome.result
                _analysisState.value = AnalysisUiState.Success(
                    result = outcome.result,
                    aiErrorBanner = outcome.aiErrorBanner,
                    redactedTypes = outcome.redactedFieldsNotice
                )
                if (currentPrefs.notificationsEnabled && currentPrefs.analysisNotificationsEnabled) {
                    LrNotificationHelper.postNotification(
                        context = appContext,
                        channelId = LrNotificationHelper.CHANNEL_ANALYSIS,
                        notificationId = 2001,
                        title = "LR Analysis Complete",
                        body = "${outcome.result.sanitizedTitle}: ${outcome.result.assessment.name.replace('_', ' ')}"
                    )
                }
                onComplete(outcome.result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isSameSession(originUid, originGen)) return@launch
                _analysisState.value = AnalysisUiState.Error(
                    e.localizedMessage ?: "Analysis could not be completed."
                )
            }
        }
    }

    fun cancelAnalysis() {
        activeAnalysisJob?.cancel()
        _analysisState.value = AnalysisUiState.Idle
    }

    fun resetAnalysisState() {
        _analysisState.value = AnalysisUiState.Idle
    }

    fun loadResultById(analysisId: String) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        val cached = _allActivity.value.firstOrNull { it.analysisId == analysisId }
        if (cached != null) {
            _selectedResult.value = cached
            return
        }
        viewModelScope.launch {
            cloudRepo.getAnalysisById(uid, analysisId).onSuccess { found ->
                if (found != null && isSameSession(uid, gen)) _selectedResult.value = found
            }
        }
    }

    fun setResultForView(result: AnalysisResult) {
        _selectedResult.value = result
    }

    fun toggleSaveResult(result: AnalysisResult) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            val newSaved = !result.isSaved
            val updated = result.copy(isSaved = newSaved, updatedAt = System.currentTimeMillis())
            if (isSameSession(uid, gen)) {
                _selectedResult.value = updated
            }
            cloudRepo.saveAnalysis(uid, updated)
            cloudRepo.toggleAnalysisSaved(uid, result.analysisId, newSaved)
        }
    }

    fun extractImageOcrAndQr(uri: Uri) {
        val uid = activeUid
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            _isOcrLoading.value = true
            _ocrState.value?.previewBitmap?.recycle()
            val extracted = OcrAndImageHelper.extractFromImageUri(appContext, uri)
            if (sessionGeneration.get() == gen && activeUid == uid) {
                _ocrState.value = extracted
                _isOcrLoading.value = false
            } else {
                extracted.previewBitmap?.recycle()
            }
        }
    }

    fun extractQrFromImageUri(uri: Uri) {
        val uid = activeUid
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            _qrOcrState.value?.previewBitmap?.recycle()
            val extracted = OcrAndImageHelper.extractFromImageUri(appContext, uri)
            if (sessionGeneration.get() == gen && activeUid == uid) {
                _qrOcrState.value = extracted
            } else {
                extracted.previewBitmap?.recycle()
            }
        }
    }

    fun clearOcrState() {
        _ocrState.value?.previewBitmap?.recycle()
        _ocrState.value = null
    }

    fun clearQrOcrState() {
        _qrOcrState.value?.previewBitmap?.recycle()
        _qrOcrState.value = null
    }

    fun loadVisibleInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = ApkAnalyzer.listVisibleLauncherApps(appContext)
        }
    }

    fun inspectApkFileUri(uri: Uri, onInspected: (AnalysisResult) -> Unit) {
        val originUid = activeUid
        val originGen = sessionGeneration.get()
        viewModelScope.launch {
            _apkError.value = null
            _analysisState.value = AnalysisUiState.Loading
            val result = ApkAnalyzer.inspectApkUri(appContext, uri)
            if (!isSameSession(originUid, originGen)) return@launch
            result.onSuccess { meta ->
                runAnalysis(
                    contentType = AnalysisType.APPLICATION_APK,
                    primaryInput = meta.packageName,
                    apkMetadata = meta,
                    forceLocalOnly = true,
                    onComplete = onInspected
                )
            }.onFailure { err ->
                _analysisState.value = AnalysisUiState.Idle
                _apkError.value = err.localizedMessage ?: "Unsupported or unreadable APK file."
            }
        }
    }

    fun clearApkError() {
        _apkError.value = null
    }

    fun deleteActivity(id: String) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) cloudRepo.deleteAnalysis(uid, id)
        }
    }

    fun deleteActivities(ids: List<String>) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) cloudRepo.deleteAnalyses(uid, ids)
        }
    }

    fun clearHistory() {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) cloudRepo.clearAllAnalyses(uid)
        }
    }

    fun saveTrustedContact(contact: TrustedContact) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            cloudRepo.upsertTrustedContact(uid, contact)
                .onSuccess { if (isSameSession(uid, gen)) _contactSaveError.value = null }
                .onFailure { err ->
                    if (isSameSession(uid, gen)) {
                        _contactSaveError.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to save contact.")
                    }
                }
        }
    }

    fun clearContactSaveError() {
        _contactSaveError.value = null
    }

    fun deleteTrustedContact(contact: TrustedContact) {
        val uid = activeUid ?: return
        val docId = contact.cloudDocId ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) cloudRepo.deleteTrustedContact(uid, docId)
        }
    }

    fun toggleChecklistItem(checklistId: String, itemId: String, checked: Boolean) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) cloudRepo.setChecklistItem(uid, checklistId, itemId, checked)
        }
    }

    fun saveIncidentReportDraft(title: String, category: String, notes: String, onDone: (Boolean) -> Unit = {}) {
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            val res = cloudRepo.saveReportDraft(uid, title, category, notes)
            if (isSameSession(uid, gen)) onDone(res.isSuccess)
        }
    }

    // ---- Preferences Sync ----

    private fun updateCloudPreferences(transform: (UserPreferences) -> UserPreferences) {
        val next = transform(_preferences.value)
        _preferences.value = next
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) {
                cloudRepo.savePreferences(uid, CloudUserPreferences.fromUserPreferences(next))
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { devicePrefsRepo.setThemeMode(mode) }
        updateCloudPreferences { it.copy(themeMode = mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { devicePrefsRepo.setLanguage(language) }
        updateCloudPreferences { it.copy(language = language) }
    }

    fun setLocalOnlyProcessing(enabled: Boolean) {
        updateCloudPreferences {
            it.copy(
                localOnlyProcessing = enabled,
                aiAssistedAnalysis = if (enabled) false else it.aiAssistedAnalysis
            )
        }
    }

    fun grantAiConsentAndEnable(enabled: Boolean) {
        val uid = activeUid
        val gen = sessionGeneration.get()
        updateCloudPreferences {
            it.copy(
                aiAssistedAnalysis = enabled,
                externalAiConsentGranted = enabled,
                localOnlyProcessing = if (enabled) false else it.localOnlyProcessing
            )
        }
        if (uid != null) {
            viewModelScope.launch {
                if (isSameSession(uid, gen)) {
                    cloudRepo.recordConsent(uid, "EXTERNAL_GEMINI_AI", enabled, "2.0")
                }
            }
        }
    }

    fun setSaveAnalysisHistory(enabled: Boolean) {
        updateCloudPreferences { it.copy(saveAnalysisHistory = enabled) }
    }

    fun setRedactSensitiveInfo(enabled: Boolean) {
        updateCloudPreferences { it.copy(redactSensitiveInfo = enabled) }
    }

    fun setDataRetentionDays(days: Int) {
        val bounded = if (days <= 0) 365 else days.coerceIn(1, 365)
        updateCloudPreferences { it.copy(dataRetentionDays = bounded) }
        val uid = activeUid ?: return
        val gen = sessionGeneration.get()
        viewModelScope.launch {
            if (isSameSession(uid, gen)) cloudRepo.pruneExpiredAnalyses(uid, bounded)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        updateCloudPreferences {
            it.copy(
                notificationsEnabled = enabled,
                safetyRemindersEnabled = if (!enabled) false else it.safetyRemindersEnabled,
                analysisNotificationsEnabled = if (!enabled) false else it.analysisNotificationsEnabled
            )
        }
        if (!enabled) LrNotificationHelper.scheduleSafetyReminder(appContext, false)
    }

    fun setSafetyRemindersEnabled(enabled: Boolean) {
        updateCloudPreferences { it.copy(safetyRemindersEnabled = enabled) }
        LrNotificationHelper.scheduleSafetyReminder(appContext, enabled)
    }

    fun setAnalysisNotificationsEnabled(enabled: Boolean) {
        updateCloudPreferences { it.copy(analysisNotificationsEnabled = enabled) }
    }
}
