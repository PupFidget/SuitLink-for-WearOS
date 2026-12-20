package com.unofficial.mobiglas.wear

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import com.unofficial.mobiglas.wear.ui.MobiGlasWatchApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val scope = rememberCoroutineScope()
            val ambientManager = rememberAmbientModeManager()
            val snapshot by WearTelemetryRepository.liveSnapshot.collectAsState()
            val config by WearTelemetryRepository.configFlow(applicationContext)
                .collectAsState(initial = MobiGlasConfig())

            LaunchedEffect(config.keepScreenOnWhilePlaying, snapshot.isLiveInGame) {
                if (config.keepScreenOnWhilePlaying && snapshot.isLiveInGame) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            CompositionLocalProvider(LocalAmbientModeManager provides ambientManager) {
                MobiGlasWatchApp(
                    snapshot = snapshot,
                    config = config,
                    onUpdateConfig = { transform ->
                        scope.launch {
                            WearTelemetryRepository.updateConfigFromWatch(applicationContext, transform)
                        }
                    },
                )
            }
        }
    }
}
