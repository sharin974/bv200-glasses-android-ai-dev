package com.bvlab.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bvlab.app.AppState
import com.bvlab.app.Glasses
import com.bvlab.app.GlassesBle
import com.bvlab.app.Log
import com.bvlab.app.MediaSync
import com.bvlab.app.Proto

/** Ancienne interface de test : état brut, commandes hexa, Wi-Fi, journal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Outils de test", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Section("État brut") {
                Info("Bluetooth", AppState.bleState)
                Info("Lunettes", AppState.deviceName?.let { "$it (${AppState.deviceAddress})" } ?: "—")
                Info("Wi-Fi", AppState.wifiState)
                Info("IP lunettes", AppState.glassIp ?: "—")
                Info("Médias (dernier évt)", AppState.lastMedia)
                Info("Synchro", AppState.syncStatus)
            }
            Section("Commandes") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { Proto.READ_SETTINGS.forEach { Glasses.cmd(it) } }) { Text("Lire réglages vidéo") }
                    OutlinedButton(onClick = { Glasses.fetchAiPhoto() }) { Text("Récupérer photo IA") }
                    OutlinedButton(onClick = { GlassesBle.send(Proto.CMD_TIME, Proto.timePayload()) }) { Text("Mettre à l’heure") }
                    OutlinedButton(onClick = { GlassesBle.send(Proto.CMD_CAPS, byteArrayOf(1, 0)) }) { Text("Capacités") }
                    OutlinedButton(onClick = { GlassesBle.send(Proto.CMD_BATTERY, byteArrayOf(0, 0)) }) { Text("Batterie") }
                    OutlinedButton(onClick = { Glasses.disconnectWifi() }) { Text("Couper Wi-Fi") }
                    OutlinedButton(onClick = { MediaSync.resetHistory(ctx) }) { Text("Oublier l’historique de transfert") }
                }
            }
            Section("Commande personnalisée (hexa)") {
                var cmdHex by remember { mutableStateOf("41") }
                var payloadHex by remember { mutableStateOf("01 02") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(cmdHex, { cmdHex = it }, label = { Text("cmd") }, modifier = Modifier.weight(0.3f), singleLine = true)
                    OutlinedTextField(payloadHex, { payloadHex = it }, label = { Text("contenu") }, modifier = Modifier.weight(0.7f), singleLine = true)
                }
                PrimaryButton("Envoyer", {
                    try { GlassesBle.send(cmdHex.trim().toInt(16), Proto.parseHex(payloadHex).takeIf { it.isNotEmpty() }) }
                    catch (e: Exception) { Log.d("Hexa invalide : ${e.message}") }
                })
            }
            Section("Journal") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("BVLab", Log.lines.reversed().joinToString("\n")))
                    }) { Text("Copier tout") }
                    OutlinedButton(onClick = { Log.lines.clear() }) { Text("Effacer") }
                }
                SelectionContainer {
                    Column { for (l in Log.lines.take(250)) Text(l, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Bv.Muted) }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    BvCard { Text(title, style = MaterialTheme.typography.titleMedium); content() }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text("$label$NNBSP: ", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}
