# Montre Blackview R60 : protocole fréquence cardiaque (kit MoYoung « CRP »)

Retrouvé dans l'appli officielle **iowoFit** (`com.band.iowofit` 1.0.3-6, kit `com.crrepa`).
Validé sur la vraie R60 le 2026-12-05 (FC, heure, pas, lecture du cadran et des capacités de messages).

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

## Pas

- `FEE1` (lecture + notif) : pas u24 | distance m u24 | calories kcal u24 (petit-boutiste ; FF FF FF = 0).
  R60 : `888 pas, 737 m, 51 kcal` lus à la connexion.
- Historique : `33 jj` (0 aujourd'hui … 2) → `33 jj` + mêmes champs ; `B6 00 jj` (0-6) → champs de 4 octets.

## Sommeil

- `32` → nuit en cours / dernière (date = aujourd'hui, ou demain après 20 h) ; `33 03` / `33 04` → veille / avant-veille
  (réponse `33 <03|04> …`) ; `B6 01 jj` → par jour.
- Format `32` / `33` : triplets `[état, heure, minute]`, chaque point = début d'une phase qui dure jusqu'au suivant
  (état du dernier ignoré). États : 0 éveillé, 1 léger, 2 profond, 3 paradoxal (REM).
- Format `B6 01 jj` : u16 petit-boutiste, bits 0-3 état, 4-9 heure, 10-15 minute.
- R60 le 2026-12-05 à 23 h : `32` vide, `33 03` → `03 00 00 00` (pas de nuit enregistrée), `B6 01 00` sans réponse.

## Notifications (cmd `0x41`)

| Fonction | Envoi |
|---|---|
| Notification | `41 <type> <UTF-8 « Titre:Message »>` (titre ≤ 64 octets, total ≤ max − 10, « … » si coupé) |
| Appel entrant | `41 00 <nom ou numéro ≤ 38 octets>` ; fin de sonnerie `41 FF` ; appel manqué = type 45 |
| Longueur max | `BB 0B` → `BB 0B lo hi` (R60 : **240**) |
| Types connus | `B9 14 00` → `B9 14 x x <types…>` (R60 : 0-15, 17, 31, 45, 128) |
| « Autres applis » sur la montre | `1C 01` / `1C 00` ; lire `2C` |

Types (firmware ≥ 161 ; code = chiffres du 3e champ de `2A28`, R60 `MOY-89N2-2.0.0` → 200) : 0 appel, 1 SMS, 2 WeChat,
3 QQ, 4 Facebook, 5 Twitter, 6 Instagram, 7 Skype, 8 WhatsApp, 9 Line, 10 Kakao, 11 e-mail, 12 Messenger, 13 Zalo,
14 Telegram, 15 Viber, 17 Gmail, 45 appel manqué, **128 = autre appli** (n'importe laquelle).
Montre → téléphone : `67 op` (0/6/7 lecture-pause, 1 préc., 2 suiv., 3 raccrocher, 4/5 volume), `62` trouver le téléphone.

## Cadran personnalisé

- Lire `39` → 37 octets + 9 : position de l'heure (0 haut, 1 bas) | info au-dessus | info en dessous
  (0 rien, 1 date, 2 sommeil, 3 FC, 4 pas) | couleur RGB565 BE | MD5 du fond (32 chiffres hexa, un par octet ; tout à 0 =
  fond d'origine) | largeur BE16 | largeur vignette | hauteur | hauteur vignette | format (0 LZO, 2 RGB par ligne,
  4 RTK, FE Sifli, FF brut).
- R60 : `00 03 04 FF FF <md5> 01 9A 00 F0 01 F6 01 26 FF` → heure en haut, FC au-dessus, pas en dessous, blanc,
  **410×502**, vignette **240×294**, format **brut** (RGB565 gros-boutiste, fond puis vignette = 552 760 octets).
- Écrire `38` + les 37 octets (MD5 du PNG du fond), puis le fond :
  1. `6E <taille u32 BE>` ;
  2. la montre demande chaque morceau : `6E <index u16 BE>` (éventuellement `BA 01 lo hi` = taille de morceau) ;
  3. réponse : morceau brut de 244 octets écrit sur **FEE6** ;
  4. fin : `6E FF FF <CRC hi lo>` (CRC16 « Nordic », départ 0xFEEA) → `6E 00 00 00 00` si OK, `6E FF FF FF FF` sinon
     (ou pour abandonner, avec le MD5 remis à zéro).
- Choix du cadran affiché : `19 <index>`, lire `29`.
- FC envoyée à la montre : `6F <bpm>` (« FC de l'ECG » dans le kit) ; essai pour mettre à jour l'info FC du cadran,
  qui reste sinon sur la dernière mesure **ponctuelle** (pas les mesures « à la journée »).
- **Validé sur la R60 (2026-12-05)** : la montre demande des morceaux de **10 240 octets** (`BA 01 00 28`), à découper
  en écritures ≤ 244 sur FEE6 ; 552 760 octets en 32 s, CRC OK. Rendu : bloc aligné à gauche (heure en gras, infos en
  petit au-dessus / en dessous), en bas ou en haut selon la position. L'info FC affiche la **dernière mesure
  automatique** (« FC à la journée »).

## Réglages, réveils, météo, mesures (kit, recherche du 2026-12-05)

| Fonction | Écrire | Lire → réponse | R60 |
|---|---|---|---|
| 12/24 h | `17 [0/1]` | `27` → `27 [v]` | `01` (24 h) |
| Lever le poignet | `18 [0/1]` | `28` → `28 [v]` | `01` |
| Créneau du lever de poignet | `72 [hD mD hF mF]` | `82` → `82 [début u16 LE, fin u16 LE]` (min) | `E0 01 B0 04` = **08:00 → 20:00** (geste coupé la nuit) ; validé |
| Écran allumé (s) | `7D [s]` (255 = toujours) | `8D` → `8D [s, aod]` | `0F 00` (15 s) |
| Luminosité | `7F [niveau]` | `7F []` → `8F [niveau, max]` | pas de réponse |
| Vibration | `B8 [00 n]` (1-3) | `B8 [01]` → `B8 [01 n]` | pas de réponse |
| Ne pas déranger | `71 [hD mD hF mF]` | `81` → `81 [début u16 LE, fin u16 LE]` (min) | `00 00 00 00` (arrêt) |
| Poignet | `14 [v]` | `24` → `24 [v]` (0 gauche ?, 1 droit ?) | `01` ; accepté, **aucun effet constaté** sur le geste |
| Rappel sédentarité | `1D [0/1]` ; période `73 [min, pas, hD, hF]` | `2D` → `2D [v]` | `00` |
| Objectif de pas | `16 [u32 BE]` | `26` → (2 o LE / 3 o LE / BE) | `10 27 00 00` = 10 000 |
| Réveils (récent) | `B9 [05 00 rec8]`, effacer `B9 [05 02 id]` | `B9 [15 04]` → `B9 [15 04 n rec8…]` | `15 04 00` (aucun) |
| Réveils (ancien) | `11 [rec8]` | `21` → `rec8 × n` | pas de réponse |
| Écrans de la montre | — | `25 [FF]` → liste (6 tension, 7 SpO2, 8 météo) | pas de réponse |
| SpO2 | `6B [00]` / `6B [FF]` | `6B [%]` | **98 %** en 48 s ✓ |
| Tension | `69 [00 00 00]` / `69 [FF FF FF]` | `69 [x, sys, dia]` | absente de la R60 |
| Stress | `B9 [01 00 00]` / `B9 [01 00 FF]` | `B9 [11 00 v]` | absent de la R60 |
| Météo | `B5 [00 code temp pm25(LE) lever(h m) coucher(h m) ville UTF-8 ≤ 25]` + `42 [7 × (code, min, max)]` | la montre demande `64` | à tester |
| Trouver la montre | `61` | — | ✓ (bip) |
| Trouver le téléphone | réponse `62 01` (sonne) / `62 FF` (arrêt) | montre → `62` / `62 [≠0]` | sonnerie OK |

Réveil `rec8` : id | actif | type (0 une fois, 1 chaque jour, 2 jours choisis) | h | min | date u16 BE
`((année−2015)<<12)|(mois<<8)|jour` | masque (bit 0 dim … bit 6 sam). Météo : 0 nuageux, 1 brouillard, 2 couvert,
3 pluie, 4 neige, 5 soleil, 6 tempête de sable, 7 brume.

## Idée pour l'affichage sur la montre

La montre n'actualise pas l'écran FC toute seule. Piste : BV Lab envoie `6D 00` (mesure ponctuelle) à intervalle
régulier → la montre affiche un résultat frais, et BV Lab récupère la valeur (2A37 / réponse `6D`). À surveiller :
batterie de la montre, vibration / allumage d'écran à chaque mesure.
