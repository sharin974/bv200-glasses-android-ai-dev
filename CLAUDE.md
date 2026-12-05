# Contexte projet — BV Lab

Appli Android (Kotlin + Jetpack Compose) pour piloter les lunettes connectées **Blackview BV200**
sans l'appli officielle HeyCyan (`com.glasssutdio.wear`). Le protocole a été retrouvé en
décompilant l'APK officiel ; il n'est **pas encore validé** sur les vraies lunettes.

Utilisateur : francophone, basé à La Réunion. Réponds en français.

## Objectif final
Une **appli générique de gestion des lunettes BV200**, utilisable par tout possesseur (dépôt public,
APK publiés dans les Releases GitHub avec avertissement « à vos risques et périls »). La pêche est
l'usage perso de l'utilisateur : en faire un mode / des options, pas le cœur du design.
- photos/vidéos envoyées automatiquement dans la Galerie (sans ouvrir l'appli) ;
- live feed caméra (dans l'appli + relais RTSP vers OBS via `adb forward` ou réseau local) ;
- choix du mode vidéo (ex. préférer un 720p propre et large à un 1200p recadré) ;
- choix de l'IA déclenchée par le bouton assistant (Claude / ChatGPT / Gemini via API avec photo,
  ou Google Assistant) ; réponse lue dans les haut-parleurs des lunettes ;
- page aide-mémoire des boutons/gestes, personnalisable ;
- options « usage long » (perso pêche) : gros bouton REC (écran verrouillé/notification), bips,
  durée longue, transfert auto au retour/en charge, stabilisation (FFmpeg vidstab), GPS sur les prises ;
- plus tard (perso) : relais live via le NUC de l'utilisateur (clé Wi-Fi USB + bleak + MediaMTX)
  avec un bouton dans son panel admin d'overlays vMix.

## Publication
- Signature release : clé `C:/Users/shari/.android/bvlab-release.jks`, identifiants dans
  `keystore.properties` (racine, **non versionné**). Ne jamais committer ni l'un ni l'autre.
- `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk` → `gh release create`
  (pré-release tant que c'est une version de test). Incrémenter `versionCode` à chaque release.
- APK officiel / décompilation : dossier `_ref/` (non versionné, ne jamais publier).

## Résultats des tests réels (2026-12-05, Pixel 8 Pro)
- BLE OK (MTU 517). Photo/vidéo depuis l'appli OK.
- Synchro OK : `media.config` liste les nouveaux fichiers (`.jpg`, `.mp4`, `.opus`), ~2,8 Mo/s.
  Le hotspot met ~20 s à apparaître après `02 01 04 02`.
- Réponse à l'ouverture Wi-Fi (`02 01 04 xx` / `02 01 14 xx`) : `02 01 <sous-cmd> 01` | long. SSID u16 |
  long. mdp u16 | SSID | mdp (→ `Proto.wifiCredentials`). Stop live → réponse `02 01 15 FF 14`.
- Notif `73 05` : payload[1] = **batterie %**, payload[2] = en charge.
- Notif `73 0B` : toutes les ~3 s tant que le Wi-Fi/live est actif, valeur qui monte (43→92) :
  température ? À surveiller : la batterie a chuté de ~5 %/min en live.
- Mise à l'heure **validée** : cmd `0x40`, 16 octets = AA MM JJ hh mm ss en **BCD** (heure locale + 1 s),
  langue (zh 0, en 1, fr 4 ?, de 5), code fuseau `((décalage_h + 24) % 24) × 2 + 1` (Réunion = 09), `01`,
  7 × `00`. Accusé `40 | 00`. Envoyée en premier à la connexion (`Proto.timePayload`, `Glasses.onConnected`).
- Séquence de connexion (appli officielle) : `0x40` heure → `0x47 01 00` capacités → (auth `0x72` si
  demandée, pas le cas du BV200) → `0x43 00 00` versions → `0x42 00 00` batterie → `0x51 01` volumes.
- `0x42 00 00` = **batterie** (réponse [0]=%, [1]=en charge), pas une synchro.
- `0x43` versions : firmware `A02BV_1.00.33_260511`, matériel `A02BV_V1.0`, Wi-Fi `WIFIA02BV_1.00.29`.
- `0x47` capacités : `01 20 01 00…` → **pas** de choix de résolution, ni HDR, ni orientation, pas d'auth.
  Les lectures `01 08 xx` reviennent donc vides : le mode vidéo (1600×1200 30 i/s) n'est **pas réglable**.
- Réglages vidéo `0x41` : `01 02` → `01 02 <orientation> <durée max s u16> <N> <N × u16 s>` (15/30/60/180/
  540/720 s) ; écrire `02 02 <orientation> <s u16 LE>`. `01 06` → durée max audio (1800 s) ;
  écrire `02 06 <orientation> <s u16>`. ≥ 9 min : l'appli officielle prévient d'une chauffe.
- Photo IA (double appui bas, notif `73 02`) : cmd `0xFD`, demander le morceau N avec `01 <N u16 LE>`,
  réponse `?? | total u16 | index u16 | JPEG` ; morceaux mis bout à bout (`Glasses.fetchAiPhoto`).
  L'appli officielle l'envoie ensuite à son serveur IA (SSE) avec « Dis-moi ce que tu vois ».
- Stabilisation (appli officielle, EIS Allwinner `libaweis_jni.so`, propriétaire + licence) : faite sur le
  téléphone après téléchargement, réglage `openEis`. Version gyro : les lunettes collent après le MP4 un
  fichier gyro + un fichier PTS et une table de fin `…Thisadir` (8 derniers octets) ; calibration via
  cmd `0x53`, licence via `0x55`. Sinon recadrage 80 % par l'image. **BV200 : capacité `useGyro` absente
  (0x47 payload[4] bit 4 = 0) et MP4 sans `Thisadir`** → pas de données gyro, l'appli officielle ne doit
  pas stabiliser ces fichiers. Pour BV Lab : stabilisation par l'image (FFmpeg vidstab) + export 720p.
- **Éteindre le Wi-Fi des lunettes : `0x41 02 01 09`** (envoyé par l'appli officielle en fin de synchro ;
  validé : les notifs `73 0B` s'arrêtent). Sans ça le Wi-Fi reste allumé, chauffe et vide la batterie.
- Notif `73 01` = médias **pas encore transférés** (remis à 0 après synchro) ; ~1 min après la fin d'une
  synchro les lunettes envoient `73 09 FF 02` puis `73 01` à 0 → ne déclencher le transfert auto que si > 0.
- `media.config` vide : les lunettes ferment la connexion (« unexpected end of stream ») = 0 fichier.
- Port des lunettes : **rien en BLE**, mais en Bluetooth classique (AVRCP) les lunettes envoient `KEYCODE_MEDIA_PLAY`
  quand on les met et `KEYCODE_MEDIA_PAUSE` quand on les retire (comme des écouteurs ; test 2026-12-05, quelques
  PLAY parasites < 1 s après un PAUSE). Inutilisable pour couper / rallumer l'audio : le signal passe par la liaison
  audio elle-même, et le double tape envoie aussi PLAY. → tuile réglages rapides `AudioTileService` + bouton de la
  notification + option « couper en charge » (validés). Détection de port gérée
  par le firmware seul : cmd `0x46` lire `01 00` → `01 <1=activée>`, écrire `02 01` / `02 00` (activée par
  défaut sur le BV200). Pas de commande d'extinction trouvée ; redémarrage `0x41 02 01 0E`, **retour usine
  `02 01 0A` (ne pas exposer)**.
- **Bluetooth classique (appels/musique) des lunettes : cmd `0x49`** — lire `01 00` → `01 <1 allumé/2 éteint>
  <1 connecté/2 non>` ; couper `02 02` (validé : Android voit BR/EDR déconnecté, BLE reste) ; rallumer
  `02 01`, puis le téléphone doit reconnecter : `connect()` caché A2DP accepté, HFP refusé
  (SecurityException) mais revient tout seul ; + `fetchUuidsWithSdp()` (`ClassicAudio.kt`). Validé < 5 s.
  Option « couper l'audio quand en charge » (rangées) → les appels restent sur le téléphone.
- Photo IA validée : vignette **384×288** (~15 Ko, 15 morceaux, 1,7 s).
- Voix bouton IA : cmd `0x59` = paquets Opus 16 kHz mono 20 ms (voir docs/boutons.md).
- Live : serveur « AW RTSP Streaming » (live555), H.264 Main **1600×1200 30 i/s** + AAC 8 kHz mono.
  Le SDP n'a ni `sprop-parameter-sets` ni `config` AAC → Media3 refusait le flux (écran noir).
  Correctif dans `RtspProxy` : sondage SPS/PPS dans le flux + injection dans le SDP, audio retiré
  pour le lecteur intégré. FFmpeg/OBS lisent le flux brut sans souci (`rtsp_transport=tcp`).

## Montre R60 (kit MoYoung, docs/montre-r60.md) — test réel 2026-12-05
- Déjà appairée au téléphone → n'émet plus de signal de recherche : `Watch.startScan` liste aussi les appareils appairés.
- Fabricant `2A29` = « MOYOUNG-V2 » (réponse `5A` idem), MTU 517. Pas d'appairage `0x77` nécessaire.
- Mise à l'heure `31` + fuseau `BB` acceptés ; `2F` → `01` (FC à la journée 5 min) ; batterie 58 % (`2A19`).
- Mesure `6D 00` : FC en direct sur `2A37` toutes les 2 s (84-88), puis résultat `6D 57` (87 bpm) après ~50 s,
  la montre arrête seule. iowoFit doit être arrêtée (force-stop) pendant l'utilisation.
- Historique FC du jour `35 ii` validé (la montre envoie seule les pages suivantes). Pas sur `FEE1` validés.
- Messages : 240 octets max, types 0-15/17/31/45/128 ; cadran 410×502 + vignette 240×294 en RGB565 brut
  (`FaceLayout.kt`, `FaceImage.kt`, `Watch.sendFace`). Relais des notifications : `WatchNotify.kt` (applis au choix).

Étape actuelle : **appli de test** (ce dépôt) pour valider le protocole et récupérer des
journaux (carte des boutons, modes vidéo, live, synchro, filmer en charge, chauffe).

## Protocole (issu de la décompilation)
- Service BLE `de5bf728-d711-4e47-af26-65e3012a5dc7`, écriture `…72a…`, notifications `…729…`.
  Second service type UART `6e40fff0-…` (TX `6e400003`, RX `6e400002`), rôle inconnu.
- Trame : `BC` | cmd | longueur u16 LE | CRC16-MODBUS (poly 0xA001, init 0xFFFF) u16 LE | contenu.
  Sans contenu : longueur 0, CRC `FF FF`. MTU demandé 247.
- Cmd `0x41` (contenus) : photo `02 01 01`, vidéo `02 01 02`, Wi-Fi P2P `02 01 04 01`,
  Wi-Fi hotspot `02 01 04 02`, live P2P `02 01 14 01`, live hotspot `02 01 14 02`,
  stop live `02 01 15 01`. Lecture réglages vidéo (écran officiel) : `01 02`, `01 06`,
  `01 08 01`, `01 08 02`, `01 08 04`, `01 08 07` ; HDR `02 08 07 01/02`.
  Réponse 0x41 : payload[1]=type, [2]=sous-cmd, [3]=code, [4]=état.
- Cmd `0x42` contenu `00 00` envoyé par l'appli officielle (sync ?).
- Notifications `0x73` (payload[0] = sous-type) : `01` compteurs médias (photos u16, vidéos u16,
  audios u16, type u8) = « nouveau média » ; `05` charge (payload[2]==1) ; `08` IP des lunettes
  (4 octets) ; `09` erreur ; `0B` événement.
- Hotspot : SSID `<nomBLE>_<MAC BLE sans ":">` (nom tronqué à 20, suffixe 4 derniers MAC retiré
  s'il est déjà présent), mot de passe codé en dur `123456789`. Connexion via WifiNetworkSpecifier.
- Médias : `http://<ip>/files/media.config` (liste, une entrée par ligne) puis
  `http://<ip>/files/<nom>`. Variante type 2 : `http://<ip>:80/storage/sd0/C/DCIM/1/vf_list.txt`.
- Live : `rtsp://<ip>:8554/ch0`, RTSP sur TCP (l'appli officielle utilise libVLC `--rtsp-tcp`).
- Les résolutions vidéo disponibles sont envoyées par les lunettes (listes horizontal/vertical,
  avec fps). Capteur Sony IMX219 (4:3) : pas de vraie 4K, max ~1200p30.
- Stabilisation faite côté téléphone dans l'appli officielle (paquet `stabilization`).

## Code
- `Protocol.kt` : trames, CRC, décodage, SSID. `GlassesBle.kt` : scan/connexion/file GATT.
- `GlassesWifi.kt` : hotspot. `MediaSync.kt` : téléchargement → MediaStore (`Pictures/BV200`,
  `Movies/BV200`). `RtspProxy.kt` : relais RTSP :8554 (réécrit les URL, copie le binaire `$`).
- `Assistant.kt` : assistant IA (voix 0x59 → texte → IA → synthèse vocale vers les lunettes ; photo IA seule après 3 s
  avec « Dis-moi ce que tu vois », ou jointe à une question posée < 15 s après). `VoiceAudio.kt` : Opus → PCM 16 kHz
  (MediaCodec), WAV, reconnaissance vocale Android sur ce son (EXTRA_AUDIO_SOURCE, Android 13+). `AiClients.kt` : Claude
  (SDK Java `anthropic-java`, `claude-opus-5-5`, effort bas, repli serveur), OpenAI (+ Whisper), Gemini (audio direct),
  Ollama `/api/chat` (bêta, non testé). Google Assistant : lancé par intent (besoin « afficher par-dessus » appli fermée).
- `Glasses.kt` : enchaînements (synchro, live). `MainActivity.kt` : UI de test + journal.
- minSdk 29, targetSdk 35, AGP 8.7.3, Kotlin 2.0.21, Gradle 8.9, Media3 1.5.1.
- Compile avec `./gradlew assembleDebug` (wrapper Gradle 8.9 inclus, JDK 21 OK). APK non versionnés.
- Dépôt public : https://github.com/sharin974/bv200-glasses-android-ai-dev (GPL-3.0).
