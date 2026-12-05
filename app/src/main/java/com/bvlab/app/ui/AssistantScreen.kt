package com.bvlab.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.bvlab.app.AppState
import com.bvlab.app.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private data class Provider(val id: String, val name: String, val sub: String, val keyUrl: String?)

private val providers = listOf(
    Provider("local", "IA locale", "Votre serveur Ollama · rien ne sort de chez vous", null),
    Provider("claude", "Claude", "Anthropic · clé API", "https://console.anthropic.com/settings/keys"),
    Provider("gpt", "ChatGPT", "OpenAI · clé API", "https://platform.openai.com/api-keys"),
    Provider("gemini", "Gemini", "Google · clé API", "https://aistudio.google.com/app/apikey"),
    Provider("ga", "Assistant du téléphone", "Gemini, Home Assistant… · sans clé, voix seule", null),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(Settings.aiProvider(ctx)) }
    val p = providers.first { it.id == selected }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Assistant IA", actions = {
            IconButton(onClick = { go(Screen.Settings) }) { Icon(BvIcons.Gear, "Réglages", tint = Bv.Muted) }
        })
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (selected == "local") WarningNote("Bêta$NNBSP: l’IA locale est branchée mais pas encore testée avec un vrai serveur.", boxed = true)

            SectionLabel("IA utilisée")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (pr in providers) ProviderOption(pr, pr.id == selected) { selected = pr.id; Settings.setAiProvider(ctx, pr.id) }
            }

            when {
                p.id == "local" -> LocalServerCard()
                p.keyUrl != null -> ApiKeyCard(p)
                else -> PhoneAssistantCard()
            }
            if (selected != "ga") {
                ExchangeCard()
                SectionLabel("Réponses")
                AnswerSettings(needsMic = selected == "claude" || selected == "local")
            }

            SectionLabel("Déclencheurs sur les lunettes")
            RowsCard(
                { ListRow("Bouton du haut, appui court", BvIcons.Mic, "Question vocale") },
                { ListRow("Bouton du bas, double appui", BvIcons.Camera, "Photo + question, réponse lue dans les lunettes") },
            )

            SectionLabel("Dernière photo IA")
            BvCard {
                val bmp = AppState.aiPhoto
                if (bmp != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(bmp.asImageBitmap(), "Photo IA", Modifier.width(128.dp).height(96.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Reçue des lunettes", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(AppState.aiPhotoStatus, style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                        }
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(BvIcons.Camera, Bv.Muted, Bv.Surface2)
                    Text("Double appui sur le bouton du bas$NNBSP: la photo (384×288) s’affichera ici.", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                }
            }
            SectionLabel("Diagnostic micro")
            MicDiagnosticCard()
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Enregistre quelques secondes depuis chaque micro pour savoir qui entend quoi (fichiers dans Music/BV200). */
@Composable
private fun MicDiagnosticCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    val results = remember { androidx.compose.runtime.mutableStateListOf<com.bvlab.app.MicTest.Result>() }
    var mic by remember { mutableStateOf(ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val micLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { mic = it }
    fun run(label: String, block: () -> com.bvlab.app.MicTest.Result) {
        busy = label
        scope.launch {
            val r = withContext(Dispatchers.IO) { block() }
            results.add(0, r); busy = null
        }
    }
    BvCard {
        Text("Parlez pendant l’enregistrement (4${NBSP}s), puis réécoutez. Le niveau indique si le micro a entendu quelque chose.",
            style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        if (!mic) PrimaryButton("Autoriser le micro", { micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) }, Modifier.fillMaxWidth(), icon = BvIcons.Mic)
        else {
            SecondaryButton(if (busy == "tel") "Enregistrement… parlez" else "Micro du téléphone", { run("tel") { com.bvlab.app.MicTest.record(ctx, bluetooth = false) } },
                Modifier.fillMaxWidth(), icon = BvIcons.Mic, enabled = busy == null)
            SecondaryButton(if (busy == "bt") "Enregistrement… parlez" else "Micro Bluetooth des lunettes", { run("bt") { com.bvlab.app.MicTest.record(ctx, bluetooth = true) } },
                Modifier.fillMaxWidth(), icon = BvIcons.Headset, enabled = busy == null)
        }
        SecondaryButton("Dernière voix du bouton du haut", { run("ble") { com.bvlab.app.MicTest.lastGlassesVoice(ctx) } },
            Modifier.fillMaxWidth(), icon = BvIcons.Glasses, enabled = busy == null)
        for (r in results.take(4)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bv.Bg).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(r.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                    if (r.error != null) Text(r.error, style = MaterialTheme.typography.bodySmall, color = Bv.Amber)
                    else {
                        Text(r.device, style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
                        val heard = r.peakDb > -35
                        Text("Niveau max ${r.peakDb}${NNBSP}dB · %.1f${NBSP}s · ${if (heard) "son capté" else "quasi silence"}".format(r.seconds),
                            style = MaterialTheme.typography.bodySmall, color = if (heard) Bv.Teal else Bv.Amber)
                    }
                }
                r.uri?.let { u -> IconButton(onClick = { com.bvlab.app.MicTest.play(ctx, u) }) { Icon(BvIcons.Play, "Réécouter", tint = Bv.Teal) } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneAssistantCard() {
    val ctx = LocalContext.current
    var overlay by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) overlay = Settings.canDrawOverlays(ctx) }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }
    BvCard {
        Text("Appui court sur le bouton du haut$NNBSP: l’assistant du téléphone s’ouvre et vous écoute. Aucune clé, mais pas d’analyse de photo.",
            style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        val apps = remember { com.bvlab.app.PhoneAssistants.list(ctx) }
        var chosen by remember {
            mutableStateOf(Settings.phoneAssistant(ctx).takeIf { k -> apps.any { it.key == k } }
                ?: apps.firstOrNull()?.key)
        }
        Text("Appli lancée", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
        if (apps.isEmpty()) Text("Aucune appli assistant trouvée sur ce téléphone.", style = MaterialTheme.typography.bodySmall, color = Bv.Amber)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in apps) {
                val sel = a.key == chosen
                Text(
                    a.label, color = if (sel) Bv.Bg else Bv.Text, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Bv.Teal else Bv.Bg)
                        .clickable { chosen = a.key; Settings.setPhoneAssistant(ctx, a.key) }.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        RowsCard({
            ListRow("Lancer appli fermée", BvIcons.Shield,
                if (overlay) "Autorisé" else "Autorisez « Afficher par-dessus les autres applis »",
                iconTint = if (overlay) Bv.Teal else Bv.Amber, iconBg = if (overlay) Bv.TealSoft else Bv.AmberSoft,
                onClick = if (overlay) null else ({ Settings.requestOverlay(ctx) })) { if (!overlay) EndValue("Autoriser", chevron = true, color = Bv.Teal) }
        })
        SecondaryButton("Essayer maintenant", { com.bvlab.app.Glasses.launchPhoneAssistant() }, Modifier.fillMaxWidth(), icon = BvIcons.Mic)
    }
}

@Composable
private fun ProviderOption(p: Provider, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Bv.Surface)
            .border(BorderStroke(2.dp, if (selected) Bv.Teal else Bv.Surface), RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBadge(
            when (p.id) { "local" -> BvIcons.Server; "ga" -> BvIcons.Mic; else -> BvIcons.Sparkle },
            if (selected) Bv.Teal else Bv.Muted, if (selected) Bv.TealSoft else Bv.Surface2, 36.dp,
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                if (p.id == "local") Tag("Bêta")
            }
            Text(p.sub, style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        }
        if (selected) Icon(BvIcons.Check, "Sélectionné", tint = Bv.Teal, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Bv.Teal, unfocusedBorderColor = Bv.Off, focusedLabelColor = Bv.Teal, unfocusedLabelColor = Bv.Muted,
    cursorColor = Bv.Teal, focusedContainerColor = Bv.Bg, unfocusedContainerColor = Bv.Bg,
)

@Composable
private fun SecretField(label: String, value: String, onChange: (String) -> Unit, placeholder: String = "") {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder, color = Bv.Off) },
        leadingIcon = { Icon(BvIcons.Key, null, tint = Bv.Muted, modifier = Modifier.size(20.dp)) },
        trailingIcon = { IconButton(onClick = { show = !show }) { Text(if (show) "Masquer" else "Voir", color = Bv.Teal, style = MaterialTheme.typography.labelMedium) } },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = RoundedCornerShape(12.dp), colors = fieldColors(),
    )
}

@Composable
private fun ApiKeyCard(p: Provider) {
    val ctx = LocalContext.current
    var key by remember(p.id) { mutableStateOf(Settings.apiKey(ctx, p.id)) }
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Clé API ${p.name}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (key.isNotBlank()) Tag("Enregistrée", Bv.Teal, Bv.TealSoft)
        }
        SecretField("Clé API", key, { key = it; Settings.setApiKey(ctx, p.id, it) }, "Collez votre clé ici")
        ModelField(p.id)
        SecondaryButton("Obtenir une clé sur le site ${p.name}", {
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }, Modifier.fillMaxWidth(), icon = BvIcons.External)
        Text("La clé reste sur ce téléphone et n’est envoyée qu’à ${p.name}. Son usage peut être payant selon votre compte." +
            if (p.id == "claude") " Si Claude refuse une question, un autre modèle Claude prend le relais automatiquement." else "",
            style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
    }
}

@Composable
private fun ModelField(provider: String) {
    val ctx = LocalContext.current
    var model by remember(provider) { mutableStateOf(Settings.model(ctx, provider)) }
    OutlinedTextField(
        model, { model = it; Settings.setModel(ctx, provider, it) }, Modifier.fillMaxWidth(), label = { Text("Modèle") }, singleLine = true,
        leadingIcon = { Icon(BvIcons.Sparkle, null, tint = Bv.Muted, modifier = Modifier.size(20.dp)) },
        supportingText = { Text("Par défaut$NNBSP: ${com.bvlab.app.AiClients.defaultModels[provider]}", color = Bv.Muted) },
        shape = RoundedCornerShape(12.dp), colors = fieldColors(),
    )
}

/** Dernier échange avec l'IA + boutons de test. */
@Composable
private fun ExchangeCard() {
    BvCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Dernier échange", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            AppState.aiStatus?.let { StatusPill(it, Bv.Teal, Bv.TealSoft) }
        }
        val q = AppState.aiQuestion
        if (q == null && AppState.aiError == null) {
            Text("Posez une question avec le bouton du haut, ou testez ici.", style = MaterialTheme.typography.bodySmall, color = Bv.Muted)
        }
        q?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Icon(if (AppState.aiWithPhoto) BvIcons.Camera else BvIcons.Mic, null, tint = Bv.Muted, modifier = Modifier.size(18.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Bv.Muted)
            }
        }
        AppState.aiAnswer?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Icon(BvIcons.Sparkle, null, tint = Bv.Teal, modifier = Modifier.size(18.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
        AppState.aiError?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Icon(BvIcons.Warning, null, tint = Bv.Amber, modifier = Modifier.size(18.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Bv.Amber)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Tester", { com.bvlab.app.Assistant.test() }, Modifier.weight(1f), icon = BvIcons.Play, enabled = !AppState.aiBusy)
            SecondaryButton("Avec la photo", { com.bvlab.app.Assistant.test(withPhoto = true) }, Modifier.weight(1f), icon = BvIcons.Camera,
                enabled = !AppState.aiBusy && AppState.aiPhoto != null)
        }
    }
}

@Composable
private fun AnswerSettings(needsMic: Boolean) {
    val ctx = LocalContext.current
    var speak by remember { mutableStateOf(Settings.speakAnswer(ctx)) }
    var prompt by remember { mutableStateOf(Settings.photoPrompt(ctx)) }
    var mic by remember { mutableStateOf(ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val micLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { mic = it }
    RowsCard(
        { SwitchRow("Lire la réponse à voix haute", speak, { speak = it; Settings.setSpeakAnswer(ctx, it) }, BvIcons.Speaker, "Dans les lunettes si leur audio est connecté") },
        if (needsMic) ({
            ListRow("Reconnaissance vocale", BvIcons.Mic, if (mic) "Autorisée (sur la voix captée par les lunettes)" else "Autorisez le micro pour transcrire vos questions",
                iconTint = if (mic) Bv.Teal else Bv.Amber, iconBg = if (mic) Bv.TealSoft else Bv.AmberSoft,
                onClick = if (mic) null else ({ micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) })) { if (!mic) EndValue("Autoriser", chevron = true, color = Bv.Teal) }
        }) else null,
    )
    OutlinedTextField(
        prompt, { prompt = it; Settings.setPhotoPrompt(ctx, it) }, Modifier.fillMaxWidth(), label = { Text("Question pour une photo seule") },
        leadingIcon = { Icon(BvIcons.Camera, null, tint = Bv.Muted, modifier = Modifier.size(20.dp)) },
        supportingText = { Text("Envoyée si aucune question ne suit le double appui", color = Bv.Muted) },
        shape = RoundedCornerShape(12.dp), colors = fieldColors(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalServerCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(Settings.localUrl(ctx)) }
    var token by remember { mutableStateOf(Settings.localToken(ctx)) }
    var model by remember { mutableStateOf(Settings.localModel(ctx)) }
    var status by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var testing by remember { mutableStateOf(false) }
    BvCard {
        Text("Serveur local (Ollama)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            url, { url = it; Settings.setLocalUrl(ctx, it) }, Modifier.fillMaxWidth(), label = { Text("Adresse du serveur") }, singleLine = true,
            leadingIcon = { Icon(BvIcons.Server, null, tint = Bv.Muted, modifier = Modifier.size(20.dp)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), shape = RoundedCornerShape(12.dp), colors = fieldColors(),
            supportingText = { Text("Ex. http://192.168.1.20:11434 ou https://ia.mondomaine.fr", color = Bv.Muted) },
        )
        SecretField("Jeton d’accès (facultatif)", token, { token = it; Settings.setLocalToken(ctx, it) }, "Si votre proxy en demande un")
        PrimaryButton(if (testing) "Test en cours…" else "Tester la connexion", {
            testing = true; status = null
            scope.launch {
                val r = withContext(Dispatchers.IO) { ollamaModels(url, token) }
                testing = false
                r.onSuccess { models = it; ok = true; status = "Connecté · ${it.size} modèle${if (it.size > 1) "s" else ""}"; if (model.isEmpty() && it.isNotEmpty()) { model = it.first(); Settings.setLocalModel(ctx, model) } }
                    .onFailure { ok = false; status = "Échec$NNBSP: ${it.message ?: it.javaClass.simpleName}" }
            }
        }, Modifier.fillMaxWidth(), icon = BvIcons.Refresh, enabled = !testing && url.isNotBlank())
        status?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (ok) BvIcons.Check else BvIcons.Warning, null, tint = if (ok) Bv.Teal else Bv.Amber, modifier = Modifier.size(18.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (ok) Bv.Teal else Bv.Amber)
            }
        }
        Text("Modèle", style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
        if (models.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in models) {
                val sel = m == model
                Text(
                    m, color = if (sel) Bv.Bg else Bv.Text, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Bv.Teal else Bv.Bg)
                        .clickable { model = m; Settings.setLocalModel(ctx, m) }.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        } else Text(if (model.isNotEmpty()) model else "Testez la connexion pour choisir un modèle.", style = MaterialTheme.typography.bodyMedium)
        Text("Pour les photos, choisissez un modèle « vision » (ex. qwen2.5vl:3b, adapté à une carte de 6${NBSP}Go).",
            style = MaterialTheme.typography.labelMedium, color = Bv.Muted)
    }
}

/** Liste des modèles d'un serveur Ollama (`GET /api/tags`). */
private fun ollamaModels(base: String, token: String): Result<List<String>> = runCatching {
    val c = URL(base.trim().trimEnd('/') + "/api/tags").openConnection() as HttpURLConnection
    c.connectTimeout = 4_000; c.readTimeout = 6_000
    if (token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $token")
    val code = c.responseCode
    if (code != 200) error("HTTP $code")
    val json = org.json.JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    val arr = json.getJSONArray("models")
    (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
}
