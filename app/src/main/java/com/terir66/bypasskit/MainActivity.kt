package com.terir66.bypasskit

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.terir66.bypasskit.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val vpnPermLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) AppController.onVpnPrepared() else AppController.onVpnPermissionDenied()
    }
    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppController.requestVpnPermission = {
            val intent = VpnService.prepare(this)
            if (intent != null) vpnPermLauncher.launch(intent) else AppController.onVpnPrepared()
        }
        AppController.requestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Exception) {
                }
            }
        }
        AppController.requestNotificationPermission?.invoke()
        setContent {
            val state by AppController.state.collectAsStateWithLifecycle()
            val view = LocalView.current
            LaunchedEffect(state.theme) {
                val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
                val controller = WindowCompat.getInsetsController(window, view)
                val light = state.theme != "dark"
                controller.isAppearanceLightStatusBars = light
                controller.isAppearanceLightNavigationBars = light
            }
            AppRoot()
        }
    }
}
