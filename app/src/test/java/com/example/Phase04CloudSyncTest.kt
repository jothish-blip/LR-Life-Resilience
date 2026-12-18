package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthUserSummary
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.data.model.CloudIncidentReport
import com.example.data.model.CloudOperationState
import com.example.data.model.CloudSyncMetadataResolver
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.domain.analysis.MessageAnalyzer
import com.example.domain.model.SyncStatus
import com.example.features.activity.ActivityScreen
import com.example.features.analyze.AnalysisResultScreen
import com.example.features.common.LrMainViewModel
import com.example.features.common.PersonalizedOnboardingDraft
import com.example.features.onboarding.PersonalizedOnboardingScreen
import com.example.features.reporting.CybercrimeReportingScreen
import com.example.ui.theme.LrTheme
import com.example.ui.theme.ThemeMode
import com.google.firebase.firestore.FieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class Phase04CloudSyncTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `CloudSyncStatusBanner priority resolver escalates severe failures over syncing or offline`() {
        assertEquals(
            CloudSyncStatusBanner.PERMISSION_DENIED,
            CloudSyncMetadataResolver.combineBanners(
                listOf(
                    CloudSyncStatusBanner.SYNCED,
                    CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY,
                    CloudSyncStatusBanner.PERMISSION_DENIED,
                    CloudSyncStatusBanner.RETRY_REQUIRED
                )
            )
        )
        assertEquals(
            CloudSyncStatusBanner.RETRY_REQUIRED,
            CloudSyncMetadataResolver.combineBanners(
                listOf(CloudSyncStatusBanner.SYNCED, CloudSyncStatusBanner.RETRY_REQUIRED, CloudSyncStatusBanner.SYNCING)
            )
        )
        assertEquals(CloudSyncStatusBanner.SYNCED, CloudSyncMetadataResolver.combineBanners(emptyList()))
        assertEquals("Retry sync", CloudSyncStatusBanner.RETRY_REQUIRED.toUserFacingLabel())
        assertEquals("Permission check", CloudSyncStatusBanner.PERMISSION_DENIED.toUserFacingLabel())
    }

    @Test
    fun `profile details and avatar clear maps convert blank optionals to FieldValue delete`() {
        val updateMap = CloudUserProfile.toProfileDetailsUpdateMap(
            firstName = "Asha",
            lastName = "Rao",
            age = 29,
            country = "India",
            stateOrRegion = "Telangana",
            cityOrTown = "   ",
            profession = "Educator",
            discoverySource = "",
            preferredLanguage = AppLanguage.TELUGU
        )
        assertEquals("Asha", updateMap["firstName"])
        assertEquals(29, updateMap["age"])
        assertEquals(true, updateMap["ageEligible"])
        assertEquals("te", updateMap["preferredLanguage"])
        assertEquals(FieldValue.delete(), updateMap["cityOrTown"])
        assertEquals(FieldValue.delete(), updateMap["discoverySource"])
        assertTrue(updateMap.containsKey("updatedAt"))

        val clearMap = CloudUserProfile.toClearAvatarUpdateMap()
        assertEquals(FieldValue.delete(), clearMap["photoStoragePath"])
        assertEquals(FieldValue.delete(), clearMap["photoDownloadUrl"])
        assertTrue(clearMap.containsKey("updatedAt"))
    }

    @Test
    fun `CloudIncidentReport toUpdateMap redacts secrets and deletes blank referenceNumber`() {
        val updateMap = CloudIncidentReport.toUpdateMap(
            title = "Updated fraud report",
            category = "Financial / UPI Fraud",
            rawNotes = "Caller demanded OTP 654321 and PIN 4455 from +91 9876543210",
            referenceNumber = "  "
        )
        assertEquals("Updated fraud report", updateMap["title"])
        assertEquals(FieldValue.delete(), updateMap["referenceNumber"])
        assertEquals("DRAFT", updateMap["status"])
        assertFalse(updateMap["sanitizedSummary"].toString().contains("654321"))
        assertFalse(updateMap["sanitizedSummary"].toString().contains("9876543210"))
    }

    @Test
    fun `PersonalizedOnboardingDraft defaults analysis history saving to opt-out false`() {
        val draft = PersonalizedOnboardingDraft(
            firstName = "Asha",
            lastName = "Rao",
            age = 28,
            ageEligible = true,
            country = "India",
            stateOrRegion = "Telangana",
            cityOrTown = "",
            preferredLanguage = AppLanguage.ENGLISH,
            profession = "Educator",
            discoverySource = "",
            privacyAcknowledged = true,
            aiConsentGranted = false
        )
        assertFalse(draft.saveAnalysisHistory)
    }

    @Test
    fun `LrMainViewModel initializes Phase 04 sync, pagination, report, and operation state cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LrMainViewModel(app)

        assertEquals(CloudOperationState.Idle, vm.cloudOperationState.value)
        assertFalse(vm.savedOnlyFilter.value)
        assertFalse(vm.hasMoreAnalyses.value)
        assertFalse(vm.isLoadingMoreAnalyses.value)
        assertNull(vm.analysesLoadError.value)
        assertTrue(vm.cloudReports.value.isEmpty())
        assertEquals(CloudSyncStatusBanner.SYNCED, vm.syncBanner.value)
    }

    @Test
    fun `onboarding step 5 analysis history switch defaults off and captures opt-in choice`() {
        var captured: PersonalizedOnboardingDraft? = null
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                PersonalizedOnboardingScreen(
                    user = AuthUserSummary(uid = "uid-p04-1", email = "user@example.com"),
                    initialLanguage = AppLanguage.ENGLISH,
                    isSaving = false,
                    errorMessage = null,
                    onLanguagePreview = {},
                    onSignOut = {},
                    onComplete = { captured = it }
                )
            }
        }

        // Advance steps 1 -> 5
        composeRule.onNodeWithTag("onboarding_first_name_input").performScrollTo().performTextInput("Asha")
        composeRule.onNodeWithTag("onboarding_last_name_input").performScrollTo().performTextInput("Rao")
        composeRule.onNodeWithTag("onboarding_age_input").performScrollTo().performTextInput("30")
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()

        composeRule.onNodeWithTag("onboarding_state_input").performScrollTo().performTextInput("Karnataka")
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()

        composeRule.onNodeWithTag("onboarding_profession_input").performScrollTo().performTextInput("Educator")
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()

        // Step 4 skip discovery source
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()

        // Step 5: save history switch defaults OFF
        composeRule.onNodeWithTag("onboarding_save_history_switch").performScrollTo().assertIsOff()
        composeRule.onNodeWithTag("onboarding_save_history_switch").performClick()
        composeRule.onNodeWithTag("onboarding_save_history_switch").assertIsOn()
        composeRule.onNodeWithTag("onboarding_privacy_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsEnabled().performClick()

        // Step 6 review shows opted-in summary & completes
        composeRule.onNodeWithText("Opted in (sanitized)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()

        assertNotNull(captured)
        assertTrue(captured?.saveAnalysisHistory == true)
    }

    @Test
    fun `ActivityScreen supports saved-only filter, retry sync badge, operation banner, and pagination controls`() {
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        val record = MessageAnalyzer.analyze("Urgent KYC blocked", isOffline = true).copy(
            analysisId = "rec-1",
            syncStatus = SyncStatus.RETRY_REQUIRED,
            isSaved = true
        )
        var toggledSaved: Boolean? = null
        var loadedMore = false
        var dismissed = false

        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                ActivityScreen(
                    strings = strings,
                    records = listOf(record),
                    historyEnabled = true,
                    onOpenResult = {},
                    onDeleteRecord = {},
                    onDeleteRecords = {},
                    onClearAll = {},
                    onAnalyzeNow = {},
                    savedOnlyFilter = false,
                    hasMoreRecords = true,
                    isLoadingMore = false,
                    loadMoreError = null,
                    onToggleSavedOnly = { toggledSaved = it },
                    onLoadMore = { loadedMore = true },
                    onRetryLoadMore = {},
                    operationBanner = "Could not delete analysis item.",
                    onDismissOperationBanner = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("activity_operation_banner").assertIsDisplayed().performClick()
        assertTrue(dismissed)

        composeRule.onNodeWithTag("activity_saved_only_chip").performClick()
        assertEquals(true, toggledSaved)

        composeRule.onNodeWithText("Retry required").assertIsDisplayed()
        composeRule.onNodeWithTag("activity_load_more_button").performScrollTo().performClick()
        assertTrue(loadedMore)
    }

    @Test
    fun `AnalysisResultScreen displays cloud save retry banner and sync status pill`() {
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        val record = MessageAnalyzer.analyze("Suspicious UPI request", isOffline = true).copy(
            syncStatus = SyncStatus.RETRY_REQUIRED
        )
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.DARK) {
                AnalysisResultScreen(
                    result = record,
                    strings = strings,
                    language = AppLanguage.ENGLISH,
                    aiBanner = null,
                    trustedContacts = emptyList(),
                    onBack = {},
                    onToggleSave = {},
                    onAnalyzeAnother = {},
                    onReportActivity = {},
                    cloudSaveError = "Offline or slow network: cloud sync will retry when reconnected."
                )
            }
        }

        composeRule.onNodeWithTag("result_cloud_save_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("result_sync_status_badge").assertIsDisplayed()
        composeRule.onNodeWithText("Retry cloud save").assertIsDisplayed()
    }

    @Test
    fun `CybercrimeReportingScreen lists saved drafts, loads edit mode, and invokes delete`() {
        val draft = CloudIncidentReport(
            id = "rep-101",
            title = "Fake Bank SMS",
            category = "Financial / UPI Fraud",
            sanitizedSummary = "Received fake KYC link asking for PIN [REDACTED]."
        )
        var savedExistingId: String? = "UNSET"
        var deletedId: String? = null

        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                CybercrimeReportingScreen(
                    initialSummary = null,
                    onBack = {},
                    canSaveDraft = true,
                    savedDrafts = listOf(draft),
                    onSaveReportDraft = { _, _, _, existingId, onDone ->
                        savedExistingId = existingId
                        onDone(Result.success(existingId ?: "rep-new"))
                    },
                    onDeleteReportDraft = { id, onDone ->
                        deletedId = id
                        onDone(Result.success(Unit))
                    }
                )
            }
        }

        composeRule.onNodeWithTag("reporting_saved_draft_rep-101").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reporting_edit_draft_rep-101").performScrollTo().performClick()
        composeRule.onNodeWithTag("reporting_save_draft_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("rep-101", savedExistingId)

        composeRule.onNodeWithTag("reporting_delete_draft_rep-101").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("rep-101", deletedId)
    }
}
