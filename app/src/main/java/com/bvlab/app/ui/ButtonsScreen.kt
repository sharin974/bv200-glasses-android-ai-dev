package com.bvlab.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class Gesture(val gesture: String, val action: String, val icon: ImageVector)

@Composable
fun ButtonsScreen(go: (Screen) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Boutons et gestes", actions = { IconButton(onClick = { go(Screen.Settings) }) { Icon(BvIcons.Gear, "Réglages", tint = Bv.Muted) } })
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Tout est sur la branche droite des lunettes$NNBSP: deux boutons et un pavé tactile.", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
            GestureGroup("Bouton du haut", BvIcons.Power, listOf(
                Gesture("Appui court", "Assistant IA (question vocale)", BvIcons.Sparkle),
                Gesture("Appui court en appel", "Décrocher / raccrocher", BvIcons.Headset),
                Gesture("Appui long 2${NBSP}s", "Enregistrement audio", BvIcons.Mic),
                Gesture("Appui long 5${NBSP}s", "Éteindre", BvIcons.Power),
            ))
            GestureGroup("Bouton du bas", BvIcons.Camera, listOf(
                Gesture("Appui court", "Photo", BvIcons.Camera),
                Gesture("Double appui", "Photo + IA", BvIcons.Sparkle),
                Gesture("Appui long 3${NBSP}s", "Démarrer une vidéo", BvIcons.Live),
                Gesture("Appui court en vidéo", "Arrêter la vidéo", BvIcons.Close),
            ))
            GestureGroup("Pavé tactile", BvIcons.Touch, listOf(
                Gesture("Double tape", "Lecture / pause", BvIcons.Play),
                Gesture("Triple tape", "Piste suivante", BvIcons.Chevron),
                Gesture("Appui long 3${NBSP}s", "Piste précédente", BvIcons.Back),
                Gesture("Glisser vers l’avant", "Volume +", BvIcons.Speaker),
                Gesture("Glisser vers l’arrière", "Volume −", BvIcons.Speaker),
            ))
            GestureGroup("Voyant (en charge)", BvIcons.Bolt, listOf(
                Gesture("Rouge fixe", "En charge", BvIcons.Bolt),
                Gesture("Bleu", "Chargées", BvIcons.Check),
            ))
            WarningNote("Ne maintenez pas un bouton 10${NBSP}s$NNBSP: réinitialisation (haut) ou oubli des appairages (bas).", boxed = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(BvIcons.Info, null, tint = Bv.Muted, modifier = Modifier.size(16.dp))
                Text("Bientôt$NNBSP: choisir l’action de certains gestes.", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun GestureGroup(title: String, icon: ImageVector, items: List<Gesture>) {
    BvCard(padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Column {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconBadge(icon, size = 32.dp)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            items.forEachIndexed { i, g ->
                if (i > 0) HorizontalDivider(color = Bv.Surface2, modifier = Modifier.padding(start = 16.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.gesture, style = MaterialTheme.typography.bodySmall, color = Bv.Muted, modifier = Modifier.width(132.dp))
                    Icon(g.icon, null, tint = Bv.Teal, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(g.action, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
