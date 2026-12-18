package com.example.features.common

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.authentication.AuthDeletionOutcome
import com.example.core.authentication.AuthOperationOutcome
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthSessionState
import com.example.core.authentication.AuthUserSummary
import com.example.core.authentication.AuthValidators
import com.example.core.authentication.AuthVerificationPolicy
import com.example.core.authentication.PhoneCodeStartResult
import com.example.core.common.ConnectivityHelper
import com.example.core.common.LrNotificationHelper
import com.example.core.drafts.AnalysisDraft
import com.example.core.drafts.AnalysisDraftStore
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.RemoteConfigHelper
import com.example.core.firebase.RemoteConfigSnapshot
import com.example.core.localization.AppLanguage
import com.example.data.local.DeviceOnlySettings
import com.example.data.local.DevicePreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.model.CloudIncidentReport
import com.example.data.model.CloudNotificationRecord
import com.example.data.model.CloudOperationState
import com.example.data.model.CloudSyncMetadataResolver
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
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.ConsentRecord
import com.example.domain.model.SyncStatus
import com.example.domain.model.TrustedContact
import com.example.ui.theme.ThemeMode
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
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
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class AccountSessionContext(
    val uid: String,
    val sessionGeneration: Long,
    val operationId: String = UUID.randomUUID().toString()
)

sealed interface SelectedAnalysisUiState {
    data object Idle : SelectedAnalysisUiState
    data class Loading(val analysisId: String) : SelectedAnalysisUiState
    data class Loaded(val result: AnalysisResult) : SelectedAnalysisUiState
    data class NotFound(val analysisId: String) : SelectedAnalysisUiState
    data class Deleted(val analysisId: String) : SelectedAnalysisUiState
    data class AccessDenied(val analysisId: String, val message: String) : SelectedAnalysisUiState
    data class OfflineUnavailable(val analysisId: String, val message: String) : SelectedAnalysisUiState
    data class Error(val analysisId: String, val message: String) : SelectedAnalysisUiState
}

sealed interface AnalysisUiState {
    data object Idle : AnalysisUiState
    data object Loading : AnalysisUiState
    data class Success(
        val result: AnalysisResult,
        val aiErrorBanner: String? = null,
        val redactedTypes: List<String> = emptyList(),
        val cloudSaveError: String? = null,
        val cloudSavedConfirmed: Boolean = false,
        val isAiEnhancementInProgress: Boolean = false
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
    val aiConsentGranted: Boolean = false,
    val saveAnalysisHistory: Boolean = false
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
    private var draftStore = AnalysisDraftStore(application.applicationContext)

    @VisibleForTesting
    internal fun setDraftStoreForTest(store: AnalysisDraftStore) {
        draftStore = store
    }

    @Volatile
    private var lastAnalysisSaveError: String? = null
    @Volatile
    private var lastAnalysisSaveConfirmed: Boolean = false

    private val pendingCloudRetryMap = ConcurrentHashMap<String, AnalysisResult>()
    private val transientRawRequestByAnalysisId = ConcurrentHashMap<String, AnalysisInputRequest>()

    private val canDispatchExternalAiCheck: () -> Boolean = {
        !isAccountDeletingOrTombstoned() &&
            _cloudPreferencesLoaded.value &&
            !_preferences.value.localOnlyProcessing &&
            _preferences.value.aiAssistedAnalysis &&
            _preferences.value.externalAiConsentGranted
    }

    private val geminiEngine = GeminiSafetyEngine(
        canDispatchExternalAi = canDispatchExternalAiCheck
    )

    private val coordinator = UniversalAnalysisCoordinator(
        context = application.applicationContext,
        repository = null,
        geminiEngine = geminiEngine,
        canDispatchExternalAi = canDispatchExternalAiCheck,
        onSaveResult = { sanitizedResult ->
            persistAnalysisFromCoordinator(sanitizedResult)
        }
    )

    private val sessionGeneration = AtomicLong(0L)
    @Volatile
    private var activeUid: String? = null
    private var sessionJobs = mutableListOf<Job>()
    private var analysesListenerJob: Job? = null
    private var loadMoreJob: Job? = null
    private var loadResultJob: Job? = null
    private val streamBanners = ConcurrentHashMap<String, CloudSyncStatusBanner>()
    @Volatile
    private var hasRunSessionRetentionPrune: Boolean = false
    @Volatile
    private var isRetentionPruneInFlight: Boolean = false
    @Volatile
    private var lastAnalysesCursor: DocumentSnapshot? = null
    private var paginatedOlderAnalyses: List<AnalysisResult> = emptyList()
    private var latestHeadAnalyses: List<AnalysisResult> = emptyList()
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

    private val _selectedResultState = MutableStateFlow<SelectedAnalysisUiState>(SelectedAnalysisUiState.Idle)
    val selectedResultState: StateFlow<SelectedAnalysisUiState> = _selectedResultState.asStateFlow()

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

    private val _cloudOperationState = MutableStateFlow<CloudOperationState>(CloudOperationState.Idle)
    val cloudOperationState: StateFlow<CloudOperationState> = _cloudOperationState.asStateFlow()

    private val _hasMoreAnalyses = MutableStateFlow(false)
    val hasMoreAnalyses: StateFlow<Boolean> = _hasMoreAnalyses.asStateFlow()

    private val _isLoadingMoreAnalyses = MutableStateFlow(false)
    val isLoadingMoreAnalyses: StateFlow<Boolean> = _isLoadingMoreAnalyses.asStateFlow()

    private val _analysesLoadError = MutableStateFlow<String?>(null)
    val analysesLoadError: StateFlow<String?> = _analysesLoadError.asStateFlow()

    private val _savedOnlyFilter = MutableStateFlow(false)
    val savedOnlyFilter: StateFlow<Boolean> = _savedOnlyFilter.asStateFlow()

    private val _draftsByType = MutableStateFlow<Map<AnalysisType, AnalysisDraft>>(emptyMap())
    val draftsByType: StateFlow<Map<AnalysisType, AnalysisDraft>> = _draftsByType.asStateFlow()

    private val _pendingAnalyzePrefillText = MutableStateFlow<String?>(null)
    val pendingAnalyzePrefillText: StateFlow<String?> = _pendingAnalyzePrefillText.asStateFlow()

    private val _pendingReportSummary = MutableStateFlow<String?>(null)
    val pendingReportSummary: StateFlow<String?> = _pendingReportSummary.asStateFlow()

    val remoteConfig: StateFlow<RemoteConfigSnapshot> = RemoteConfigHelper.snapshot

    private var activeAnalysisJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            draftStore.purgeLegacyDraftFiles()
        }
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

    private fun isAccountDeletingOrTombstoned(): Boolean {
        val state = _sessionState.value
        if (state is AuthSessionState.AccountDeletionInProgress ||
            state is AuthSessionState.AccountDeletionTombstoned
        ) {
            return true
        }
        return _cloudProfile.value?.accountStatus.equals("DELETING", ignoreCase = true)
    }

    private fun captureSessionContext(): AccountSessionContext? {
        val uid = activeUid?.takeIf { it.isNotBlank() } ?: return null
        val gen = sessionGeneration.get()
        if (!isSameSession(uid, gen) || isAccountDeletingOrTombstoned()) return null
        return AccountSessionContext(uid = uid, sessionGeneration = gen)
    }

    private fun isSessionContextValid(ctx: AccountSessionContext): Boolean =
        isSameSession(ctx.uid, ctx.sessionGeneration) && !isAccountDeletingOrTombstoned()

    private fun verifyWriteOwnership(ctx: AccountSessionContext?): String? {
        val safeCtx = ctx ?: return null
        return if (isSessionContextValid(safeCtx)) safeCtx.uid else null
    }

    fun setPendingAnalyzePrefillText(text: String) {
        if (captureSessionContext() == null) return
        _pendingAnalyzePrefillText.value = text.takeIf { it.isNotBlank() }
    }

    fun consumePendingAnalyzePrefillText(): String? {
        val text = _pendingAnalyzePrefillText.value
        _pendingAnalyzePrefillText.value = null
        return text
    }

    fun setPendingReportSummary(summary: String) {
        if (captureSessionContext() == null) return
        _pendingReportSummary.value = summary.takeIf { it.isNotBlank() }
    }

    fun consumePendingReportSummary(): String? {
        val summary = _pendingReportSummary.value
        _pendingReportSummary.value = null
        return summary
    }

    fun clearCloudOperationState() {
        _cloudOperationState.value = CloudOperationState.Idle
    }

    private fun publishStreamBanner(streamKey: String, banner: CloudSyncStatusBanner) {
        streamBanners[streamKey] = banner
        _syncBanner.value = CloudSyncMetadataResolver.combineBanners(streamBanners.values)
    }

    private suspend fun persistAnalysisFromCoordinator(sanitizedResult: AnalysisResult) {
        lastAnalysisSaveError = null
        lastAnalysisSaveConfirmed = false
        val ctx = captureSessionContext() ?: return
        if (!_cloudPreferencesLoaded.value || !_preferences.value.saveAnalysisHistory) {
            return
        }
        if (!ConnectivityHelper.isOnline(appContext)) {
            val offlineMsg = "You are offline. Analysis ran locally and is waiting to sync when online."
            lastAnalysisSaveError = offlineMsg
            pendingCloudRetryMap[sanitizedResult.analysisId] = sanitizedResult.copy(syncStatus = SyncStatus.RETRY_REQUIRED)
            _cloudOperationState.value = CloudOperationState.NetworkUnavailable(offlineMsg)
            return
        }
        val saveOutcome = runCatching {
            withTimeout(10_000L) {
                cloudRepo.saveAnalysis(ctx.uid, sanitizedResult)
            }
        }.getOrElse { err ->
            if (err is CancellationException && err !is kotlinx.coroutines.TimeoutCancellationException) {
                throw err
            }
            Result.failure(err)
        }
        if (!isSessionContextValid(ctx)) return
        saveOutcome
            .onSuccess {
                lastAnalysisSaveConfirmed = true
                lastAnalysisSaveError = null
                pendingCloudRetryMap.remove(sanitizedResult.analysisId)
            }
            .onFailure { err ->
                val opState = cloudRepo.toOperationFailureState(err, "Could not save analysis record to cloud.")
                val msg = when (opState) {
                    is CloudOperationState.PermissionDenied -> opState.reason
                    is CloudOperationState.SessionExpired -> opState.reason
                    is CloudOperationState.NetworkUnavailable -> opState.reason
                    is CloudOperationState.Failed -> opState.reason
                    else -> "Could not save analysis record to cloud."
                }
                lastAnalysisSaveError = msg
                pendingCloudRetryMap[sanitizedResult.analysisId] = sanitizedResult.copy(syncStatus = SyncStatus.RETRY_REQUIRED)
                _cloudOperationState.value = opState
            }
    }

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

        val emailOnlyUnverified = AuthVerificationPolicy.shouldBlockUnverifiedPasswordUser(user)
        if (emailOnlyUnverified) {
            teardownAccountScope()
            _sessionState.value = AuthSessionState.AwaitingEmailVerification(user)
            return
        }

        if (activeUid == user.uid &&
            (currentState is AuthSessionState.AuthenticatedOnboardingComplete ||
                currentState is AuthSessionState.AuthenticatedOnboardingIncomplete ||
                currentState is AuthSessionState.AuthenticatedProfileLoading ||
                currentState is AuthSessionState.AccountDeletionTombstoned)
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
                is AuthSessionState.AccountDeletionTombstoned -> {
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

        val tombCheck = cloudRepo.isAccountTombstoned(user.uid)
        if (!isSameSession(user.uid, gen)) return
        if (tombCheck.getOrNull() == true) {
            _cloudProfile.value = null
            _sessionState.value = AuthSessionState.AccountDeletionTombstoned(
                user = user,
                reason = "This account was permanently deleted. Finalize sign-in removal or sign out.",
                sessionGeneration = gen
            )
            return
        }

        when (val profileRes = cloudRepo.fetchUserProfileDetailed(user.uid)) {
            is ProfileFetchResult.Found -> {
                if (!isSameSession(user.uid, gen)) return
                val fetchedProfile = profileRes.profile
                if (fetchedProfile.accountStatus.equals("DELETING", ignoreCase = true)) {
                    _cloudProfile.value = null
                    _sessionState.value = AuthSessionState.AccountDeletionTombstoned(
                        user = user,
                        reason = "This account is locked or awaiting deletion completion.",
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

    fun retryAuthDeletionOnTombstoned() {
        val state = _sessionState.value as? AuthSessionState.AccountDeletionTombstoned ?: return
        val expectedUid = state.user.uid
        viewModelScope.launch {
            _authError.value = null
            // Ensure any leftover Firestore subcollections or root profile from a partial wipe are cleaned up first
            val firestoreCleanup = cloudRepo.deleteAllUserFirestoreData(expectedUid)
            if (firestoreCleanup.isFailure) {
                val err = firestoreCleanup.exceptionOrNull()
                _authError.value = FirebaseProvider.toUserSafeErrorMessage(
                    err ?: Exception("Cloud deletion incomplete."),
                    "Could not finish clearing cloud records. Check connectivity and retry."
                )
                return@launch
            }
            when (val authOutcome = authRepository.deleteCurrentAuthUser(expectedUid = expectedUid)) {
                AuthDeletionOutcome.Deleted -> {
                    withContext(NonCancellable) {
                        runCatching { draftStore.purgeLegacyDraftFiles() }
                        teardownAccountScope()
                        val cacheRes = FirebaseProvider.terminateAndClearFirestoreCache(appContext)
                        authRepository.signOutCompletely()
                        _sessionState.value = AuthSessionState.Unauthenticated(
                            if (cacheRes.isSuccess) {
                                "Deleted account authentication finalized."
                            } else {
                                "Account deleted. Restart the app if any in-memory cache warning persists."
                            }
                        )
                    }
                }
                is AuthDeletionOutcome.RequiresRecentLogin -> {
                    _authError.value = authOutcome.message
                }
                is AuthDeletionOutcome.SessionMissing -> {
                    _authError.value = authOutcome.message
                }
                is AuthDeletionOutcome.SessionMismatch -> {
                    teardownAccountScope()
                    _authError.value = authOutcome.message
                    _sessionState.value = AuthSessionState.SessionExpiredOrRevoked(authOutcome.message)
                }
                is AuthDeletionOutcome.Failed -> {
                    _authError.value = authOutcome.message
                }
            }
        }
    }

    private fun attachAccountScopedListeners(user: AuthUserSummary, gen: Long) {
        val uid = user.uid
        fun isCurrentSession(): Boolean = isSameSession(uid, gen)

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeUserProfile(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("profile", state.syncBanner)
                        val profile = state.data
                        if (profile != null) {
                            if (profile.accountStatus.equals("DELETING", ignoreCase = true)) {
                                _cloudProfile.value = null
                                _sessionState.value = AuthSessionState.AccountDeletionTombstoned(
                                    user = user,
                                    reason = "This account is locked or awaiting deletion completion.",
                                    sessionGeneration = gen
                                )
                            } else {
                                _cloudProfile.value = profile
                                if (profile.onboardingCompleted) {
                                    _sessionState.value = AuthSessionState.AuthenticatedOnboardingComplete(user, profile, gen)
                                }
                            }
                        }
                    }
                    is CloudStreamState.Error -> publishStreamBanner("profile", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("profile", CloudSyncStatusBanner.SYNCING)
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observePreferences(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("preferences", state.syncBanner)
                        _cloudPreferencesLoaded.value = true
                        val cloudPrefs = state.data
                        if (cloudPrefs != null) {
                            val domainPrefs = cloudPrefs.toUserPreferences(onboardingCompleted = true)
                            _preferences.value = domainPrefs
                            devicePrefsRepo.setThemeMode(domainPrefs.themeMode)
                            devicePrefsRepo.setLanguage(domainPrefs.language)
                            LrNotificationHelper.scheduleSafetyReminder(
                                appContext,
                                domainPrefs.notificationsEnabled && domainPrefs.safetyRemindersEnabled
                            )
                            if (!hasRunSessionRetentionPrune && !isRetentionPruneInFlight) {
                                isRetentionPruneInFlight = true
                                cloudRepo.pruneExpiredAnalyses(uid, domainPrefs.dataRetentionDays)
                                    .onSuccess {
                                        if (isCurrentSession()) hasRunSessionRetentionPrune = true
                                    }
                                isRetentionPruneInFlight = false
                            }
                        }
                    }
                    is CloudStreamState.Error -> publishStreamBanner("preferences", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("preferences", CloudSyncStatusBanner.SYNCING)
                }
            }
        }

        startAnalysesObserver(user, gen, savedOnly = _savedOnlyFilter.value)

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeTrustedContacts(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("contacts", state.syncBanner)
                        _trustedContacts.value = state.data
                    }
                    is CloudStreamState.Error -> publishStreamBanner("contacts", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("contacts", CloudSyncStatusBanner.SYNCING)
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeChecklistStates(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("checklists", state.syncBanner)
                        _checklistStates.value = state.data
                    }
                    is CloudStreamState.Error -> publishStreamBanner("checklists", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("checklists", CloudSyncStatusBanner.SYNCING)
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeConsents(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("consents", state.syncBanner)
                        _consentRecords.value = state.data
                    }
                    is CloudStreamState.Error -> publishStreamBanner("consents", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("consents", CloudSyncStatusBanner.SYNCING)
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeReports(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("reports", state.syncBanner)
                        _cloudReports.value = state.data
                    }
                    is CloudStreamState.Error -> publishStreamBanner("reports", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("reports", CloudSyncStatusBanner.SYNCING)
                }
            }
        }

        sessionJobs += viewModelScope.launch {
            cloudRepo.observeNotifications(uid).collect { state ->
                if (!isCurrentSession()) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("notifications", state.syncBanner)
                        _cloudNotifications.value = state.data
                    }
                    is CloudStreamState.Error -> publishStreamBanner("notifications", state.syncBanner)
                    CloudStreamState.Loading -> publishStreamBanner("notifications", CloudSyncStatusBanner.SYNCING)
                }
            }
        }
    }

    private fun startAnalysesObserver(user: AuthUserSummary, gen: Long, savedOnly: Boolean) {
        analysesListenerJob?.cancel()
        loadMoreJob?.cancel()
        loadMoreJob = null
        val uid = user.uid
        paginatedOlderAnalyses = emptyList()
        latestHeadAnalyses = emptyList()
        lastAnalysesCursor = null
        _hasMoreAnalyses.value = false
        _isLoadingMoreAnalyses.value = false
        _analysesLoadError.value = null
        analysesListenerJob = viewModelScope.launch {
            cloudRepo.observeAnalyses(uid, limit = ANALYSES_PAGE_SIZE, savedOnly = savedOnly).collect { state ->
                if (!isSameSession(uid, gen)) return@collect
                when (state) {
                    is CloudStreamState.Ready -> {
                        publishStreamBanner("analyses", state.syncBanner)
                        latestHeadAnalyses = state.data
                        val headIds = state.data.mapTo(HashSet(state.data.size)) { it.analysisId }
                        paginatedOlderAnalyses = paginatedOlderAnalyses.filterNot { it.analysisId in headIds }
                        if (paginatedOlderAnalyses.isEmpty()) {
                            lastAnalysesCursor = state.lastSnapshot
                            _hasMoreAnalyses.value = state.data.size >= ANALYSES_PAGE_SIZE.toInt() && state.lastSnapshot != null
                        }
                        val merged = mergeAnalysisPages(latestHeadAnalyses, paginatedOlderAnalyses)
                        _allActivity.value = merged
                        _recentActivity.value = if (savedOnly) _recentActivity.value else state.data.take(5)
                    }
                    is CloudStreamState.Error -> {
                        publishStreamBanner("analyses", state.syncBanner)
                        _analysesLoadError.value = state.message
                    }
                    CloudStreamState.Loading -> publishStreamBanner("analyses", CloudSyncStatusBanner.SYNCING)
                }
            }
        }
    }

    private fun mergeAnalysisPages(
        head: List<AnalysisResult>,
        older: List<AnalysisResult>
    ): List<AnalysisResult> {
        if (older.isEmpty()) return head
        val seenIds = LinkedHashSet<String>(head.size + older.size)
        val combined = ArrayList<AnalysisResult>(head.size + older.size)
        head.forEach { item ->
            if (seenIds.add(item.analysisId)) combined.add(item)
        }
        older.forEach { item ->
            if (seenIds.add(item.analysisId)) combined.add(item)
        }
        return combined
    }

    fun setSavedOnlyFilter(savedOnly: Boolean) {
        if (_savedOnlyFilter.value == savedOnly) return
        _savedOnlyFilter.value = savedOnly
        val state = _sessionState.value as? AuthSessionState.AuthenticatedOnboardingComplete ?: return
        startAnalysesObserver(state.user, state.sessionGeneration, savedOnly = savedOnly)
    }

    fun loadMoreAnalyses() {
        val cursor = lastAnalysesCursor ?: return
        if (_isLoadingMoreAnalyses.value) return
        val ctx = captureSessionContext() ?: return
        val savedOnly = _savedOnlyFilter.value
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _isLoadingMoreAnalyses.value = true
            _analysesLoadError.value = null
            try {
                cloudRepo.fetchMoreAnalyses(ctx.uid, cursor, savedOnly = savedOnly, limit = ANALYSES_PAGE_SIZE)
                    .onSuccess { (olderPage, nextCursor) ->
                        if (!isSessionContextValid(ctx)) return@onSuccess
                        val headIds = latestHeadAnalyses.mapTo(HashSet(latestHeadAnalyses.size)) { it.analysisId }
                        val filteredOlder = olderPage.filterNot { it.analysisId in headIds }
                        paginatedOlderAnalyses = mergeAnalysisPages(paginatedOlderAnalyses, filteredOlder)
                        lastAnalysesCursor = nextCursor
                        _hasMoreAnalyses.value = olderPage.size >= ANALYSES_PAGE_SIZE.toInt() && nextCursor != null
                        _allActivity.value = mergeAnalysisPages(latestHeadAnalyses, paginatedOlderAnalyses)
                    }
                    .onFailure { err ->
                        if (!isSessionContextValid(ctx)) return@onFailure
                        _analysesLoadError.value = FirebaseProvider.toUserSafeErrorMessage(
                            err,
                            "Could not load older activity records."
                        )
                    }
            } finally {
                if (isSessionContextValid(ctx)) {
                    _isLoadingMoreAnalyses.value = false
                }
            }
        }
    }

    fun retryLoadMoreAnalyses() {
        _analysesLoadError.value = null
        loadMoreAnalyses()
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
        activeAnalysisJob = null
        analysesListenerJob?.cancel()
        analysesListenerJob = null
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadResultJob?.cancel()
        loadResultJob = null
        sessionJobs.forEach { it.cancel() }
        sessionJobs.clear()
        streamBanners.clear()
        _syncBanner.value = CloudSyncStatusBanner.SYNCED
        hasRunSessionRetentionPrune = false
        isRetentionPruneInFlight = false
        lastAnalysesCursor = null
        paginatedOlderAnalyses = emptyList()
        latestHeadAnalyses = emptyList()
        _hasMoreAnalyses.value = false
        _isLoadingMoreAnalyses.value = false
        _analysesLoadError.value = null
        _savedOnlyFilter.value = false
        _cloudOperationState.value = CloudOperationState.Idle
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
        _selectedResultState.value = SelectedAnalysisUiState.Idle
        _pendingAnalyzePrefillText.value = null
        _pendingReportSummary.value = null
        _legacySummary.value = null
        _legacyMigrationResult.value = null
        _contactSaveError.value = null
        _profileSaveNotice.value = null
        _isSavingOnboarding.value = false
        _accountDeletionStatus.value = AccountDeletionStatus.Idle
        _analysisState.value = AnalysisUiState.Idle
        _draftsByType.value = emptyMap()
        pendingCloudRetryMap.clear()
        transientRawRequestByAnalysisId.clear()
        clearOcrState()
        clearQrOcrState()
        photoManager.clearInMemoryCache()
        LrNotificationHelper.clearAccountNotifications(appContext)
        purgeTemporaryAppDirs()
    }

    private fun purgeTemporaryAppDirs() {
        listOf("apk_inspect", "ocr_tmp", "share_tmp", "ocr_cache").forEach { dir ->
            runCatching { File(appContext.cacheDir, dir).deleteRecursively() }
        }
    }

    companion object {
        private const val ANALYSES_PAGE_SIZE = 50L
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
                is AuthOperationOutcome.VerificationEmailSent -> {
                    val msg = "Verification link sent. Open your inbox and verify your email."
                    _authInfoMessage.value = msg
                    _profileSaveNotice.value = msg
                }
                is AuthOperationOutcome.Failure -> {
                    _authError.value = res.userMessage
                    _profileSaveNotice.value = res.userMessage
                }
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
                        val msg = "Email address verified."
                        _authInfoMessage.value = msg
                        _profileSaveNotice.value = msg
                        handleAuthUserChanged(res.user)
                    } else {
                        val pendingMsg = "Email is still unverified. Click the verification link in your inbox, then tap Check Again."
                        _authError.value = pendingMsg
                        _profileSaveNotice.value = pendingMsg
                    }
                }
                is AuthOperationOutcome.Failure -> {
                    _authError.value = res.userMessage
                    _profileSaveNotice.value = res.userMessage
                }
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
            is AuthOperationOutcome.Success -> {
                if (!outcome.verificationDispatchNotice.isNullOrBlank()) {
                    _authInfoMessage.value = outcome.verificationDispatchNotice
                    _profileSaveNotice.value = outcome.verificationDispatchNotice
                }
            }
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
                if (cloudRepo.isAccountTombstoned(uid).getOrNull() == true) {
                    if (isSameSession(uid, gen)) {
                        _sessionState.value = AuthSessionState.AccountDeletionTombstoned(
                            user = state.user,
                            reason = "This account was permanently deleted and cannot be recreated.",
                            sessionGeneration = gen
                        )
                    }
                    return@launch
                }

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
                    saveAnalysisHistory = draft.saveAnalysisHistory,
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

                if (draft.saveAnalysisHistory) {
                    cloudRepo.recordConsent(uid, "CLOUD_ANALYSIS_HISTORY", true, "2.0")
                }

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
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        if (age !in AuthValidators.MIN_ADULT_AGE_YEARS..AuthValidators.MAX_ADULT_AGE_YEARS) {
            _profileSaveNotice.value = "Age must be between 18 and 120 years."
            return
        }
        viewModelScope.launch {
            _profileSaveNotice.value = null
            val existing = _cloudProfile.value ?: return@launch
            val updateFields = CloudUserProfile.toProfileDetailsUpdateMap(
                firstName = firstName,
                lastName = lastName,
                age = age,
                country = country,
                stateOrRegion = stateOrRegion,
                cityOrTown = cityOrTown,
                profession = profession,
                discoverySource = discoverySource,
                preferredLanguage = preferredLanguage
            )
            cloudRepo.updateProfileFields(uid, updateFields)
                .onSuccess {
                    if (!isSessionContextValid(ctx)) return@onSuccess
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
                    _cloudProfile.value = updated
                    setLanguage(preferredLanguage)
                    _profileSaveNotice.value = "Profile saved to cloud."
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    val opState = cloudRepo.toOperationFailureState(err, "Failed to update profile.")
                    _cloudOperationState.value = opState
                    _profileSaveNotice.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to update profile.")
                }
        }
    }

    fun removeProfileAvatar() {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            photoManager.clearInMemoryCache()
            val updated = _cloudProfile.value?.copy(photoStoragePath = null, photoDownloadUrl = null)
            cloudRepo.updateProfileFields(uid, CloudUserProfile.toClearAvatarUpdateMap())
                .onSuccess {
                    if (!isSessionContextValid(ctx)) return@onSuccess
                    if (updated != null) _cloudProfile.value = updated
                    _profileSaveNotice.value = "Using initials avatar."
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to update avatar.")
                    _profileSaveNotice.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to update avatar.")
                }
        }
    }

    fun clearProfileSaveNotice() {
        _profileSaveNotice.value = null
    }

    // ---- Legacy Local Room Migration ----

    fun migrateLegacyDataWithConsent() {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            val result = legacyMigrationManager.migrateWithConsent(uid)
            if (!isSessionContextValid(ctx)) return@launch
            _legacyMigrationResult.value = result
            if (result is LegacyMigrationExecutionResult.NothingToMigrate ||
                result is LegacyMigrationExecutionResult.DeletedWithoutUpload
            ) {
                _legacySummary.value = null
            }
        }
    }

    fun deleteLegacyDataWithoutUpload() {
        val ctx = captureSessionContext() ?: return
        viewModelScope.launch {
            val result = legacyMigrationManager.deleteLegacyWithoutUpload()
            if (!isSessionContextValid(ctx)) return@launch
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
                val cacheClearResult = FirebaseProvider.terminateAndClearFirestoreCache(appContext)
                authRepository.signOutCompletely()
                _sessionState.value = AuthSessionState.Unauthenticated(
                    if (cacheClearResult.isSuccess) {
                        "Signed out securely. Local caches cleared."
                    } else {
                        "Signed out. Restart the app if any in-memory cache warning persists."
                    }
                )
            }
        }
    }

    fun resetAccountDeletionStatus() {
        _accountDeletionStatus.value = AccountDeletionStatus.Idle
    }

    fun executeCompleteAccountDeletion() {
        val ctx = captureSessionContext() ?: return
        val uid = ctx.uid
        val gen = ctx.sessionGeneration
        viewModelScope.launch {
            _accountDeletionStatus.value = AccountDeletionStatus.Running("1/4 Verifying recent authentication...")
            _sessionState.value = AuthSessionState.AccountDeletionInProgress("Verifying recent sign-in before deletion...")

            // LR-SEC-002: Enforce recent authentication BEFORE marking DELETING or erasing Firestore records.
            val recentCheck = authRepository.hasRecentAuthentication(expectedUid = uid, maxAgeSeconds = 300L)
            if (recentCheck.getOrNull() != true) {
                _accountDeletionStatus.value = AccountDeletionStatus.RequiresReauthentication
                restoreAuthenticatedSessionAfterDeleteFailure(uid, gen, cloudDeleteAttempted = false)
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
                restoreAuthenticatedSessionAfterDeleteFailure(uid, gen, cloudDeleteAttempted = true)
                return@launch
            }

            _accountDeletionStatus.value = AccountDeletionStatus.Running("3/4 Deleting authentication account...")
            when (val authOutcome = authRepository.deleteCurrentAuthUser(expectedUid = uid)) {
                AuthDeletionOutcome.Deleted -> {
                    _accountDeletionStatus.value = AccountDeletionStatus.Running("4/4 Clearing memory caches & signing out...")
                    withContext(NonCancellable) {
                        runCatching { legacyMigrationManager.deleteLegacyWithoutUpload() }
                        runCatching { draftStore.purgeLegacyDraftFiles() }
                        teardownAccountScope()
                        FirebaseProvider.terminateAndClearFirestoreCache(appContext)
                        authRepository.signOutCompletely()
                        _accountDeletionStatus.value = AccountDeletionStatus.Completed
                        _sessionState.value = AuthSessionState.Unauthenticated(
                            "Your account and all cloud records were permanently deleted."
                        )
                    }
                }
                is AuthDeletionOutcome.RequiresRecentLogin -> {
                    _accountDeletionStatus.value = AccountDeletionStatus.RequiresReauthentication
                    restoreAuthenticatedSessionAfterDeleteFailure(uid, gen, cloudDeleteAttempted = true)
                }
                is AuthDeletionOutcome.SessionMissing -> {
                    _accountDeletionStatus.value = AccountDeletionStatus.Failed(reason = authOutcome.message)
                    restoreAuthenticatedSessionAfterDeleteFailure(uid, gen, cloudDeleteAttempted = true)
                }
                is AuthDeletionOutcome.SessionMismatch -> {
                    teardownAccountScope()
                    _accountDeletionStatus.value = AccountDeletionStatus.Failed(reason = authOutcome.message)
                    _sessionState.value = AuthSessionState.SessionExpiredOrRevoked(authOutcome.message)
                }
                is AuthDeletionOutcome.Failed -> {
                    _accountDeletionStatus.value = AccountDeletionStatus.Failed(reason = authOutcome.message)
                    restoreAuthenticatedSessionAfterDeleteFailure(uid, gen, cloudDeleteAttempted = true)
                }
            }
        }
    }

    private suspend fun restoreAuthenticatedSessionAfterDeleteFailure(
        uid: String,
        gen: Long,
        cloudDeleteAttempted: Boolean
    ) {
        val current = authRepository.currentUserSummary()
        if (current == null) {
            teardownAccountScope()
            _sessionState.value = AuthSessionState.Unauthenticated()
            return
        }
        if (current.uid != uid) {
            teardownAccountScope()
            _sessionState.value = AuthSessionState.SessionExpiredOrRevoked(
                "Signed-in account changed during deletion."
            )
            return
        }
        if (cloudDeleteAttempted) {
            val isTombstoned = cloudRepo.isAccountTombstoned(uid).getOrNull() == true
            val profFetch = cloudRepo.fetchUserProfileDetailed(uid)
            val isDeletingOrGone = isTombstoned ||
                (profFetch is ProfileFetchResult.Found && profFetch.profile.accountStatus.equals("DELETING", ignoreCase = true)) ||
                profFetch is ProfileFetchResult.NotCreatedYet
            if (isDeletingOrGone) {
                _cloudProfile.value = null
                _sessionState.value = AuthSessionState.AccountDeletionTombstoned(
                    user = current,
                    reason = "Cloud account records are locked or deleted. Reauthenticate or finalize deletion below.",
                    sessionGeneration = gen
                )
                return
            }
        }
        val prof = _cloudProfile.value
        _sessionState.value = if (prof != null && prof.onboardingCompleted && !prof.accountStatus.equals("DELETING", ignoreCase = true)) {
            AuthSessionState.AuthenticatedOnboardingComplete(current, prof, gen)
        } else {
            AuthSessionState.AuthenticatedOnboardingIncomplete(current, gen)
        }
    }

    // ---- Volatile Session-Only Draft Management (Memory-Only, Zero Disk Storage) ----

    fun saveDraft(
        analysisType: AnalysisType,
        primaryInput: String,
        secondaryInput: String = "",
        headersInput: String = "",
        reviewedOcrText: String = ""
    ) {
        if (captureSessionContext() == null) return

        val draft = AnalysisDraft(
            analysisType = analysisType,
            primaryInput = primaryInput,
            secondaryInput = secondaryInput,
            headersInput = headersInput,
            reviewedOcrText = reviewedOcrText,
            updatedAt = System.currentTimeMillis()
        )
        _draftsByType.value = if (draft.hasContent()) {
            _draftsByType.value + (analysisType to draft)
        } else {
            _draftsByType.value - analysisType
        }
    }

    fun discardDraft(analysisType: AnalysisType) {
        _draftsByType.value = _draftsByType.value - analysisType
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
        val ctx = captureSessionContext() ?: return
        activeAnalysisJob?.cancel()
        activeAnalysisJob = viewModelScope.launch {
            _analysisState.value = AnalysisUiState.Loading
            lastAnalysisSaveError = null
            lastAnalysisSaveConfirmed = false
            var navigatedPreliminary = false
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
                val expectOnlineContextual = !request.forceLocalOnly &&
                    !request.localOnlyMode &&
                    request.aiConsentGranted &&
                    ConnectivityHelper.isOnline(appContext)

                val outcome = coordinator.runAnalysis(
                    request = request,
                    prefs = currentPrefs,
                    sessionUid = ctx.uid,
                    sessionGeneration = ctx.sessionGeneration,
                    onPreliminaryResult = { prelim ->
                        if (isSessionContextValid(ctx) && expectOnlineContextual && !navigatedPreliminary) {
                            navigatedPreliminary = true
                            transientRawRequestByAnalysisId[prelim.analysisId] = request
                            _selectedResultState.value = SelectedAnalysisUiState.Loaded(prelim)
                            _analysisState.value = AnalysisUiState.Success(
                                result = prelim,
                                isAiEnhancementInProgress = true
                            )
                            onComplete(prelim)
                        }
                    }
                )
                if (!isSessionContextValid(ctx)) return@launch

                val saveErr = lastAnalysisSaveError
                val saveConfirmed = lastAnalysisSaveConfirmed
                val adjustedResult = when {
                    saveErr != null -> outcome.result.copy(syncStatus = SyncStatus.RETRY_REQUIRED)
                    saveConfirmed -> outcome.result.copy(syncStatus = SyncStatus.SYNCED)
                    else -> outcome.result.copy(syncStatus = SyncStatus.LOCAL_ONLY)
                }
                transientRawRequestByAnalysisId[adjustedResult.analysisId] = request
                _selectedResultState.value = SelectedAnalysisUiState.Loaded(adjustedResult)
                _analysisState.value = AnalysisUiState.Success(
                    result = adjustedResult,
                    aiErrorBanner = outcome.aiErrorBanner,
                    redactedTypes = outcome.redactedFieldsNotice,
                    cloudSaveError = saveErr,
                    cloudSavedConfirmed = saveConfirmed,
                    isAiEnhancementInProgress = false
                )

                // Clear draft for both requested type and resolved type upon successful completion
                discardDraft(adjustedResult.contentType)
                if (contentType != null && contentType != adjustedResult.contentType) {
                    discardDraft(contentType)
                }

                if (isSessionContextValid(ctx) &&
                    currentPrefs.notificationsEnabled &&
                    currentPrefs.analysisNotificationsEnabled
                ) {
                    LrNotificationHelper.postAnalysisNotification(
                        context = appContext,
                        result = adjustedResult,
                        targetUid = ctx.uid
                    )
                }
                if (!navigatedPreliminary) {
                    onComplete(adjustedResult)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isSessionContextValid(ctx)) return@launch
                _analysisState.value = AnalysisUiState.Error(
                    e.localizedMessage ?: "Analysis could not be completed."
                )
            }
        }
    }

    fun cancelAnalysis() {
        activeAnalysisJob?.cancel()
        val current = _analysisState.value
        if (current is AnalysisUiState.Success && current.isAiEnhancementInProgress) {
            _analysisState.value = current.copy(isAiEnhancementInProgress = false)
        } else {
            _analysisState.value = AnalysisUiState.Idle
        }
    }

    fun resetAnalysisState() {
        _analysisState.value = AnalysisUiState.Idle
    }

    fun retryCloudSave(analysisId: String) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        val currentLoaded = (_selectedResultState.value as? SelectedAnalysisUiState.Loaded)?.result
        val candidate = pendingCloudRetryMap[analysisId]
            ?: currentLoaded?.takeIf { it.analysisId == analysisId }
            ?: return
        viewModelScope.launch {
            if (!ConnectivityHelper.isOnline(appContext)) {
                val msg = "Still offline. Connect to internet and tap Retry cloud save."
                _cloudOperationState.value = CloudOperationState.NetworkUnavailable(msg)
                val ui = _analysisState.value
                if (ui is AnalysisUiState.Success && ui.result.analysisId == analysisId) {
                    _analysisState.value = ui.copy(cloudSaveError = msg)
                }
                return@launch
            }
            _cloudOperationState.value = CloudOperationState.Saving("Saving analysis to cloud...")
            cloudRepo.saveAnalysis(uid, candidate)
                .onSuccess {
                    if (!isSessionContextValid(ctx)) return@onSuccess
                    pendingCloudRetryMap.remove(analysisId)
                    val synced = candidate.copy(syncStatus = SyncStatus.SYNCED, updatedAt = System.currentTimeMillis())
                    val sel = _selectedResultState.value
                    if (sel is SelectedAnalysisUiState.Loaded && sel.result.analysisId == analysisId) {
                        _selectedResultState.value = SelectedAnalysisUiState.Loaded(synced)
                    }
                    _cloudOperationState.value = CloudOperationState.Idle
                    val ui = _analysisState.value
                    if (ui is AnalysisUiState.Success && ui.result.analysisId == analysisId) {
                        _analysisState.value = ui.copy(
                            result = synced,
                            cloudSaveError = null,
                            cloudSavedConfirmed = true
                        )
                    }
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    val op = cloudRepo.toOperationFailureState(err, "Cloud save retry failed.")
                    _cloudOperationState.value = op
                    val msg = when (op) {
                        is CloudOperationState.PermissionDenied -> op.reason
                        is CloudOperationState.SessionExpired -> op.reason
                        is CloudOperationState.NetworkUnavailable -> op.reason
                        is CloudOperationState.Failed -> op.reason
                        else -> "Cloud save retry failed."
                    }
                    val ui = _analysisState.value
                    if (ui is AnalysisUiState.Success && ui.result.analysisId == analysisId) {
                        _analysisState.value = ui.copy(cloudSaveError = msg)
                    }
                }
        }
    }

    fun reanalyzeResult(
        result: AnalysisResult,
        forceLocalOnly: Boolean = false,
        onComplete: (AnalysisResult) -> Unit = {}
    ) {
        if (captureSessionContext() == null) return
        val storedRequest = transientRawRequestByAnalysisId[result.analysisId]
        val primary = storedRequest?.primaryInput ?: result.extractedArtifacts.firstOrNull() ?: result.sanitizedTitle
        val secondary = storedRequest?.secondaryInput.orEmpty()
        val headers = storedRequest?.headersInput.orEmpty()
        val ocr = storedRequest?.extractedOcrText.orEmpty()
        val apkMeta = storedRequest?.packageNameOrApkInfo
        runAnalysis(
            contentType = result.contentType,
            primaryInput = primary,
            secondaryInput = secondary,
            headersInput = headers,
            extractedOcrText = ocr,
            apkMetadata = apkMeta,
            forceLocalOnly = forceLocalOnly,
            onComplete = onComplete
        )
    }

    fun reportIncorrectAssessment(
        result: AnalysisResult,
        userNote: String,
        onDone: (Result<String>) -> Unit = {}
    ) {
        val summaryNote = buildString {
            appendLine("Assessment feedback for ${result.contentType.name}")
            appendLine("Title: ${result.sanitizedTitle}")
            appendLine("Recorded Assessment: ${result.assessment.name}")
            appendLine("Processing Mode: ${result.processingMode.name}")
            if (userNote.isNotBlank()) {
                appendLine("User note: ${userNote.trim()}")
            }
        }
        saveIncidentReportDraft(
            title = "Assessment Feedback: ${result.sanitizedTitle.take(60)}",
            category = "Assessment Feedback",
            notes = summaryNote,
            onDone = onDone
        )
    }

    fun loadResultById(analysisId: String) {
        val ctx = captureSessionContext() ?: run {
            _selectedResultState.value = SelectedAnalysisUiState.AccessDenied(
                analysisId = analysisId,
                message = "Sign in to view this analysis record."
            )
            return
        }
        loadResultJob?.cancel()
        _selectedResultState.value = SelectedAnalysisUiState.Loading(analysisId)

        val cached = pendingCloudRetryMap[analysisId]
            ?: _allActivity.value.firstOrNull { it.analysisId == analysisId }
        if (cached != null) {
            _selectedResultState.value = SelectedAnalysisUiState.Loaded(cached)
            return
        }

        loadResultJob = viewModelScope.launch {
            cloudRepo.getAnalysisById(ctx.uid, analysisId)
                .onSuccess { found ->
                    if (!isSessionContextValid(ctx)) return@onSuccess
                    _selectedResultState.value = if (found != null) {
                        SelectedAnalysisUiState.Loaded(found)
                    } else {
                        SelectedAnalysisUiState.NotFound(analysisId)
                    }
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    _selectedResultState.value = when (val op = cloudRepo.toOperationFailureState(err, "Unable to load analysis record.")) {
                        is CloudOperationState.PermissionDenied,
                        is CloudOperationState.SessionExpired -> SelectedAnalysisUiState.AccessDenied(
                            analysisId = analysisId,
                            message = when (op) {
                                is CloudOperationState.PermissionDenied -> op.reason
                                is CloudOperationState.SessionExpired -> op.reason
                                else -> "Access denied for this analysis record."
                            }
                        )
                        is CloudOperationState.NetworkUnavailable -> SelectedAnalysisUiState.OfflineUnavailable(
                            analysisId = analysisId,
                            message = op.reason
                        )
                        is CloudOperationState.Failed -> SelectedAnalysisUiState.Error(
                            analysisId = analysisId,
                            message = op.reason
                        )
                        else -> SelectedAnalysisUiState.Error(
                            analysisId = analysisId,
                            message = "Unable to load analysis record."
                        )
                    }
                }
        }
    }

    fun setResultForView(result: AnalysisResult) {
        loadResultJob?.cancel()
        _selectedResultState.value = SelectedAnalysisUiState.Loaded(result)
    }

    fun toggleSaveResult(result: AnalysisResult) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        val targetId = result.analysisId
        viewModelScope.launch {
            val newSaved = !result.isSaved
            val updated = result.copy(isSaved = newSaved, updatedAt = System.currentTimeMillis())
            val currentSel = _selectedResultState.value
            val matchesSelected = (currentSel as? SelectedAnalysisUiState.Loaded)?.result?.analysisId == targetId
            if (matchesSelected) {
                _selectedResultState.value = SelectedAnalysisUiState.Loaded(updated)
            }
            val existsRes = cloudRepo.getAnalysisById(uid, targetId)
            val saveRes = if (existsRes.getOrNull() != null) {
                cloudRepo.toggleAnalysisSaved(uid, targetId, newSaved)
            } else {
                cloudRepo.saveAnalysis(uid, updated)
            }
            if (!isSessionContextValid(ctx)) return@launch
            saveRes
                .onSuccess {
                    val syncedResult = updated.copy(syncStatus = SyncStatus.SYNCED)
                    val latestSel = _selectedResultState.value
                    if ((latestSel as? SelectedAnalysisUiState.Loaded)?.result?.analysisId == targetId) {
                        _selectedResultState.value = SelectedAnalysisUiState.Loaded(syncedResult)
                    }
                    val currentUi = _analysisState.value
                    if (currentUi is AnalysisUiState.Success && currentUi.result.analysisId == syncedResult.analysisId) {
                        _analysisState.value = currentUi.copy(
                            result = syncedResult,
                            cloudSaveError = null,
                            cloudSavedConfirmed = true
                        )
                    }
                }
                .onFailure { err ->
                    val latestSel = _selectedResultState.value
                    if ((latestSel as? SelectedAnalysisUiState.Loaded)?.result?.analysisId == targetId) {
                        _selectedResultState.value = SelectedAnalysisUiState.Loaded(
                            result.copy(syncStatus = SyncStatus.RETRY_REQUIRED)
                        )
                    }
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to update saved state.")
                }
        }
    }

    fun extractImageOcrAndQr(uri: Uri) {
        val ctx = captureSessionContext() ?: return
        viewModelScope.launch {
            _isOcrLoading.value = true
            _ocrState.value?.previewBitmap?.recycle()
            val extracted = OcrAndImageHelper.extractFromImageUri(appContext, uri)
            if (isSessionContextValid(ctx)) {
                _ocrState.value = extracted
                _isOcrLoading.value = false
            } else {
                extracted.previewBitmap?.recycle()
            }
        }
    }

    fun extractQrFromImageUri(uri: Uri) {
        val ctx = captureSessionContext() ?: return
        viewModelScope.launch {
            _qrOcrState.value?.previewBitmap?.recycle()
            val extracted = OcrAndImageHelper.extractFromImageUri(appContext, uri)
            if (isSessionContextValid(ctx)) {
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
        val ctx = captureSessionContext() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val apps = ApkAnalyzer.listVisibleLauncherApps(appContext)
            if (isSessionContextValid(ctx)) {
                _installedApps.value = apps
            }
        }
    }

    fun inspectApkFileUri(uri: Uri, onInspected: (AnalysisResult) -> Unit) {
        val ctx = captureSessionContext() ?: return
        viewModelScope.launch {
            _apkError.value = null
            _analysisState.value = AnalysisUiState.Loading
            val result = ApkAnalyzer.inspectApkUri(appContext, uri)
            if (!isSessionContextValid(ctx)) return@launch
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
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.deleteAnalysis(uid, id)
                .onSuccess {
                    if (!isSessionContextValid(ctx)) return@onSuccess
                    paginatedOlderAnalyses = paginatedOlderAnalyses.filterNot { it.analysisId == id }
                    latestHeadAnalyses = latestHeadAnalyses.filterNot { it.analysisId == id }
                    _allActivity.value = mergeAnalysisPages(latestHeadAnalyses, paginatedOlderAnalyses)
                    _recentActivity.value = latestHeadAnalyses.take(5)
                    val curSel = _selectedResultState.value
                    val selId = (curSel as? SelectedAnalysisUiState.Loaded)?.result?.analysisId
                        ?: (curSel as? SelectedAnalysisUiState.Loading)?.analysisId
                    if (selId == id) {
                        _selectedResultState.value = SelectedAnalysisUiState.Deleted(id)
                    }
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to delete analysis record.")
                }
        }
    }

    fun deleteActivities(ids: List<String>) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.deleteAnalyses(uid, ids)
                .onSuccess {
                    if (!isSessionContextValid(ctx)) return@onSuccess
                    val removed = ids.toSet()
                    paginatedOlderAnalyses = paginatedOlderAnalyses.filterNot { it.analysisId in removed }
                    latestHeadAnalyses = latestHeadAnalyses.filterNot { it.analysisId in removed }
                    _allActivity.value = mergeAnalysisPages(latestHeadAnalyses, paginatedOlderAnalyses)
                    _recentActivity.value = latestHeadAnalyses.take(5)
                    val curSel = _selectedResultState.value
                    val selId = (curSel as? SelectedAnalysisUiState.Loaded)?.result?.analysisId
                        ?: (curSel as? SelectedAnalysisUiState.Loading)?.analysisId
                    if (selId != null && selId in removed) {
                        _selectedResultState.value = SelectedAnalysisUiState.Deleted(selId)
                    }
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to delete selected records.")
                }
        }
    }

    fun clearHistory() {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.clearAllAnalyses(uid)
                .onSuccess {
                    if (!isSessionContextValid(ctx)) return@onSuccess
                    paginatedOlderAnalyses = emptyList()
                    latestHeadAnalyses = emptyList()
                    lastAnalysesCursor = null
                    _hasMoreAnalyses.value = false
                    _allActivity.value = emptyList()
                    _recentActivity.value = emptyList()
                    val curSel = _selectedResultState.value
                    val selId = (curSel as? SelectedAnalysisUiState.Loaded)?.result?.analysisId
                        ?: (curSel as? SelectedAnalysisUiState.Loading)?.analysisId
                    if (selId != null) {
                        _selectedResultState.value = SelectedAnalysisUiState.Deleted(selId)
                    }
                }
                .onFailure { err ->
                    if (!isSessionContextValid(ctx)) return@onFailure
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to clear cloud analysis history.")
                }
        }
    }

    fun saveTrustedContact(contact: TrustedContact) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.upsertTrustedContact(uid, contact)
                .onSuccess { if (isSessionContextValid(ctx)) _contactSaveError.value = null }
                .onFailure { err ->
                    if (isSessionContextValid(ctx)) {
                        _contactSaveError.value = FirebaseProvider.toUserSafeErrorMessage(err, "Failed to save contact.")
                        _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to save contact.")
                    }
                }
        }
    }

    fun clearContactSaveError() {
        _contactSaveError.value = null
    }

    fun deleteTrustedContact(contact: TrustedContact) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        val docId = contact.cloudDocId ?: return
        viewModelScope.launch {
            cloudRepo.deleteTrustedContact(uid, docId)
                .onFailure { err ->
                    if (isSessionContextValid(ctx)) {
                        _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to remove trusted contact.")
                    }
                }
        }
    }

    fun toggleChecklistItem(checklistId: String, itemId: String, checked: Boolean) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.setChecklistItem(uid, checklistId, itemId, checked)
                .onFailure { err ->
                    if (isSessionContextValid(ctx)) {
                        _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to sync checklist update.")
                    }
                }
        }
    }

    fun saveIncidentReportDraft(
        title: String,
        category: String,
        notes: String,
        existingReportId: String? = null,
        onDone: (Result<String>) -> Unit = {}
    ) {
        val ctx = captureSessionContext()
        val uid = verifyWriteOwnership(ctx) ?: run {
            onDone(Result.failure(IllegalStateException("Account session is locked or unavailable.")))
            return
        }
        viewModelScope.launch {
            val res = cloudRepo.saveReportDraft(
                uid = uid,
                title = title,
                category = category,
                rawNotes = notes,
                existingReportId = existingReportId
            )
            if (ctx != null && isSessionContextValid(ctx)) {
                res.onFailure { err ->
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to save incident draft.")
                }
                onDone(res)
            }
        }
    }

    fun deleteIncidentReportDraft(
        reportId: String,
        onDone: (Result<Unit>) -> Unit = {}
    ) {
        val ctx = captureSessionContext()
        val uid = verifyWriteOwnership(ctx) ?: run {
            onDone(Result.failure(IllegalStateException("Account session is locked or unavailable.")))
            return
        }
        viewModelScope.launch {
            val res = cloudRepo.deleteReportDraft(uid, reportId)
            if (ctx != null && isSessionContextValid(ctx)) {
                res.onFailure { err ->
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to delete incident draft.")
                }
                onDone(res)
            }
        }
    }

    fun markNotificationRead(notificationId: String) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.markNotificationRead(uid, notificationId)
                .onFailure { err ->
                    if (isSessionContextValid(ctx)) {
                        _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to update notification.")
                    }
                }
        }
    }

    fun deleteNotification(notificationId: String) {
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.deleteNotification(uid, notificationId)
                .onFailure { err ->
                    if (isSessionContextValid(ctx)) {
                        _cloudOperationState.value = cloudRepo.toOperationFailureState(err, "Failed to delete notification.")
                    }
                }
        }
    }

    // ---- Preferences Sync ----

    private fun updatePreferenceFieldsScoped(
        fields: Map<String, Any>,
        transform: (UserPreferences) -> UserPreferences
    ) {
        val previous = _preferences.value
        val next = transform(previous)
        _preferences.value = next
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.updatePreferenceFields(uid, fields)
                .onFailure { err ->
                    if (isSessionContextValid(ctx)) {
                        _preferences.value = previous
                        _cloudOperationState.value = cloudRepo.toOperationFailureState(
                            err,
                            "Failed to save preference change to cloud."
                        )
                    }
                }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { devicePrefsRepo.setThemeMode(mode) }
        updatePreferenceFieldsScoped(mapOf("themeMode" to mode.name)) { it.copy(themeMode = mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { devicePrefsRepo.setLanguage(language) }
        updatePreferenceFieldsScoped(mapOf("language" to language.code)) { it.copy(language = language) }
    }

    fun setLocalOnlyProcessing(enabled: Boolean) {
        val nextAi = if (enabled) false else _preferences.value.aiAssistedAnalysis
        updatePreferenceFieldsScoped(
            mapOf(
                "localOnlyProcessing" to enabled,
                "aiAssistedAnalysis" to nextAi
            )
        ) {
            it.copy(
                localOnlyProcessing = enabled,
                aiAssistedAnalysis = nextAi
            )
        }
    }

    fun grantAiConsentAndEnable(enabled: Boolean) {
        val previous = _preferences.value
        val nextLocalOnly = if (enabled) false else previous.localOnlyProcessing
        val next = previous.copy(
            aiAssistedAnalysis = enabled,
            externalAiConsentGranted = enabled,
            localOnlyProcessing = nextLocalOnly
        )
        _preferences.value = next
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.updateConsentAndPreferenceAtomically(
                uid = uid,
                consentType = "EXTERNAL_GEMINI_AI",
                granted = enabled,
                preferenceFields = mapOf(
                    "aiAssistedAnalysis" to enabled,
                    "externalAiConsentGranted" to enabled,
                    "localOnlyProcessing" to nextLocalOnly
                )
            ).onFailure { err ->
                if (isSessionContextValid(ctx)) {
                    _preferences.value = previous
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(
                        err,
                        "Failed to update AI consent settings."
                    )
                }
            }
        }
    }

    fun setSaveAnalysisHistory(enabled: Boolean) {
        val previous = _preferences.value
        _preferences.value = previous.copy(saveAnalysisHistory = enabled)
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            cloudRepo.updateConsentAndPreferenceAtomically(
                uid = uid,
                consentType = "CLOUD_ANALYSIS_HISTORY",
                granted = enabled,
                preferenceFields = mapOf("saveAnalysisHistory" to enabled)
            ).onFailure { err ->
                if (isSessionContextValid(ctx)) {
                    _preferences.value = previous
                    _cloudOperationState.value = cloudRepo.toOperationFailureState(
                        err,
                        "Failed to update history saving setting."
                    )
                }
            }
        }
    }

    fun setRedactSensitiveInfo(enabled: Boolean) {
        updatePreferenceFieldsScoped(mapOf("redactSensitiveInfo" to enabled)) {
            it.copy(redactSensitiveInfo = enabled)
        }
    }

    fun setDataRetentionDays(days: Int) {
        val bounded = if (days <= 0) 365 else days.coerceIn(1, 365)
        updatePreferenceFieldsScoped(mapOf("dataRetentionDays" to bounded)) {
            it.copy(dataRetentionDays = bounded)
        }
        val ctx = captureSessionContext() ?: return
        val uid = verifyWriteOwnership(ctx) ?: return
        viewModelScope.launch {
            if (!isSessionContextValid(ctx)) return@launch
            cloudRepo.pruneExpiredAnalyses(uid, bounded)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        val previous = _preferences.value
        val nextSafety = if (!enabled) false else previous.safetyRemindersEnabled
        val nextAnalysis = if (!enabled) false else previous.analysisNotificationsEnabled
        updatePreferenceFieldsScoped(
            mapOf(
                "notificationsEnabled" to enabled,
                "safetyRemindersEnabled" to nextSafety,
                "analysisNotificationsEnabled" to nextAnalysis
            )
        ) {
            it.copy(
                notificationsEnabled = enabled,
                safetyRemindersEnabled = nextSafety,
                analysisNotificationsEnabled = nextAnalysis
            )
        }
        if (enabled) {
            LrNotificationHelper.ensureNotificationChannels(appContext)
            if (nextSafety) {
                LrNotificationHelper.scheduleSafetyReminder(appContext, true)
            }
        } else {
            LrNotificationHelper.clearAccountNotifications(appContext)
        }
    }

    fun setSafetyRemindersEnabled(enabled: Boolean) {
        updatePreferenceFieldsScoped(mapOf("safetyRemindersEnabled" to enabled)) {
            it.copy(safetyRemindersEnabled = enabled)
        }
        val activeMaster = _preferences.value.notificationsEnabled
        LrNotificationHelper.scheduleSafetyReminder(appContext, enabled && activeMaster)
    }

    fun setAnalysisNotificationsEnabled(enabled: Boolean) {
        updatePreferenceFieldsScoped(mapOf("analysisNotificationsEnabled" to enabled)) {
            it.copy(analysisNotificationsEnabled = enabled)
        }
    }
}
