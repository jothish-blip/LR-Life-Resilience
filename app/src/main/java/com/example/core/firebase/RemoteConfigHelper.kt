package com.example.core.firebase

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.domain.analysis.GeminiModelConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "LrRemoteConfig"

data class RemoteConfigSnapshot(
    val cloudSyncEnabled: Boolean = true,
    val aiAssistedFeatureFlag: Boolean = true,
    val primaryGeminiModel: String = GeminiModelConfig.PRIMARY_MODEL_NAME,
    val fallbackGeminiModel: String = GeminiModelConfig.FALLBACK_MODEL_NAME,
    val threatIntelEnabled: Boolean = false,
    val googleAuthEnabled: Boolean = true,
    val emailPasswordAuthEnabled: Boolean = false,
    val microsoftAuthEnabled: Boolean = false,
    val emailLinkAuthEnabled: Boolean = false,
    val phoneOtpLiveSmsEnabled: Boolean = false,
    val profilePhotoUploadEnabled: Boolean = false,
    val cloudFunctionsDeletionEnabled: Boolean = false,
    val maintenanceBanner: String = "",
    val minSupportedVersionCode: Long = 1L,
    val lastFetchActivatedFromServer: Boolean = false
) {
    val isCurrentVersionSupported: Boolean
        get() = BuildConfig.VERSION_CODE.toLong() >= minSupportedVersionCode
}

/**
 * Manages Firebase Remote Config on the zero-cost Spark tier.
 *
 * Security invariants:
 * - Remote Config ONLY controls feature flags, allowlisted no-cost Gemini model names, and non-sensitive maintenance banners.
 * - Remote Config NEVER disables input sanitization, PII redaction, App Check attestation, Firebase UID isolation, or Firestore rules.
 * - Billable Spark-excluded features (profilePhotoUploadEnabled, cloudFunctionsDeletionEnabled, phoneOtpLiveSmsEnabled) default to false.
 */
object RemoteConfigHelper {

    const val KEY_CLOUD_SYNC_ENABLED = "cloud_sync_enabled"
    const val KEY_AI_ASSISTED_ENABLED = "ai_assisted_feature_flag"
    const val KEY_PRIMARY_GEMINI_MODEL = "primary_gemini_model"
    const val KEY_FALLBACK_GEMINI_MODEL = "fallback_gemini_model"
    const val KEY_THREAT_INTEL_ENABLED = "threat_intel_enabled"
    const val KEY_GOOGLE_AUTH_ENABLED = "google_auth_enabled"
    const val KEY_EMAIL_PASSWORD_AUTH_ENABLED = "email_password_auth_enabled"
    const val KEY_MICROSOFT_AUTH_ENABLED = "microsoft_auth_enabled"
    const val KEY_EMAIL_LINK_AUTH_ENABLED = "email_link_auth_enabled"
    const val KEY_PHONE_OTP_LIVE_SMS_ENABLED = "phone_otp_live_sms_enabled"
    const val KEY_PROFILE_PHOTO_UPLOAD_ENABLED = "profile_photo_upload_enabled"
    const val KEY_CLOUD_FUNCTIONS_DELETION_ENABLED = "cloud_functions_deletion_enabled"
    const val KEY_MAINTENANCE_BANNER = "maintenance_banner"
    const val KEY_MIN_SUPPORTED_VERSION_CODE = "min_supported_version_code"

    /**
     * Strictly allowlisted no-cost Gemini Developer API models via Firebase AI Logic.
     * Prevents remote downgrade or redirect to unauthorized/paid Vertex endpoints.
     */
    val ALLOWED_FREE_GEMINI_MODELS = setOf(
        GeminiModelConfig.PRIMARY_MODEL_NAME,
        GeminiModelConfig.FALLBACK_MODEL_NAME
    )

    val DEFAULT_VALUES: Map<String, Any> = mapOf(
        KEY_CLOUD_SYNC_ENABLED to true,
        KEY_AI_ASSISTED_ENABLED to true,
        KEY_PRIMARY_GEMINI_MODEL to GeminiModelConfig.PRIMARY_MODEL_NAME,
        KEY_FALLBACK_GEMINI_MODEL to GeminiModelConfig.FALLBACK_MODEL_NAME,
        KEY_THREAT_INTEL_ENABLED to false,
        KEY_GOOGLE_AUTH_ENABLED to true,
        KEY_EMAIL_PASSWORD_AUTH_ENABLED to false,
        KEY_MICROSOFT_AUTH_ENABLED to false,
        KEY_EMAIL_LINK_AUTH_ENABLED to false,
        KEY_PHONE_OTP_LIVE_SMS_ENABLED to false,
        KEY_PROFILE_PHOTO_UPLOAD_ENABLED to false,
        KEY_CLOUD_FUNCTIONS_DELETION_ENABLED to false,
        KEY_MAINTENANCE_BANNER to "",
        KEY_MIN_SUPPORTED_VERSION_CODE to 1L
    )

    private val _snapshot = MutableStateFlow(RemoteConfigSnapshot())
    val snapshot: StateFlow<RemoteConfigSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var defaultsApplied = false

    fun resetForTest() {
        defaultsApplied = false
        _snapshot.value = RemoteConfigSnapshot()
    }

    suspend fun fetchAndActivateSafe(context: Context): RemoteConfigSnapshot {
        return try {
            FirebaseProvider.ensureInitialized(context)
            val rc = FirebaseRemoteConfig.getInstance()
            if (!defaultsApplied) {
                val intervalSec = if (BuildConfig.DEBUG) 300L else 43_200L
                val settings = remoteConfigSettings {
                    minimumFetchIntervalInSeconds = intervalSec
                }
                rc.setConfigSettingsAsync(settings).awaitResult()
                rc.setDefaultsAsync(DEFAULT_VALUES).awaitResult()
                defaultsApplied = true
            }
            val activated = rc.fetchAndActivate().awaitResult()
            val resolved = resolveSnapshot(
                rawValues = mapOf(
                    KEY_CLOUD_SYNC_ENABLED to rc.getBoolean(KEY_CLOUD_SYNC_ENABLED),
                    KEY_AI_ASSISTED_ENABLED to rc.getBoolean(KEY_AI_ASSISTED_ENABLED),
                    KEY_PRIMARY_GEMINI_MODEL to rc.getString(KEY_PRIMARY_GEMINI_MODEL),
                    KEY_FALLBACK_GEMINI_MODEL to rc.getString(KEY_FALLBACK_GEMINI_MODEL),
                    KEY_THREAT_INTEL_ENABLED to rc.getBoolean(KEY_THREAT_INTEL_ENABLED),
                    KEY_GOOGLE_AUTH_ENABLED to rc.getBoolean(KEY_GOOGLE_AUTH_ENABLED),
                    KEY_EMAIL_PASSWORD_AUTH_ENABLED to rc.getBoolean(KEY_EMAIL_PASSWORD_AUTH_ENABLED),
                    KEY_MICROSOFT_AUTH_ENABLED to rc.getBoolean(KEY_MICROSOFT_AUTH_ENABLED),
                    KEY_EMAIL_LINK_AUTH_ENABLED to rc.getBoolean(KEY_EMAIL_LINK_AUTH_ENABLED),
                    KEY_PHONE_OTP_LIVE_SMS_ENABLED to rc.getBoolean(KEY_PHONE_OTP_LIVE_SMS_ENABLED),
                    KEY_PROFILE_PHOTO_UPLOAD_ENABLED to rc.getBoolean(KEY_PROFILE_PHOTO_UPLOAD_ENABLED),
                    KEY_CLOUD_FUNCTIONS_DELETION_ENABLED to rc.getBoolean(KEY_CLOUD_FUNCTIONS_DELETION_ENABLED),
                    KEY_MAINTENANCE_BANNER to rc.getString(KEY_MAINTENANCE_BANNER),
                    KEY_MIN_SUPPORTED_VERSION_CODE to rc.getLong(KEY_MIN_SUPPORTED_VERSION_CODE)
                ),
                activatedFromServer = activated
            )
            _snapshot.value = resolved
            resolved
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Remote Config fetch skipped (${e.javaClass.simpleName}); using safe defaults.")
            _snapshot.value
        }
    }

    /**
     * Pure deterministic resolver enforcing model allowlists, Spark-safe defaults,
     * and banner sanitization. Security invariants (redaction, App Check, UID isolation)
     * are not configurable via Remote Config and are ignored if injected.
     */
    fun resolveSnapshot(
        rawValues: Map<String, Any?>,
        activatedFromServer: Boolean = false
    ): RemoteConfigSnapshot {
        fun boolOrDefault(key: String, default: Boolean): Boolean =
            (rawValues[key] as? Boolean) ?: default

        fun strOrDefault(key: String, default: String): String =
            (rawValues[key] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: default

        val rawPrimary = strOrDefault(KEY_PRIMARY_GEMINI_MODEL, GeminiModelConfig.PRIMARY_MODEL_NAME)
        val rawFallback = strOrDefault(KEY_FALLBACK_GEMINI_MODEL, GeminiModelConfig.FALLBACK_MODEL_NAME)

        val safePrimary = if (rawPrimary in ALLOWED_FREE_GEMINI_MODELS) {
            rawPrimary
        } else {
            GeminiModelConfig.PRIMARY_MODEL_NAME
        }
        val safeFallback = if (rawFallback in ALLOWED_FREE_GEMINI_MODELS) {
            rawFallback
        } else {
            GeminiModelConfig.FALLBACK_MODEL_NAME
        }

        val banner = (rawValues[KEY_MAINTENANCE_BANNER] as? String)
            ?.trim()
            ?.take(200)
            ?.replace(Regex("[\\u0000-\\u001F]"), " ")
            .orEmpty()

        val minVersion = ((rawValues[KEY_MIN_SUPPORTED_VERSION_CODE] as? Number)?.toLong() ?: 1L)
            .coerceIn(1L, 100_000L)

        return RemoteConfigSnapshot(
            cloudSyncEnabled = boolOrDefault(KEY_CLOUD_SYNC_ENABLED, true),
            aiAssistedFeatureFlag = boolOrDefault(KEY_AI_ASSISTED_ENABLED, true),
            primaryGeminiModel = safePrimary,
            fallbackGeminiModel = safeFallback,
            threatIntelEnabled = boolOrDefault(KEY_THREAT_INTEL_ENABLED, false),
            googleAuthEnabled = boolOrDefault(KEY_GOOGLE_AUTH_ENABLED, true),
            emailPasswordAuthEnabled = boolOrDefault(KEY_EMAIL_PASSWORD_AUTH_ENABLED, false),
            microsoftAuthEnabled = boolOrDefault(KEY_MICROSOFT_AUTH_ENABLED, false),
            emailLinkAuthEnabled = boolOrDefault(KEY_EMAIL_LINK_AUTH_ENABLED, false),
            phoneOtpLiveSmsEnabled = boolOrDefault(KEY_PHONE_OTP_LIVE_SMS_ENABLED, false),
            profilePhotoUploadEnabled = boolOrDefault(KEY_PROFILE_PHOTO_UPLOAD_ENABLED, false),
            cloudFunctionsDeletionEnabled = boolOrDefault(KEY_CLOUD_FUNCTIONS_DELETION_ENABLED, false),
            maintenanceBanner = banner,
            minSupportedVersionCode = minVersion,
            lastFetchActivatedFromServer = activatedFromServer
        )
    }
}
