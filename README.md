# BV Lab — appli Android libre pour les lunettes Blackview BV200 (plateforme HeyCyan)

> 🤖 **Projet développé avec l'IA.** Le code, la documentation et l'analyse du protocole ont été
> écrits en grande partie par une IA (**Claude**, d'Anthropic, via Claude Code), sous la
> direction et avec les tests d'un humain. Relisez le code avant de l'utiliser : il peut contenir
> des erreurs.

Appli Android **open source** pour gérer les lunettes connectées Blackview BV200 sans l'appli
officielle HeyCyan : connexion Bluetooth, photo / vidéo, transfert direct vers la Galerie, live
caméra (dans l'appli ou vers OBS), boutons et assistant vocal.

**État actuel : version de test.** Testée sur de vraies lunettes (Pixel 8 Pro, Android 16) :
connexion, commandes, synchro Galerie et live fonctionnent. L'interface est encore une interface
de test (boutons bruts + journal) ; une vraie interface est prévue.

> Le protocole a été retrouvé en analysant l'APK officiel (`com.glasssutdio.wear`), dans un but
> d'interopérabilité. Aucun code de l'appli officielle n'est inclus dans ce dépôt.

**Objectif** : une appli complète de gestion des lunettes — transfert automatique des médias,
live, choix du mode vidéo, choix de l'IA du bouton assistant (Claude / ChatGPT / Gemini / Google
Assistant), aide-mémoire des boutons personnalisable… Chacun peut la compiler ou l'adapter à son
usage (l'auteur, par exemple, s'en sert pour filmer ses parties de pêche).

> ⚠️ Projet personnel **non officiel**, sans lien avec Blackview ni HeyCyan. Les noms de marques
> appartiennent à leurs propriétaires.

## Et ensuite ?

- Interface définitive, fonctionnement en arrière-plan, transfert automatique, assistant IA au choix.
- **Montre Blackview R60** (appli iowoFit) : une suite est envisagée pour l'intégrer à la même appli
  (fréquence cardiaque mesurée régulièrement, affichable sur la montre, dans les lunettes ou en
  incrustation sur un live). Rien n'est commencé.

## Télécharger l'APK

Les APK prêts à installer sont publiés dans les
[**Releases**](https://github.com/sharin974/bv200-glasses-android-ai-dev/releases).

> ⚠️ **À vos risques et périls.** Logiciel expérimental, fourni « tel quel », **sans aucune
> garantie** (voir [LICENSE](LICENSE), GPL-3.0, articles 15 et 16). Il pilote du matériel (caméra,
> Wi-Fi, batterie) par un protocole non officiel : l'auteur ne peut être tenu responsable d'un
> dysfonctionnement, d'une perte de données, d'une surchauffe ou de tout dommage aux lunettes ou
> au téléphone. Le live et le Wi-Fi chauffent et vident vite la batterie des lunettes
> (~5 %/min mesurés) : arrêtez-les après usage. N'installez que des APK venant de la page Releases
> de ce dépôt.

Installation : télécharger `app-release.apk` sur le téléphone, l'ouvrir et autoriser
« l'installation d'applis inconnues » pour le navigateur ou le gestionnaire de fichiers.
Android 10 minimum.

## Compiler

**Recommandé : Android Studio** → *Open* → dossier `BVLab` → attendre la synchro Gradle → ▶ Run
(téléphone en débogage USB).

**VS Code / ligne de commande** (JDK 17+ et Android SDK installés ; créer `local.properties`
avec `sdk.dir=C:/Users/<vous>/AppData/Local/Android/Sdk` si `ANDROID_HOME` n'est pas défini) :

```bash
./gradlew assembleDebug   # APK : app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug    # installe sur le téléphone branché (Windows : gradlew.bat …)
```

Les APK compilés ne sont pas versionnés (voir `.gitignore`). La build `release` n'est signée que si
un fichier `keystore.properties` (non versionné) décrit une clé de signature ; sinon utilisez la
build debug.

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
