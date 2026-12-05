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
        setContent { BvTheme { BvApp() } }
    }
}
