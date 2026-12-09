package com.kkubunge.planlog.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kkubunge.planlog.App
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SharedMapTextPayload(
    val requestId: Long,
    val rawText: String,
    val subject: String = "",
)

class MainActivity : ComponentActivity() {

    private val app: App
        get() = application as App

    private val _sharedText = MutableStateFlow<SharedMapTextPayload?>(null)
    private val _setupDeepLink = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            PlanLogApp(
                repository = app.repository,
                updater = app.updater,
                placeSearchClient = app.placeSearchClient,
                aiTripPlannerClient = app.aiTripPlannerClient,
                sharedTextFlow = _sharedText.asStateFlow(),
                onConsumeSharedText = { _sharedText.value = null },
                setupDeepLinkFlow = _setupDeepLink.asStateFlow(),
                onConsumeSetupDeepLink = { _setupDeepLink.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        app.updater.resumePendingInstallIfPermitted()
        app.repository.triggerAutoSyncIfNeeded()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            val uriStr = intent.data.toString()
            if (uriStr.startsWith("planlog://", ignoreCase = true)) {
                _setupDeepLink.value = uriStr
                return
            }
        }
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            if (text.isNotEmpty() || subject.isNotEmpty()) {
                _sharedText.value = SharedMapTextPayload(
                    requestId = System.currentTimeMillis(),
                    rawText = text.ifEmpty { subject },
                    subject = subject,
                )
            }
        }
    }
}
