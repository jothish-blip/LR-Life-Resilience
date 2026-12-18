package com.example

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.core.common.LrNotificationHelper
import com.example.core.navigation.LrAppRoot
import com.example.core.security.InputSanitizer
import com.example.core.security.configureAppCheck
import com.example.features.common.LrMainViewModel

class MainActivity : ComponentActivity() {

    private val mainViewModel: LrMainViewModel by viewModels()
    private var sharedTextState by mutableStateOf<String?>(null)
    private var sharedImageUriState by mutableStateOf<Uri?>(null)
    private var notificationDestinationState by mutableStateOf<String?>(null)
    private var notificationAnalysisIdState by mutableStateOf<String?>(null)
    private var notificationUidState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        extractLaunchIntent(intent)

        setContent {
            LrAppRoot(
                viewModel = mainViewModel,
                sharedTextFromIntent = sharedTextState,
                sharedImageUriFromIntent = sharedImageUriState,
                onClearSharedIntent = {
                    sharedTextState = null
                    sharedImageUriState = null
                },
                notificationDestinationFromIntent = notificationDestinationState,
                notificationAnalysisIdFromIntent = notificationAnalysisIdState,
                notificationUidFromIntent = notificationUidState,
                onClearNotificationIntent = {
                    notificationDestinationState = null
                    notificationAnalysisIdState = null
                    notificationUidState = null
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractLaunchIntent(intent)
    }

    private fun extractLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val notifDest = intent.getStringExtra(LrNotificationHelper.EXTRA_NOTIFICATION_DESTINATION)
        if (!notifDest.isNullOrBlank()) {
            notificationDestinationState = notifDest
            notificationAnalysisIdState = intent.getStringExtra(LrNotificationHelper.EXTRA_NOTIFICATION_ANALYSIS_ID)
            notificationUidState = intent.getStringExtra(LrNotificationHelper.EXTRA_NOTIFICATION_UID)
        }
        if (intent.action != Intent.ACTION_SEND) return
        val type = intent.type.orEmpty()
        if (type.startsWith("text/")) {
            val raw = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val sanitized = InputSanitizer.sanitizeInput(raw, InputSanitizer.MAX_TEXT_LENGTH)
            if (sanitized.isNotBlank()) {
                sharedTextState = sanitized
            }
        } else if (type.startsWith("image/")) {
            @Suppress("DEPRECATION")
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri?.scheme == ContentResolver.SCHEME_CONTENT) {
                sharedImageUriState = uri
            }
        }
    }
}
