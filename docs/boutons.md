# Boutons et gestes — Blackview BV200

Source : manuel utilisateur officiel (« Smart Glasses — User Manual »), complété par les tests.
Tout est sur la **branche droite** : deux boutons physiques (haut / bas) et un pavé tactile.

La colonne « Trame BLE » est à remplir pendant les tests : faire le geste, puis noter la ligne
`←` qui apparaît dans le journal de BV Lab (ou « rien » si aucune trame n'arrive).

## Bouton physique du HAUT

| Geste | Fonction (manuel) | Trame BLE observée |
|---|---|---|
| Appui court | **Assistant IA** (« AI Large Model ») | |
| Appui court pendant un appel | Décrocher / raccrocher | |
| Appui court pendant une vidéo / un enregistrement | Arrêter | |
| Appui long 2 s (lunettes éteintes) | Allumer | |
| Appui long 2 s (hors appel / lecture) | **Enregistrement audio** (fichiers `.opus`) | |
| Appui long 2 s pendant un appel entrant | Refuser l'appel | |
| Appui long 5 s | Éteindre (auto après 3 min sans connexion) | |
| Appui long 10 s | Réinitialisation d'usine | |
| Appui long 16 s | Redémarrage forcé | |

## Bouton physique du BAS

| Geste | Fonction (manuel) | Trame BLE observée |
|---|---|---|
| Appui court | **Photo** | `73 01 …` (compteurs médias) ✅ |
| Double appui court | **Reconnaissance d'image IA** (photo + IA) | |
| Appui long 3 s (hors appel / lecture) | **Démarrer une vidéo** | `73 01 …` à la fin ✅ |
| Appui court pendant une vidéo | Arrêter la vidéo | |
| Appui court pendant un appel | Décrocher / raccrocher | |
| Appui long 10 s | Effacer les appairages | |

## Pavé tactile (droite)

| Geste | Fonction (manuel) | Trame BLE observée |
|---|---|---|
| Double tape | Lecture / pause | |
| Triple tape | Piste suivante | |
| Appui long 3 s | Piste précédente | |
| Glisser vers l'avant | Volume + | |
| Glisser vers l'arrière | Volume − | |

> Les gestes « musique » passent probablement par le Bluetooth **classique** (AVRCP, comme un
> casque) et non par le BLE : ils peuvent ne rien afficher dans le journal. Si c'est le cas, l'appli
> pourra les capter via une `MediaSession` Android.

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
