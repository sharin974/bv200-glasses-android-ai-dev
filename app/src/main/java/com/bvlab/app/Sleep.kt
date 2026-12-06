package com.bvlab.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Une phase de sommeil : 0 éveillé, 1 léger, 2 profond, 3 paradoxal (REM). */
data class SleepSeg(val start: LocalDateTime, val end: LocalDateTime, val state: Int) {
    val minutes get() = java.time.Duration.between(start, end).toMinutes().toInt()
}

/** Bilan d'une nuit : `level` 0 bon, 1 moyen, 2 mauvais ; `tips` = (positif, texte). */
data class SleepReport(val score: Int, val verdict: String, val level: Int, val tips: List<Pair<Boolean, String>>)

/** Nuit lue sur la montre (`date` = jour du réveil). */
data class SleepNight(val date: LocalDate, val segs: List<SleepSeg>) {
    fun total(state: Int) = segs.filter { it.state == state }.sumOf { it.minutes }
    val asleep get() = total(1) + total(2) + total(3)
    val start get() = segs.firstOrNull()?.start
    val end get() = segs.lastOrNull()?.end

    /** Réveils au milieu de la nuit (phases « éveillé » entre deux phases de sommeil). */
    val wakeups: Int get() {
        val first = segs.indexOfFirst { it.state != AWAKE }; val last = segs.indexOfLast { it.state != AWAKE }
        if (first < 0) return 0
        return (first..last).count { segs[it].state == AWAKE }
    }

    /** Bilan indicatif de la nuit (note sur 100, verdict, conseils). Repères : 7-9 h pour un adulte. */
    fun report(): SleepReport {
        val h = asleep / 60f
        val inBed = (asleep + total(AWAKE)).coerceAtLeast(1)
        val deepPct = if (asleep > 0) total(DEEP) * 100 / asleep else 0
        val remPct = if (asleep > 0) total(REM) * 100 / asleep else 0
        val awakeMin = total(AWAKE)
        val awakePct = awakeMin * 100 / inBed
        val duration = when {
            h in 7f..9f -> 50f
            h < 7f -> (50f * (h - 4f) / 3f).coerceAtLeast(0f)
            else -> (50f - (h - 9f) * 15f).coerceAtLeast(25f)
        }
        val deep = when { deepPct >= 15 -> 15f; else -> 15f * deepPct / 15f }
        val rem = when { remPct >= 18 -> 15f; else -> 15f * remPct / 18f }
        val calm = (20f - (awakePct - 5).coerceAtLeast(0) * 1.5f - (wakeups - 3).coerceAtLeast(0) * 2f).coerceAtLeast(0f)
        val score = (duration + deep + rem + calm).toInt().coerceIn(0, 100)

        val (verdict, level) = when {
            h < 6f -> "Nuit trop courte" to 2
            score >= 85 -> "Très bonne nuit" to 0
            score >= 70 -> "Bonne nuit" to 0
            score >= 55 -> "Nuit moyenne" to 1
            else -> "Nuit difficile" to 2
        }

        val tips = ArrayList<Pair<Boolean, String>>()   // (positif, texte)
        val bed = start
        val lateBed = bed != null && bed.hour in 0..5 && !(bed.hour == 0 && bed.minute < 30)
        val f = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        when {
            h < 7f && lateBed -> tips += false to "Coucher à ${bed!!.format(f)} : la nuit a été trop courte (${hm(asleep)} sur 7 à 9 h conseillées). Se coucher plus tôt est le levier le plus simple."
            h < 7f -> tips += false to "${hm(asleep)} de sommeil : en dessous des 7 à 9 h conseillées pour un adulte. Une sieste courte (20 min, avant 15 h) peut aider aujourd’hui."
            h > 9.5f -> tips += false to "Nuit très longue (${hm(asleep)}) : souvent le signe d’une dette de sommeil ou d’une fatigue à surveiller si ça se répète."
            else -> tips += true to "Durée idéale : ${hm(asleep)}, dans les 7 à 9 h conseillées."
        }
        if (deepPct < 13) tips += false to "Peu de sommeil profond ($deepPct %) : c’est la phase de récupération physique. Activité physique dans la journée, pas d’alcool ni de repas lourd le soir."
        else tips += true to "Sommeil profond : $deepPct % (récupération physique), c’est bien."
        if (remPct < 15) tips += false to "Peu de sommeil paradoxal ($remPct %) : il se concentre en fin de nuit, donc une nuit écourtée le réduit en premier. L’alcool le diminue aussi."
        else if (tips.count { it.first } < 2) tips += true to "Sommeil paradoxal : $remPct % (mémoire, humeur), dans la normale."
        if (awakePct > 10 || wakeups > 4) tips += false to "Nuit agitée ($wakeups réveils, ${hm(awakeMin)} éveillé) : chambre fraîche (18-19 °C), sombre et calme, pas de caféine après 14 h, écrans coupés 1 h avant."
        // Négatifs d'abord, 3 conseils maximum
        return SleepReport(score, verdict, level, tips.sortedBy { it.first }.take(3))
    }

    companion object {
        fun hm(min: Int) = "${min / 60} h ${"%02d".format(min % 60)}"
        const val AWAKE = 0; const val LIGHT = 1; const val DEEP = 2; const val REM = 3

        /** Date du réveil : après 20 h, la nuit qui commence se termine demain (comme l'appli officielle). */
        fun wakeDate(now: LocalDateTime = LocalDateTime.now()): LocalDate =
            if (now.hour >= 20) now.toLocalDate().plusDays(1) else now.toLocalDate()

        /**
         * Points (état, heure, minute) : chaque point marque le début d'une phase, qui dure jusqu'au point suivant ;
         * l'état du dernier point est ignoré (fin de la nuit).
         */
        fun fromPoints(date: LocalDate, pts: List<Triple<Int, Int, Int>>): SleepNight? {
            if (pts.size < 2) return null
            // Première heure ≥ 12 h → la veille au soir
            var day = if (pts[0].second >= 12) date.minusDays(1) else date
            var prev: LocalDateTime? = null
            var prevState = -1
            val segs = ArrayList<SleepSeg>()
            for ((state, h, m) in pts) {
                if (h !in 0..23 || m !in 0..59) continue
                var t = LocalDateTime.of(day, LocalTime.of(h, m))
                if (prev != null && t.isBefore(prev)) { day = day.plusDays(1); t = t.plusDays(1) }
                if (prev != null && prevState >= 0 && t.isAfter(prev)) segs.add(SleepSeg(prev, t, prevState.coerceIn(0, 3)))
                prev = t; prevState = state
            }
            return if (segs.isEmpty()) null else SleepNight(date, segs)
        }

        /** Format « 32 » / « 33 03-04 » : triplets [état, heure, minute]. */
        fun parseTriplets(date: LocalDate, p: ByteArray): SleepNight? =
            fromPoints(date, (0 until p.size / 3).map { i ->
                Triple(p[3 * i].toInt() and 0xFF, (p[3 * i + 1].toInt() and 0xFF) % 24, p[3 * i + 2].toInt() and 0xFF)
            })

        /** Format « B6 01 jour » : u16 petit-boutiste, bits 0-3 état, 4-9 heure, 10-15 minute. */
        fun parsePacked(date: LocalDate, p: ByteArray): SleepNight? =
            fromPoints(date, (0 until p.size / 2).map { i ->
                val v = (p[2 * i].toInt() and 0xFF) or ((p[2 * i + 1].toInt() and 0xFF) shl 8)
                Triple(v and 0x0F, (v shr 4) and 0x3F, (v shr 10) and 0x3F)
            })
    }
}
