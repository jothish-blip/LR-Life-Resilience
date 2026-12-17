package com.example.features.common

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.LrNotificationHelper
import com.example.core.localization.AppLanguage
import com.example.core.security.CryptoManager
import com.example.data.local.LrDatabase
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.LrRepository
import com.example.domain.analysis.ApkAnalyzer
import com.example.domain.analysis.GeminiSafetyEngine
import com.example.domain.analysis.ImageExtractionResult
import com.example.domain.analysis.OcrAndImageHelper
import com.example.domain.analysis.UniversalAnalysisCoordinator
import com.example.domain.model.AnalysisInputRequest
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.ApkInspectionMetadata
import com.example.domain.model.TrustedContact
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

class LrMainViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val prefsRepo = UserPreferencesRepository(context)
    private val database = LrDatabase.getInstance(context)
    private val cryptoManager = CryptoManager()
    val repository = LrRepository(database, cryptoManager)
    private val geminiEngine = GeminiSafetyEngine()
    private val coordinator = UniversalAnalysisCoordinator(context, repository, geminiEngine)

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserPreferences()
    )

    val allActivity: StateFlow<List<AnalysisResult>> = repository.allAnalysisRecords.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val recentActivity: StateFlow<List<AnalysisResult>> = repository.observeRecentActivity(5).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val trustedContacts: StateFlow<List<TrustedContact>> = repository.trustedContacts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val checklistStates: StateFlow<Map<String, Boolean>> = repository.checklistStates.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyMap()
    )

    private val _analysisState = MutableStateFlow<AnalysisUiState>(AnalysisUiState.Idle)
    val analysisState: StateFlow<AnalysisUiState> = _analysisState.asStateFlow()

    private val _selectedResult = MutableStateFlow<AnalysisResult?>(null)
    val selectedResult: StateFlow<AnalysisResult?> = _selectedResult.asStateFlow()

    private val _ocrState = MutableStateFlow<ImageExtractionResult?>(null)
    val ocrState: StateFlow<ImageExtractionResult?> = _ocrState.asStateFlow()

    private val _isOcrLoading = MutableStateFlow(false)
    val isOcrLoading: StateFlow<Boolean> = _isOcrLoading.asStateFlow()

    private val _installedApps = MutableStateFlow<List<ApkInspectionMetadata>>(emptyList())
    val installedApps: StateFlow<List<ApkInspectionMetadata>> = _installedApps.asStateFlow()

    private val _apkError = MutableStateFlow<String?>(null)
    val apkError: StateFlow<String?> = _apkError.asStateFlow()

    private var activeAnalysisJob: Job? = null

    init {
        viewModelScope.launch {
            val prefs = preferences.value
            repository.pruneExpiredRecords(prefs.dataRetentionDays)
        }
    }

    fun runAnalysis(
        contentType: AnalysisType?,
        primaryInput: String,
        secondaryInput: String = "",
        headersInput: String = "",
        extractedOcrText: String = "",
        apkMetadata: ApkInspectionMetadata? = null,
        onComplete: (AnalysisResult) -> Unit
    ) {
        activeAnalysisJob?.cancel()
        activeAnalysisJob = viewModelScope.launch {
            _analysisState.value = AnalysisUiState.Loading
            try {
                val currentPrefs = preferences.value
                val request = AnalysisInputRequest(
                    contentType = contentType,
                    primaryInput = primaryInput,
                    secondaryInput = secondaryInput,
                    headersInput = headersInput,
                    extractedOcrText = extractedOcrText,
                    packageNameOrApkInfo = apkMetadata,
                    aiConsentGranted = currentPrefs.externalAiConsentGranted,
                    localOnlyMode = currentPrefs.localOnlyProcessing,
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
                        context = context,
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
        viewModelScope.launch {
            val found = repository.getAnalysisById(analysisId)
            if (found != null) {
                _selectedResult.value = found
            }
        }
    }

    fun setResultForView(result: AnalysisResult) {
        _selectedResult.value = result
    }

    fun toggleSaveResult(result: AnalysisResult) {
        viewModelScope.launch {
            val newSaved = !result.isSaved
            val updated = result.copy(isSaved = newSaved)
            repository.saveAnalysisResult(updated)
            repository.updateSavedFlag(result.analysisId, newSaved)
            _selectedResult.value = updated
        }
    }

    fun extractImageOcrAndQr(uri: Uri) {
        viewModelScope.launch {
            _isOcrLoading.value = true
            _ocrState.value = OcrAndImageHelper.extractFromImageUri(context, uri)
            _isOcrLoading.value = false
        }
    }

    fun clearOcrState() {
        _ocrState.value?.previewBitmap?.recycle()
        _ocrState.value = null
    }

    fun loadVisibleInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = ApkAnalyzer.listVisibleLauncherApps(context)
        }
    }

    fun inspectApkFileUri(uri: Uri, onInspected: (AnalysisResult) -> Unit) {
        viewModelScope.launch {
            _apkError.value = null
            _analysisState.value = AnalysisUiState.Loading
            val result = ApkAnalyzer.inspectApkUri(context, uri)
            result.onSuccess { meta ->
                runAnalysis(
                    contentType = AnalysisType.APPLICATION_APK,
                    primaryInput = meta.packageName,
                    apkMetadata = meta,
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
        viewModelScope.launch { repository.deleteAnalysisById(id) }
    }

    fun deleteActivities(ids: List<String>) {
        viewModelScope.launch { repository.deleteAnalysesByIds(ids) }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearAnalysisHistory() }
    }

    fun saveTrustedContact(contact: TrustedContact) {
        viewModelScope.launch { repository.saveTrustedContact(contact) }
    }

    fun deleteTrustedContact(id: Long) {
        viewModelScope.launch { repository.deleteTrustedContact(id) }
    }

    fun toggleChecklistItem(checklistId: String, itemId: String, checked: Boolean) {
        viewModelScope.launch { repository.setChecklistItem(checklistId, itemId, checked) }
    }

    fun completeOnboarding(language: AppLanguage, themeMode: ThemeMode, notificationsEnabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.completeOnboarding(language, themeMode, notificationsEnabled)
            if (notificationsEnabled) {
                LrNotificationHelper.scheduleSafetyReminder(context, true)
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { prefsRepo.setLanguage(language) }
    }

    fun setLocalOnlyProcessing(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setLocalOnlyProcessing(enabled) }
    }

    fun grantAiConsentAndEnable(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAiAssistedAnalysis(enabled = enabled, consentGranted = enabled)
            repository.recordConsent("EXTERNAL_GEMINI_AI", enabled)
        }
    }

    fun setExternalReputationChecks(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setExternalReputationChecks(enabled) }
    }

    fun setSaveAnalysisHistory(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSaveAnalysisHistory(enabled) }
    }

    fun setRedactSensitiveInfo(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setRedactSensitiveInfo(enabled) }
    }

    fun setDataRetentionDays(days: Int) {
        viewModelScope.launch {
            prefsRepo.setDataRetentionDays(days)
            repository.pruneExpiredRecords(days)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setNotificationsEnabled(enabled)
            if (!enabled) LrNotificationHelper.scheduleSafetyReminder(context, false)
        }
    }

    fun setSafetyRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setSafetyRemindersEnabled(enabled)
            LrNotificationHelper.scheduleSafetyReminder(context, enabled)
        }
    }

    fun setAnalysisNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAnalysisNotificationsEnabled(enabled) }
    }

    fun deleteAllLocalData() {
        viewModelScope.launch {
            repository.deleteAllLocalData()
            prefsRepo.resetAllPreferences()
        }
    }
}
