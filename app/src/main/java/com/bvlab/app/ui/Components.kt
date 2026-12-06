package com.bvlab.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Espace fine insécable (avant « : », « ? », « % »…), espace insécable (nombre + unité). */
const val NNBSP = ' '
const val NBSP = ' '

/** En-tête d'écran : titre, contenu optionnel à côté (pastille), actions à droite, retour à gauche. */
@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    badge: @Composable (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 8.dp else 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(BvIcons.Back, "Retour", tint = Bv.Text) }
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Bv.Text)
        if (badge != null) { Spacer(Modifier.width(10.dp)); badge() }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/**
 * En-tête principal : onglets « Lunettes | Montre » (remplace le titre « BV Lab ») + réglages à droite.
 * Chaque onglet porte un point d'état (turquoise = connecté).
 */
@Composable
fun DeviceHeader(watch: Boolean, glassesOn: Boolean, watchOn: Boolean, onPick: (Boolean) -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Bv.Surface).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DeviceTab("Lunettes", BvIcons.Glasses, !watch, glassesOn, Modifier.weight(1f)) { onPick(false) }
            DeviceTab("Montre", BvIcons.Watch, watch, watchOn, Modifier.weight(1f)) { onPick(true) }
        }
        IconButton(onClick = onSettings) { Icon(BvIcons.Gear, "Réglages", tint = Bv.Muted) }
    }
}

@Composable
private fun DeviceTab(label: String, icon: ImageVector, selected: Boolean, connected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) Bv.TealSoft else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .heightIn(min = 44.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = if (selected) Bv.Teal else Bv.Muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) Bv.Text else Bv.Muted)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (connected) Bv.Teal else Bv.Off))
    }
}

/** Carte arrondie (fond « Surface »), cliquable si `onClick`. */
@Composable
fun BvCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Bv.Surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Carte de lignes séparées par un filet (listes de réglages). */
@Composable
fun RowsCard(vararg rows: (@Composable () -> Unit)?, modifier: Modifier = Modifier) {
    val list = rows.filterNotNull()
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Bv.Surface)) {
        list.forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = Bv.Surface2, thickness = 1.dp, modifier = Modifier.padding(start = 64.dp))
            r()
        }
    }
}

/** Titre de groupe (petites capitales grises). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp, fontWeight = FontWeight.SemiBold), color = Bv.Muted,
    )
}

/** Pastille carrée arrondie contenant une icône (repère visuel des lignes et cartes). */
@Composable
fun IconBadge(icon: ImageVector, tint: Color = Bv.Teal, bg: Color = Bv.TealSoft, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** Ligne de liste : icône, titre, sous-titre, élément de fin ; cliquable si `onClick`. */
@Composable
fun ListRow(
    title: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    iconTint: Color = Bv.Teal,
    iconBg: Color = Bv.TealSoft,
    titleColor: Color = Bv.Text,
    onClick: (() -> Unit)? = null,
    role: Role? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = role, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) IconBadge(icon, iconTint, iconBg, 40.dp) else Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = titleColor)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        }
        trailing?.invoke(this)
    }
}

/** Ligne avec interrupteur : toute la ligne est cliquable (cible large). */
@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, icon: ImageVector? = null, subtitle: String? = null, enabled: Boolean = true) {
    ListRow(title, icon, subtitle, onClick = if (enabled) ({ onChange(!checked) }) else null, role = Role.Switch) {
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Bv.Teal, checkedThumbColor = Bv.Bg,
                uncheckedTrackColor = Bv.Surface2, uncheckedThumbColor = Bv.Muted, uncheckedBorderColor = Bv.Off,
            ),
        )
    }
}

@Composable
fun ChevronEnd() = Icon(BvIcons.Chevron, null, tint = Bv.Muted, modifier = Modifier.size(18.dp))

/** Valeur grise en fin de ligne (+ chevron si cliquable). */
@Composable
fun RowScope.EndValue(text: String, chevron: Boolean = false, color: Color = Bv.Muted) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 150.dp))
    if (chevron) ChevronEnd()
}

/** Pastille d'état : point coloré + texte. */
@Composable
fun StatusPill(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier.clip(CircleShape).background(bg).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 32.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(fg))
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp))
    }
}

/** Petite étiquette (ex. « Bêta »). */
@Composable
fun Tag(text: String, fg: Color = Bv.Amber, bg: Color = Bv.AmberSoft) {
    Text(
        text, color = fg, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

/** Bouton principal turquoise, avec icône. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    Button(
        onClick, modifier.heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Bv.Teal, contentColor = Bv.Bg, disabledContainerColor = Bv.Surface2, disabledContentColor = Bv.Muted),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Bouton secondaire (contour turquoise). */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (enabled) Bv.Teal else Bv.Off),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Bv.Teal),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Encadré d'avertissement (ambre). */
@Composable
fun WarningNote(text: String, modifier: Modifier = Modifier, boxed: Boolean = false) {
    Row(
        modifier.fillMaxWidth().then(if (boxed) Modifier.clip(RoundedCornerShape(14.dp)).background(Bv.AmberSoft).padding(12.dp) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(BvIcons.Warning, null, tint = Bv.Amber, modifier = Modifier.size(18.dp))
        Text(text, color = Bv.Amber, style = MaterialTheme.typography.bodySmall)
    }
}

/** Boîte de confirmation (actions sensibles). */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, icon: ImageVector? = null) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Bv.Surface,
        icon = icon?.let { { Icon(it, null, tint = Bv.Amber) } },
        title = { Text(title) }, text = { Text(text, color = Bv.Muted) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm, color = Bv.Teal) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Bv.Muted) } },
    )
}

/** Petit rond d'icône (boutons de capture). */
@Composable
fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit, size: Dp = 64.dp, enabled: Boolean = true, bg: Color = Bv.Surface) {
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape, color = bg, contentColor = Bv.Text,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(size * 0.4f)) }
    }
}
