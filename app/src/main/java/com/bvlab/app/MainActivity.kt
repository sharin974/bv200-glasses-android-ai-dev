package com.bvlab.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.bvlab.app.ui.BvApp
import com.bvlab.app.ui.BvTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Barres système sombres, contenu bord à bord (obligatoire avec targetSdk 35)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(0xFF0B1830.toInt()),
        )
        super.onCreate(savedInstanceState)
        Glasses.init(applicationContext)
        handle(intent)
        setContent { BvTheme { BvApp() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: android.content.Intent?) {
        if (i?.getBooleanExtra(EXTRA_WATCH, false) == true) { AppState.openWatch = true; i.removeExtra(EXTRA_WATCH) }
    }

    override fun onResume() {
        super.onResume()
        // Service + notification : si la notification a été balayée (possible depuis Android 14), elle revient
        // dès qu'on rouvre l'appli.
        val btOk = android.os.Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (btOk && Settings.lastDevice(this) != null) GlassesService.start(this)
    }

    companion object { const val EXTRA_WATCH = "watch" }
}
