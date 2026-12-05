package com.bvlab.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Une phase de sommeil : 0 éveillé, 1 léger, 2 profond, 3 paradoxal (REM). */
data class SleepSeg(val start: LocalDateTime, val end: LocalDateTime, val state: Int) {
    val minutes get() = java.time.Duration.between(start, end).toMinutes().toInt()
}

/** Nuit lue sur la montre (`date` = jour du réveil). */
data class SleepNight(val date: LocalDate, val segs: List<SleepSeg>) {
    fun total(state: Int) = segs.filter { it.state == state }.sumOf { it.minutes }
    val asleep get() = total(1) + total(2) + total(3)
    val start get() = segs.firstOrNull()?.start
    val end get() = segs.lastOrNull()?.end

    companion object {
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
