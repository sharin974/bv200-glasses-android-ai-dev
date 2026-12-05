# Montre Blackview R60 : protocole fréquence cardiaque (kit MoYoung « CRP »)

Retrouvé dans l'appli officielle **iowoFit** (`com.band.iowofit` 1.0.3-6, kit `com.crrepa`).
**Pas encore validé sur la vraie montre.**

## GATT (UUID 16 bits sur la base Bluetooth)

| Rôle | Service | Caractéristique |
|---|---|---|
| Écriture des commandes | `FEEA` | `FEE2` |
| Réponses (notifications) | `FEEA` | `FEE3` |
| Fréquence cardiaque standard (direct) | `180D` | `2A37` (notif) : bpm = octet[1] |
| Batterie | `180F` | `2A19` (lecture / notif) : 1 octet, % |

Notifications activées par l'appli officielle : FEE3, 2A37, FEE7, FEE8, FEE1, 4A02 (service 3802), FEE9.

## Trame

`FE EA | b2 | long. | cmd | contenu` ; longueur = contenu + 5 (en-tête compris), **pas de CRC**.
- b2 = `10` en protocole V1 (morceaux de 20 octets) ; `20 + (long >> 8)` en V2/V3 (MTU 512, morceaux ≤ 244).
- Version : nom du fabricant (`2A29`) ou réponse à `FE EA 10 06 5A 00` → « MOYOUNG-V2 » / « MOYOUNG-V3 », sinon V1.
- Réception : 1re notif commence par `FE EA`, longueur totale = b3 (si b2 = 10) ou `((b2 & 1) << 8) | b3` ; morceaux
  suivants mis bout à bout. Commande = octet 4, contenu à partir de l'octet 5.
- Attente entre commandes dans l'appli officielle : 150 ms (300 ms pour 34-37, 500 ms pour 33).

## Fréquence cardiaque (trames V2/V3 ; en V1 remplacer `20` par `10`)

| Fonction | Envoi | Réponse |
|---|---|---|
| Mesure ponctuelle : début / fin | `FE EA 20 06 6D 00` / `… 6D FF` | valeurs en direct sur 2A37 ; résultat `6D` : contenu[0] = bpm |
| **FC à la journée** : intervalle | `FE EA 20 06 1F NN` (NN = minutes / 5 : 1, 2, 4, 6 = 5, 10, 20, 30 min ; 0 = arrêt) | — |
| FC à la journée : lire le réglage | `FE EA 20 05 2F` | `2F` : contenu[0] = NN |
| Historique du jour (créneaux de 5 min) | `FE EA 20 06 35 ii` (ii 0-3 aujourd'hui, 4-7 hier) | `35` : [ii][bpm × 72] ; créneau k = 00:00 + 5k min |
| Historique par jour | `FE EA 20 08 B6 02 JJ ii` (JJ 0 = aujourd'hui … 6) | même format |
| Minute par minute (24 h) | `FE EA 20 06 36 ii` (ii 0-19) | `36` : [ii][72 octets] |
| FC continue (sport) : début / fin | `FE EA 20 06 68 00` / `… 68 FF` | `68` : contenu[0] = bpm (≥ 2 octets) |

Valeurs < 40 ou > 200 = pas de mesure.

## Connexion

1. Activer les notifications, lire `2A29`, envoyer `FE EA 10 06 5A 00` (version), MTU 512 en V2/V3.
2. Commande d'appairage `0x77` seulement pour certains modèles (indicateur `isBond`) : à tester sans.
3. Mise à l'heure : `FE EA 20 0A 31 T3 T2 T1 T0 08`, T = heure locale lue comme une heure GMT+8, en secondes,
   **gros-boutiste** ; puis fuseau `FE EA 20 0B BB 07 00 o0 o1 o2 o3` (décalage UTC en s, int32 petit-boutiste).
4. Horodatages renvoyés par la montre : uint32 **petit-boutiste**, même convention « heure locale lue en GMT+8 ».

## Idée pour l'affichage sur la montre

La montre n'actualise pas l'écran FC toute seule. Piste : BV Lab envoie `6D 00` (mesure ponctuelle) à intervalle
régulier → la montre affiche un résultat frais, et BV Lab récupère la valeur (2A37 / réponse `6D`). À surveiller :
batterie de la montre, vibration / allumage d'écran à chaque mesure.
