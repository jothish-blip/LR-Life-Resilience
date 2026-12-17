package com.example.core.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object ProfileRoute

@Serializable
data object AccountSecurityRoute

@Serializable
data object AccountDeletionRoute

@Serializable
data class AnalyzeRoute(
    val initialType: String? = null,
    val initialText: String? = null
)

@Serializable
data object ActivityRoute

@Serializable
data class SafetyRoute(
    val initialSection: String? = null
)

@Serializable
data object SettingsRoute

@Serializable
data class AnalysisResultRoute(
    val analysisId: String
)

@Serializable
data object QrScannerRoute

@Serializable
data object ApkInspectorRoute

@Serializable
data object IdentitySafetyRoute

@Serializable
data class CybercrimeReportRoute(
    val relatedSummary: String? = null
)

@Serializable
data object TrustedContactsRoute

@Serializable
data object AttackLabRoute
