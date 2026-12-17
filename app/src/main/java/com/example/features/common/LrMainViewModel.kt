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
import com.example.core.firebase.awaitResult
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
import com.google.firebase.functions.FirebaseFunctionsException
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
    val ageEligible: Boolean = false,
    val country: String = "India",
    val stateOrRegion: String = "",
    val cityOrTown: String = "",
    val preferredLanguage: AppLanguage = AppLanguage.ENGLISH,
    val profession: String = "",
    val discoverySource: String = "",
    val privacyAcknowledged: Boolean = false,
    val aiConsentGranted: Boolean = false,
    val pendingPhotoBytes: ByteArray? = null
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
            if (!uid.isNullOrBlank() && sessionGeneration.get() == gen) {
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

    private val _preferences = MutableStateFlow(UserPreferences(onboardingCompleted = true))
    val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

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

    private suspend fun handleAuthUserChanged(user: AuthUserSummary?) {
        val currentState = _sessionState.value
        if (user == null) {
            if (currentState is AuthSessionState.AccountDeletionInProgress) return
            teardownAccountScope()
            if (currentState !is AuthSessionState.AwaitingPhoneVerification &&
                currentState !is AuthSessionState.SessionExpiredOrRevoked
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
                currentState is AuthSessionState.AuthenticatedOnboardingIncomplete)
        ) {
            // Update user summary providers if linked/unlinked
            when (currentState) {
                is AuthSessionState.AuthenticatedOnboardingComplete -> {
                    _sessionState.value = currentState.copy(user = user)
                }
                is AuthSessionState.AuthenticatedOnboardingIncomplete -> {
                    _sessionState.value = currentState.copy(user = user)
                }
                else -> {}
            }
            return
        }

        // Clean account switch / fresh login isolation
        teardownAccountScope()
        val gen = sessionGeneration.incrementAndGet()
        activeUid = user.uid

        val fetchedProfile = cloudRepo.fetchUserProfile(user.uid).getOrNull()
        if (sessionGeneration.get() != gen || activeUid != user.uid) return

        if (fetchedProfile != null && fetchedProfile.onboardingCompleted) {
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

    private fun attachAccountScopedListeners(user: AuthUserSummary, gen: Long) {
        val uid = user.uid
        fun isSameSession(): Boolean = sessionGeneration.get() == gen && activeUid == uid

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeUserProfile(uid).collect { state ->
                if (!isSameSession()) return@collect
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
                if (!isSameSession()) return@collect
                if (state is CloudStreamState.Ready) {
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
                if (!isSameSession()) return@collect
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
                if (!isSameSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _trustedContacts.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeChecklistStates(uid).collect { state ->
                if (!isSameSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _checklistStates.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeConsents(uid).collect { state ->
                if (!isSameSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _consentRecords.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeReports(uid).collect { state ->
                if (!isSameSession()) return@collect
                if (state is CloudStreamState.Ready) {
                    _cloudReports.value = state.data
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeNotifications(uid).collect { state ->
                if (!isSameSession()) return@collect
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

    fun completePersonalizedOnboarding(
        draft: PersonalizedOnboardingDraft,
        onStorageWarning: (String) -> Unit = {}
    ) {
        val state = _sessionState.value as? AuthSessionState.AuthenticatedOnboardingIncomplete ?: return
        val uid = state.user.uid
        val gen = state.sessionGeneration
        viewModelScope.launch {
            _isSavingOnboarding.value = true
            _authError.value = null
            try {
                var photoPath: String? = null
                var photoUrl: String? = null
                if (draft.pendingPhotoBytes != null) {
                    if (RemoteConfigHelper.snapshot.value.profilePhotoUploadEnabled) {
                        val upload = photoManager.uploadAvatarBytes(uid, draft.pendingPhotoBytes)
                        upload.onSuccess { (path, url) ->
                            photoPath = path
                            photoUrl = url
                        }.onFailure { err ->
                            onStorageWarning(err.localizedMessage ?: "Profile photo upload skipped.")
                        }
                    } else {
                        onStorageWarning("Profile photo cloud upload is deferred on the Spark free-tier plan; using initials avatar.")
                    }
                }

                val profile = CloudUserProfile(
                    uid = uid,
                    firstName = draft.firstName.trim(),
                    lastName = draft.lastName.trim(),
                    ageEligible = draft.ageEligible,
                    country = draft.country.trim().ifBlank { "India" },
                    stateOrRegion = draft.stateOrRegion.trim(),
                    cityOrTown = draft.cityOrTown.trim().takeIf { it.isNotBlank() },
                    preferredLanguage = draft.preferredLanguage.code,
                    profession = draft.profession.trim(),
                    discoverySource = draft.discoverySource.trim().takeIf { it.isNotBlank() },
                    photoStoragePath = photoPath,
                    photoDownloadUrl = photoUrl,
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

                cloudRepo.saveUserProfile(uid, profile).getOrThrow()
                cloudRepo.savePreferences(uid, cloudPrefs).getOrThrow()
                cloudRepo.recordConsent(uid, "PRIVACY_DISCLOSURE", draft.privacyAcknowledged, "2.0")
                cloudRepo.recordConsent(uid, "EXTERNAL_GEMINI_AI", draft.aiConsentGranted, "2.0")
                cloudRepo.addSecurityNotification(
                    uid,
                    "LR Account Configured",
                    "Cloud profile and UID-isolated security sync are active.",
                    "ACCOUNT"
                )
                devicePrefsRepo.setLanguage(draft.preferredLanguage)

                if (sessionGeneration.get() == gen && activeUid == uid) {
                    _cloudProfile.value = profile
                    _preferences.value = cloudPrefs.toUserPreferences(onboardingCompleted = true)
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
        country: String,
        stateOrRegion: String,
        cityOrTown: String,
        profession: String,
        discoverySource: String,
        preferredLanguage: AppLanguage
    ) {
        val uid = activeUid ?: return
        viewModelScope.launch {
            _profileSaveNotice.value = null
            val existing = _cloudProfile.value ?: return@launch
            val updated = existing.copy(
                firstName = firstName.trim(),
                lastName = lastName.trim(),
                country = country.trim().ifBlank { "India" },
                stateOrRegion = stateOrRegion.trim(),
                cityOrTown = cityOrTown.trim().takeIf { it.isNotBlank() },
                profession = profession.trim(),
                discoverySource = discoverySource.trim().takeIf { it.isNotBlank() },
                preferredLanguage = preferredLanguage.code
            )
            cloudRepo.saveUserProfile(uid, updated)
                .onSuccess {
                    _cloudProfile.value = updated
                    setLanguage(preferredLanguage)
                    _profileSaveNotice.value = "Profile saved to cloud."
                }
                .onFailure { err ->
                    _profileSaveNotice.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to update profile.")
                }
        }
    }

    fun uploadNewProfileAvatar(jpegBytes: ByteArray) {
        val uid = activeUid ?: return
        if (!RemoteConfigHelper.snapshot.value.profilePhotoUploadEnabled) {
            _profileSaveNotice.value = "Profile photo cloud upload is deferred on the Spark free-tier plan; using initials avatar."
            return
        }
        viewModelScope.launch {
            val res = photoManager.uploadAvatarBytes(uid, jpegBytes)
            res.onSuccess { (path, url) ->
                val updated = _cloudProfile.value?.copy(photoStoragePath = path, photoDownloadUrl = url)
                if (updated != null) {
                    cloudRepo.saveUserProfile(uid, updated)
                    _cloudProfile.value = updated
                }
                _profileSaveNotice.value = "Profile photo updated."
            }.onFailure { err ->
                _profileSaveNotice.value = err.localizedMessage ?: "Profile photo upload failed."
            }
        }
    }

    fun removeProfileAvatar() {
        val uid = activeUid ?: return
        viewModelScope.launch {
            val path = _cloudProfile.value?.photoStoragePath
            if (path.isNullOrBlank() || !RemoteConfigHelper.snapshot.value.profilePhotoUploadEnabled) {
                photoManager.clearInMemoryCache()
                val updated = _cloudProfile.value?.copy(photoStoragePath = null, photoDownloadUrl = null)
                if (updated != null) {
                    cloudRepo.saveUserProfile(uid, updated)
                    _cloudProfile.value = updated
                }
                _profileSaveNotice.value = "Using initials avatar."
                return@launch
            }
            photoManager.deleteAvatar(uid, path)
                .onSuccess {
                    val updated = _cloudProfile.value?.copy(photoStoragePath = null, photoDownloadUrl = null)
                    if (updated != null) {
                        cloudRepo.saveUserProfile(uid, updated)
                        _cloudProfile.value = updated
                    }
                    _profileSaveNotice.value = "Profile photo removed."
                }
                .onFailure { err ->
                    _profileSaveNotice.value = err.localizedMessage ?: "Could not remove photo."
                }
        }
    }

    fun clearProfileSaveNotice() {
        _profileSaveNotice.value = null
    }

    // ---- Legacy Local Room Migration ----

    fun migrateLegacyDataWithConsent() {
        val uid = activeUid ?: return
        viewModelScope.launch {
            val result = legacyMigrationManager.migrateWithConsent(uid)
            _legacyMigrationResult.value = result
            if (result is LegacyMigrationExecutionResult.MigratedAndWiped ||
                result is LegacyMigrationExecutionResult.NothingToMigrate
            ) {
                _legacySummary.value = null
            }
        }
    }

    fun deleteLegacyDataWithoutUpload() {
        viewModelScope.launch {
            val result = legacyMigrationManager.deleteLegacyWithoutUpload()
            _legacyMigrationResult.value = result
            _legacySummary.value = null
        }
    }

    fun dismissLegacyMigrationNotice() {
        _legacyMigrationResult.value = null
    }

    // ---- Logout & Complete Account Deletion ----

    fun signOut() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                teardownAccountScope()
                FirebaseProvider.clearFirestoreMemoryCache(appContext)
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
        val profileSnapshot = _cloudProfile.value
        viewModelScope.launch {
            _accountDeletionStatus.value = AccountDeletionStatus.Running("1/4 Requesting secure server account wipe...")
            _sessionState.value = AuthSessionState.AccountDeletionInProgress("Deleting account data...")

            // Attempt privileged Cloud Function ONLY if explicitly enabled via Remote Config (Blaze deferred)
            val useCloudFunction = RemoteConfigHelper.snapshot.value.cloudFunctionsDeletionEnabled
            val callableSucceeded = if (useCloudFunction) {
                try {
                    FirebaseProvider.functions(appContext)
                        .getHttpsCallable("deleteUserAccountData")
                        .call()
                        .awaitResult()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val fnEx = generateSequence(e as Throwable) { it.cause }
                        .filterIsInstance<FirebaseFunctionsException>()
                        .firstOrNull()
                    if (fnEx?.code == FirebaseFunctionsException.Code.FAILED_PRECONDITION) {
                        _accountDeletionStatus.value = AccountDeletionStatus.RequiresReauthentication
                        restoreAuthenticatedSessionAfterCancelledDelete()
                        return@launch
                    }
                    false
                }
            } else {
                false
            }

            if (!callableSucceeded) {
                // Verified client-side recursive cleanup (Spark free-tier path)
                _accountDeletionStatus.value = AccountDeletionStatus.Running("2/4 Removing cloud records...")
                val storagePath = profileSnapshot?.photoStoragePath
                val storageRes = if (!storagePath.isNullOrBlank() && RemoteConfigHelper.snapshot.value.profilePhotoUploadEnabled) {
                    photoManager.deleteAvatar(uid, storagePath)
                } else {
                    Result.success(Unit)
                }
                val firestoreRes = cloudRepo.deleteAllUserFirestoreData(uid)
                if (firestoreRes.isFailure) {
                    val reason = FirebaseProvider.toUserSafeErrorMessage(
                        firestoreRes.exceptionOrNull() ?: Exception("Firestore wipe failed."),
                        "Could not remove all cloud records. Check internet connectivity and retry."
                    )
                    _accountDeletionStatus.value = AccountDeletionStatus.Failed(
                        reason = reason,
                        partialDetails = if (storageRes.isFailure) "Cloud Storage avatar also failed to delete." else null
                    )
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
            }

            _accountDeletionStatus.value = AccountDeletionStatus.Running("4/4 Clearing memory caches & signing out...")
            withContext(NonCancellable) {
                runCatching { legacyMigrationManager.deleteLegacyWithoutUpload() }
                teardownAccountScope()
                FirebaseProvider.clearFirestoreMemoryCache(appContext)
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
                    aiConsentGranted = currentPrefs.externalAiConsentGranted,
                    localOnlyMode = currentPrefs.localOnlyProcessing,
                    forceLocalOnly = forceLocalOnly,
                    redactSensitiveData = currentPrefs.redactSensitiveInfo,
                    languageCode = currentPrefs.language.code
                )
                val outcome = coordinator.runAnalysis(request, currentPrefs)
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
        val cached = _allActivity.value.firstOrNull { it.analysisId == analysisId }
        if (cached != null) {
            _selectedResult.value = cached
            return
        }
        viewModelScope.launch {
            cloudRepo.getAnalysisById(uid, analysisId).onSuccess { found ->
                if (found != null) _selectedResult.value = found
            }
        }
    }

    fun setResultForView(result: AnalysisResult) {
        _selectedResult.value = result
    }

    fun toggleSaveResult(result: AnalysisResult) {
        val uid = activeUid ?: return
        viewModelScope.launch {
            val newSaved = !result.isSaved
            val updated = result.copy(isSaved = newSaved, updatedAt = System.currentTimeMillis())
            _selectedResult.value = updated
            cloudRepo.saveAnalysis(uid, updated)
            cloudRepo.toggleAnalysisSaved(uid, result.analysisId, newSaved)
        }
    }

    fun extractImageOcrAndQr(uri: Uri) {
        viewModelScope.launch {
            _isOcrLoading.value = true
            _ocrState.value?.previewBitmap?.recycle()
            _ocrState.value = OcrAndImageHelper.extractFromImageUri(appContext, uri)
            _isOcrLoading.value = false
        }
    }

    fun extractQrFromImageUri(uri: Uri) {
        viewModelScope.launch {
            _qrOcrState.value?.previewBitmap?.recycle()
            _qrOcrState.value = OcrAndImageHelper.extractFromImageUri(appContext, uri)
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
        viewModelScope.launch {
            _apkError.value = null
            _analysisState.value = AnalysisUiState.Loading
            val result = ApkAnalyzer.inspectApkUri(appContext, uri)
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
        viewModelScope.launch { cloudRepo.deleteAnalysis(uid, id) }
    }

    fun deleteActivities(ids: List<String>) {
        val uid = activeUid ?: return
        viewModelScope.launch { cloudRepo.deleteAnalyses(uid, ids) }
    }

    fun clearHistory() {
        val uid = activeUid ?: return
        viewModelScope.launch { cloudRepo.clearAllAnalyses(uid) }
    }

    fun saveTrustedContact(contact: TrustedContact) {
        val uid = activeUid ?: return
        viewModelScope.launch {
            cloudRepo.upsertTrustedContact(uid, contact)
                .onSuccess { _contactSaveError.value = null }
                .onFailure { err ->
                    _contactSaveError.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to save contact.")
                }
        }
    }

    fun clearContactSaveError() {
        _contactSaveError.value = null
    }

    fun deleteTrustedContact(contact: TrustedContact) {
        val uid = activeUid ?: return
        val docId = contact.cloudDocId ?: return
        viewModelScope.launch { cloudRepo.deleteTrustedContact(uid, docId) }
    }

    fun toggleChecklistItem(checklistId: String, itemId: String, checked: Boolean) {
        val uid = activeUid ?: return
        viewModelScope.launch { cloudRepo.setChecklistItem(uid, checklistId, itemId, checked) }
    }

    fun saveIncidentReportDraft(title: String, category: String, notes: String, onDone: (Boolean) -> Unit = {}) {
        val uid = activeUid ?: return
        viewModelScope.launch {
            val res = cloudRepo.saveReportDraft(uid, title, category, notes)
            onDone(res.isSuccess)
        }
    }

    // ---- Preferences Sync ----

    private fun updateCloudPreferences(transform: (UserPreferences) -> UserPreferences) {
        val next = transform(_preferences.value)
        _preferences.value = next
        val uid = activeUid ?: return
        viewModelScope.launch {
            cloudRepo.savePreferences(uid, CloudUserPreferences.fromUserPreferences(next))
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
        updateCloudPreferences {
            it.copy(
                aiAssistedAnalysis = enabled,
                externalAiConsentGranted = enabled,
                localOnlyProcessing = if (enabled) false else it.localOnlyProcessing
            )
        }
        if (uid != null) {
            viewModelScope.launch { cloudRepo.recordConsent(uid, "EXTERNAL_GEMINI_AI", enabled, "2.0") }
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
        viewModelScope.launch { cloudRepo.pruneExpiredAnalyses(uid, bounded) }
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
