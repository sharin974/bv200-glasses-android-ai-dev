package com.bvlab.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Icônes au trait (24 × 24, épaisseur 1,8), même style que la maquette. Les tracés préfixés par
 * « F: » sont remplis. Teintées par `Icon(tint = …)`.
 */
object BvIcons {
    private fun c(cx: Float, cy: Float, r: Float) = "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"
    private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r},${y}h${w - 2 * r}a$r,$r 0 0 1 $r,${r}v${h - 2 * r}a$r,$r 0 0 1 ${-r},${r}h${-(w - 2 * r)}a$r,$r 0 0 1 ${-r},${-r}v${-(h - 2 * r)}a$r,$r 0 0 1 $r,${-r}z"

    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (p in paths) {
                if (p.startsWith("F:")) addPath(addPathNodes(p.substring(2)), fill = SolidColor(Color.Black))
                else addPath(
                    addPathNodes(p), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Home by lazy { icon("home", "M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z") }
    val Gallery by lazy { icon("gallery", rr(3f, 4f, 18f, 16f, 2f), c(9f, 10f, 2f), "M21 16l-5-5-9 9") }
    val Live by lazy { icon("live", rr(3f, 6f, 13f, 12f, 2f), "M16 10l5-3v10l-5-3") }
    val Sparkle by lazy { icon("sparkle", "M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8z", "M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z") }
    val Glasses by lazy { icon("glasses", c(6.5f, 14f, 3.5f), c(17.5f, 14f, 3.5f), "M10 14h4", "M3 14L4.5 8M21 14l-1.5-6") }
    val Gear by lazy {
        icon("gear", c(12f, 12f, 3f), "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z")
    }
    val Back by lazy { icon("back", "M15 6l-6 6 6 6") }
    val Chevron by lazy { icon("chevron", "M9 6l6 6-6 6") }
    val Camera by lazy { icon("camera", "M4 8h3l2-3h6l2 3h3v11H4z", c(12f, 13f, 3.5f)) }
    val Mic by lazy { icon("mic", rr(9f, 3f, 6f, 11f, 3f), "M5 11a7 7 0 0 0 14 0M12 18v3") }
    val Speaker by lazy { icon("speaker", "M4 9h4l5-4v14l-5-4H4z", "M16.5 8.5a5 5 0 0 1 0 7") }
    val Link by lazy { icon("link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1", "M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1") }
    val Copy by lazy { icon("copy", rr(8f, 8f, 12f, 12f, 2f), "M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3") }
    val Close by lazy { icon("close", "M6 6l12 12M18 6L6 18") }
    val Bolt by lazy { icon("bolt", "M13 2L4 14h7l-1 8 9-12h-7z") }
    val Battery by lazy { icon("battery", rr(2f, 7f, 18f, 10f, 2f), "M22 11v2") }
    val Warning by lazy { icon("warning", "M12 3l10 18H2z", "M12 10v5M12 18v.01") }
    val Bluetooth by lazy { icon("bluetooth", "M7 7l10 10-5 5V2l5 5L7 17") }
    val Bell by lazy { icon("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4z", "M10 21h4") }
    val Refresh by lazy { icon("refresh", "M20 11a8 8 0 0 0-14.9-3M4 4v4h4M4 13a8 8 0 0 0 14.9 3M20 20v-4h-4") }
    val Download by lazy { icon("download", "M12 4v11M7 10l5 5 5-5M5 20h14") }
    val Check by lazy { icon("check", "M5 12l5 5 9-10") }
    val Play by lazy { icon("play", "F:M8 5v14l11-7z") }
    val Headset by lazy { icon("headset", "M4 15v-3a8 8 0 0 1 16 0v3", rr(3f, 14f, 4f, 6f, 1.5f), rr(17f, 14f, 4f, 6f, 1.5f)) }
    val Key by lazy { icon("key", c(8f, 15f, 4f), "M11 12l9-9M17 6l3 3M15 8l2 2") }
    val External by lazy { icon("external", "M14 4h6v6M20 4l-9 9", "M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5") }
    val Clock by lazy { icon("clock", c(12f, 12f, 9f), "M12 7v5l3 2") }
    val Info by lazy { icon("info", c(12f, 12f, 9f), "M12 11v5M12 8v.01") }
    val Power by lazy { icon("power", "M12 3v9", "M6.3 6.3a8 8 0 1 0 11.4 0") }
    val Code by lazy { icon("code", "M8 8l-4 4 4 4M16 8l4 4-4 4M14 5l-4 14") }
    val Terminal by lazy { icon("terminal", rr(3f, 4f, 18f, 16f, 2f), "M7 9l3 3-3 3M13 15h4") }
    val Wave by lazy { icon("wave", "M4 10v4M8 7v10M12 4v16M16 7v10M20 10v4") }
    val Shield by lazy { icon("shield", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z", "M9 12l2 2 4-4") }
    val Touch by lazy { icon("touch", "M9 11V5a1.5 1.5 0 0 1 3 0v6M12 10V4a1.5 1.5 0 0 1 3 0v7M15 10.5a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1-6 6h-1a6 6 0 0 1-5-2.7L3.5 15a1.5 1.5 0 0 1 2.5-1.6L9 16") }
    val Server by lazy { icon("server", rr(3f, 4f, 18f, 7f, 2f), rr(3f, 13f, 18f, 7f, 2f), "M7 7.5h.01M7 16.5h.01") }
    val Logout by lazy { icon("logout", "M15 4h4a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-4", "M10 16l-4-4 4-4M6 12h10") }
    val Timer by lazy { icon("timer", c(12f, 13f, 8f), "M12 9v4l2 2M9 2h6") }
    val Search by lazy { icon("search", c(11f, 11f, 7f), "M20 20l-4-4") }
    val Folder by lazy { icon("folder", "M3 6a1 1 0 0 1 1-1h5l2 2h9a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z") }
    val Stack by lazy { icon("stack", "M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5") }
    val Upload by lazy { icon("upload", "M12 20V9M7 14l5-5 5 5M5 4h14") }
    val Heart by lazy { icon("heart", "M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z") }
    val Watch by lazy { icon("watch", "M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2zM9 6l1-3h4l1 3M9 18l1 3h4l1-3M12 10v2l1.5 1") }
    val Thermo by lazy { icon("thermo", "M10 14V5a2 2 0 0 1 4 0v9a4 4 0 1 1-4 0z") }
}
