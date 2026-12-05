# Boutons et gestes — Blackview BV200

Source : manuel utilisateur officiel (« Smart Glasses — User Manual »), complété par les tests.
Tout est sur la **branche droite** : deux boutons physiques (haut / bas) et un pavé tactile.

La colonne « Trame BLE » est à remplir pendant les tests : faire le geste, puis noter la ligne
`←` qui apparaît dans le journal de BV Lab (ou « rien » si aucune trame n'arrive).

## Bouton physique du HAUT

| Geste | Fonction (manuel) | Trame BLE observée |
|---|---|---|
| Appui court | **Assistant IA** (« AI Large Model ») | `73 03 01` → **flux audio micro** `0x59` (~6 s, Opus ?) → `73 0A 01` ✅ |
| Appui court pendant un appel | Décrocher / raccrocher | |
| Appui court pendant une vidéo / un enregistrement | Arrêter | `73 01` (compteur +1) ✅ |
| Appui long 2 s (lunettes éteintes) | Allumer | |
| Appui long 2 s (hors appel / lecture) | **Enregistrement audio** (fichiers `.opus`) | `73 0B` toutes les 3 s pendant l'enregistrement ; à l'arrêt `73 01` (audios +1) ✅ |
| Appui long 2 s pendant un appel entrant | Refuser l'appel | |
| Appui long 5 s | Éteindre (auto après 3 min sans connexion) | |
| Appui long 10 s | Réinitialisation d'usine | |
| Appui long 16 s | Redémarrage forcé | |

## Bouton physique du BAS

| Geste | Fonction (manuel) | Trame BLE observée |
|---|---|---|
| Appui court | **Photo** | `73 01 02 00 …` (photos +1) ✅ |
| Double appui court | **Reconnaissance d'image IA** (photo + IA) | `73 02 00 0F 02 00` (une seule trame, pas de photo comptée) — à confirmer |
| Appui long 3 s (hors appel / lecture) | **Démarrer une vidéo** | pas de trame de départ ; `73 0B` toutes les 3 s pendant la vidéo ; à l'arrêt `73 01` (vidéos +1) ✅ |
| Appui court pendant une vidéo | Arrêter la vidéo | |
| Appui court pendant un appel | Décrocher / raccrocher | |
| Appui long 10 s | Effacer les appairages | |

## Pavé tactile (droite)

| Geste | Fonction (manuel) | Trame BLE observée |
|---|---|---|
| Double tape | Lecture / pause | aucune en BLE · Bluetooth classique `KEYCODE_MEDIA_PLAY` ✅ |
| Triple tape | Piste suivante | aucune en BLE · `KEYCODE_MEDIA_NEXT` ✅ |
| Appui long 3 s | Piste précédente | aucune en BLE · `KEYCODE_MEDIA_PREVIOUS` ✅ |
| Glisser vers l'avant | Volume + | `73 12 01 00 10 <vol> …` (vol +1, max 16) ✅ |
| Glisser vers l'arrière | Volume − | `73 12 01 00 10 <vol> …` (vol −1) ✅ |

> Confirmé : les gestes « musique » passent par le Bluetooth **classique** (AVRCP, comme un casque) :
> rien dans le journal BLE, mais Android reçoit des touches multimédia (ici Spotify a démarré).
> L'appli pourra les capter via une `MediaSession` Android pour les réaffecter (ex. REC).

## Trames décodées pendant les tests (notification `0x73`, payload[0] = sous-type)

| Sous-type | Exemple | Sens |
|---|---|---|
| `01` | `01 02 00 01 00 01 00 01` | compteurs médias : photos u16, vidéos u16, audios u16, type |
| `02` | `02 00 0F 02 00` | double appui bas (reconnaissance d'image IA) — à confirmer |
| `03` | `03 01` | début de capture voix (bouton IA) |
| `05` | `05 5E 00` | batterie % · en charge |
| `0A` | `0A 01` | fin de capture voix |
| `0B` | `0B 2B` | toutes les ~3 s pendant vidéo / audio / Wi-Fi : température ? |
| `12` | `12 01 00 10 0C 02 00 0F 0F 03 00 10 0A 01` | volumes : 3 × (canal, min, max, valeur) + octet final ; canal 1 = média (0-16) |

Commande `0x59` (40 octets, ~40/s) : flux audio du micro pendant la capture voix. Commence souvent
par `4B 41` / `48` → probablement des paquets **Opus** (SILK 16 kHz). À décoder pour l'assistant IA.

## Voyant (charge magnétique)

| Voyant | Signification |
|---|---|
| Rouge fixe | En charge |
| Bleu | Chargée |

## Pistes pour l'appli finale

- **Double appui en bas** (reconnaissance d'image IA) = le déclencheur idéal pour
  « photo → Claude / ChatGPT / Gemini → réponse lue dans les haut-parleurs ».
- **Appui court en haut** (assistant IA) = assistant vocal (Google Assistant, ou IA au choix).
- **Appui long 3 s en bas** = REC du mode pêche ; à vérifier : durée max d'une vidéo.
