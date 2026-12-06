package com.bvlab.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.bvlab.app.GlassesService
import com.bvlab.app.Log
import com.bvlab.app.Settings

enum class Screen(val label: String, val tab: Boolean = true) {
    Home("Accueil"), Gallery("Galerie"), Live("Live"), Assistant("IA"), Buttons("Boutons"),
    Settings("Réglages", false), Dev("Outils de test", false), Connect("Connexion", false),
    Watch("Montre", false),
}

private val tabIcons: Map<Screen, ImageVector>
    get() = mapOf(
        Screen.Home to BvIcons.Home, Screen.Gallery to BvIcons.Gallery, Screen.Live to BvIcons.Live,
        Screen.Assistant to BvIcons.Sparkle, Screen.Buttons to BvIcons.Glasses,
    )

fun requiredPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
    if (Build.VERSION.SDK_INT >= 33) { add(Manifest.permission.NEARBY_WIFI_DEVICES); add(Manifest.permission.POST_NOTIFICATIONS) }
    if (Build.VERSION.SDK_INT <= 32) add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

@Composable
fun BvApp() {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        Log.d("Autorisations : " + res.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "OK" else "REFUSÉ"}" })
        val btOk = Build.VERSION.SDK_INT < 31 || res[Manifest.permission.BLUETOOTH_CONNECT] != false
        if (btOk && Settings.lastDevice(ctx) != null) GlassesService.start(ctx)
    }
    LaunchedEffect(Unit) { permLauncher.launch(requiredPermissions()) }

    var screen by rememberSaveable { mutableStateOf(if (Settings.lastDevice(ctx) == null) Screen.Connect else Screen.Home) }
    var lastTab by rememberSaveable { mutableStateOf(Screen.Home) }
    var watchFrom by rememberSaveable { mutableStateOf(Screen.Home) }
    var settingsFrom by rememberSaveable { mutableStateOf(Screen.Home) }
    fun go(s: Screen) {
        if (s == Screen.Watch && screen != Screen.Watch) watchFrom = if (screen == Screen.Settings) Screen.Settings else Screen.Home
        if (s == Screen.Settings && screen != Screen.Settings && screen != Screen.Dev) settingsFrom = screen
        if (s.tab) lastTab = s; screen = s
    }
    // Notification de la montre : ouvre directement l'onglet Montre
    LaunchedEffect(com.bvlab.app.AppState.openWatch) {
        if (com.bvlab.app.AppState.openWatch) { com.bvlab.app.AppState.openWatch = false; watchFrom = Screen.Home; screen = Screen.Watch }
    }
    BackHandler(enabled = screen != Screen.Home && !(screen == Screen.Connect && Settings.lastDevice(ctx) == null)) {
        screen = when (screen) {
            Screen.Dev -> Screen.Settings; Screen.Watch -> watchFrom
            Screen.Settings -> if (settingsFrom == Screen.Watch) Screen.Watch else lastTab
            else -> if (screen.tab) Screen.Home else lastTab
        }
    }

    Scaffold(
        containerColor = Bv.Bg,
        bottomBar = {
            if (screen.tab) NavigationBar(containerColor = Bv.Night, tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
                for ((s, icon) in tabIcons) {
                    NavigationBarItem(
                        selected = screen == s, onClick = { go(s) },
                        icon = { Icon(icon, null) }, label = { Text(s.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Bv.Teal, selectedTextColor = Bv.Teal, indicatorColor = Bv.TealSoft,
                            unselectedIconColor = Bv.Muted, unselectedTextColor = Bv.Muted,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (screen) {
                Screen.Home -> HomeScreen(::go)
                Screen.Gallery -> GalleryScreen(::go)
                Screen.Live -> LiveScreen(::go)
                Screen.Assistant -> AssistantScreen(::go)
                Screen.Buttons -> ButtonsScreen(::go)
                Screen.Settings -> SettingsScreen(onBack = { screen = if (settingsFrom == Screen.Watch) Screen.Watch else lastTab }, go = ::go)
                Screen.Dev -> DevScreen(onBack = { screen = Screen.Settings })
                Screen.Watch -> WatchScreen(onBack = { screen = watchFrom }, go = ::go)
                Screen.Connect -> ConnectScreen(
                    onDone = { go(Screen.Home) },
                    onBack = if (Settings.lastDevice(ctx) != null) ({ screen = lastTab }) else null,
                    requestPerms = { permLauncher.launch(requiredPermissions()) },
                )
            }
        }
    }
}
