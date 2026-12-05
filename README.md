# BV Lab — appli de test pour lunettes Blackview BV200 (plateforme HeyCyan)

> 🤖 **Projet développé avec l'IA.** Le code, la documentation et l'analyse du protocole ont été
> écrits en grande partie par une IA (**Claude**, d'Anthropic, via Claude Code), sous la
> direction et avec les tests d'un humain. Relisez le code avant de l'utiliser : il peut contenir
> des erreurs : il compile, mais n'a **pas encore été testé sur de vraies lunettes**.

Appli Android de **test** pour valider le protocole des lunettes sans passer par HeyCyan :
connexion Bluetooth, commandes (photo, vidéo), synchro directe vers la Galerie, live feed RTSP
relayé par le téléphone (lecteur intégré + OBS via ADB ou réseau local).

> Le protocole a été retrouvé en analysant l'APK officiel (`com.glasssutdio.wear`), dans un but
> d'interopérabilité. Aucun code de l'appli officielle n'est inclus dans ce dépôt.
> Rien n'est encore validé sur de vraies lunettes : le journal de l'appli sert à ça.

**Objectif à terme** : une appli « lunettes » pour la pêche (filmer les combats à la canne) —
transfert automatique vers la Galerie, live vers OBS, choix du mode vidéo, assistant IA, etc.

> ⚠️ Projet personnel **non officiel**, sans lien avec Blackview ni HeyCyan. Les noms de marques
> appartiennent à leurs propriétaires. Utilisation à vos risques.

## Compiler

**Recommandé : Android Studio** → *Open* → dossier `BVLab` → attendre la synchro Gradle → ▶ Run
(téléphone en débogage USB).

**VS Code / ligne de commande** (JDK 17+ et Android SDK installés ; créer `local.properties`
avec `sdk.dir=C:/Users/<vous>/AppData/Local/Android/Sdk` si `ANDROID_HOME` n'est pas défini) :

```bash
./gradlew assembleDebug   # APK : app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug    # installe sur le téléphone branché (Windows : gradlew.bat …)
```

Les APK compilés ne sont pas versionnés (voir `.gitignore`).

## Utilisation

1. **Scanner** → choisir les lunettes (👓). Attendre « Prêt » dans l'état.
2. **Commandes** : Photo / Vidéo. Toutes les trames apparaissent dans le journal
   (`→` envoyé, `←` reçu).
3. **Synchroniser** : allume le hotspot des lunettes, s'y connecte (popup Android à accepter la
   première fois), télécharge les nouveaux fichiers dans `Pictures/BV200` et `Movies/BV200`.
4. **Démarrer le live** : hotspot + relais RTSP sur le port 8554 du téléphone.

### Live dans OBS

- USB : `adb forward tcp:8554 tcp:8554` puis Source média → décocher « fichier local » →
  `rtsp://127.0.0.1:8554/ch0`, options FFmpeg : `rtsp_transport=tcp`
- Réseau local : `rtsp://<ip-du-téléphone>:8554/ch0` (affichée dans l'appli)

## Checklist de tests

- [ ] Connexion BLE + « Prêt »
- [ ] Photo / vidéo déclenchées depuis l'appli
- [ ] Carte des boutons : chaque geste des lunettes → noter la trame `←` dans [docs/boutons.md](docs/boutons.md)
- [ ] Notification « MÉDIAS » reçue après une photo prise au bouton
- [ ] Synchro → fichiers dans la Galerie + débit (Mo/s) dans le journal
- [ ] « Lire réglages vidéo » → copier le journal (pour décoder les modes 720p/1080p/1200p)
- [ ] Live dans l'appli, puis dans OBS (latence ?)
- [ ] Live **pendant la charge**
- [ ] Chauffe après 20–30 min de live

Bouton **Copier tout** dans le journal → coller le résultat pour analyse.

## Protocole (résumé)

| Élément | Valeur |
|---|---|
| Service | `de5bf728-d711-4e47-af26-65e3012a5dc7` |
| Écriture | `de5bf72a-…` |
| Notifications | `de5bf729-…` |
| Trame | `BC` · cmd · longueur u16 LE · CRC16-MODBUS u16 LE · contenu |
| Photo / vidéo | `41` + `02 01 01` / `02 01 02` |
| Wi-Fi P2P / hotspot | `41` + `02 01 04 01` / `02 01 04 02` |
| Live hotspot / stop | `41` + `02 01 14 02` / `02 01 15 01` |
| Notif. médias / IP / charge | `73` sous-type `01` / `08` / `05` |
| Hotspot | SSID `<nom>_<MAC>`, mot de passe `123456789` |
| Médias | `http://<ip>/files/media.config`, `http://<ip>/files/<nom>` |
| Live | `rtsp://<ip>:8554/ch0` (TCP) |

## Développement assisté par IA

Ce dépôt est un projet expérimental construit en binôme humain + IA :

- **IA** : Claude (Anthropic), via [Claude Code](https://claude.com/claude-code) — écriture du
  code Kotlin/Compose, analyse du protocole, documentation.
- **Humain** : définition des besoins, tests sur le matériel, validation.

Les commits rédigés avec l'IA portent la mention `Co-Authored-By: Claude`. Le fichier
[CLAUDE.md](CLAUDE.md) contient le contexte donné à l'IA pour travailler sur le projet.

## Licence

[GPL-3.0](LICENSE) — vous pouvez utiliser, modifier et redistribuer ce code, à condition que les
versions redistribuées restent sous la même licence et que leur code source soit fourni.
