package com.yotomaker.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import com.yotomaker.app.ui.navigation.YotoNavHost
import com.yotomaker.app.ui.theme.YotoMakerTheme

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer
        get() = (application as YotoMakerApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleShareIntent(intent)
        }
        setContent {
            YotoMakerTheme {
                YotoNavHost(container = appContainer)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        appContainer.nfcReaderController.startReader(this)
    }

    override fun onPause() {
        appContainer.nfcReaderController.stopReader(this)
        super.onPause()
    }

    private fun handleShareIntent(intent: Intent?) {
        intent ?: return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java),
            )
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(
                intent,
                Intent.EXTRA_STREAM,
                Uri::class.java,
            ).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            appContainer.enqueueSharedAudioUris(uris)
        }
    }
}
