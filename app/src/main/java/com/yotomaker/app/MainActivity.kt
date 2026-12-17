package com.yotomaker.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yotomaker.app.ui.navigation.YotoNavHost
import com.yotomaker.app.ui.theme.YotoMakerTheme

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer
        get() = (application as YotoMakerApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YotoMakerTheme {
                YotoNavHost(container = appContainer)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appContainer.nfcReaderController.startReader(this)
    }

    override fun onPause() {
        appContainer.nfcReaderController.stopReader(this)
        super.onPause()
    }
}
