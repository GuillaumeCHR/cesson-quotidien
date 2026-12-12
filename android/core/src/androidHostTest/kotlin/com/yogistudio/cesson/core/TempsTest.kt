package com.yogistudio.cesson.core

import com.yogistudio.cesson.core.temps.FormatFr
import com.yogistudio.cesson.core.temps.FuseauParis
import com.yogistudio.cesson.core.temps.ZonedDateTime
import com.yogistudio.cesson.core.temps.atZone
import com.yogistudio.cesson.core.temps.joursEntre
import com.yogistudio.cesson.core.temps.lengthOfMonth
import com.yogistudio.cesson.core.temps.nomCourtFr
import com.yogistudio.cesson.core.temps.nomFr
import com.yogistudio.cesson.core.temps.nemeJourDuMois
import com.yogistudio.cesson.core.temps.plusMinutes
import com.yogistudio.cesson.core.temps.precedentOuMeme
import com.yogistudio.cesson.core.temps.prochainChangementHeure
import com.yogistudio.cesson.core.temps.semaineIso
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant as JInstant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.time.Instant

/**
 * La couche temps commune doit donner exactement ce que donnait java.time : affichage et calculs identiques.
 * Ce test compare volontairement à java.time (la migration ne doit pas le toucher : core.temps.java-time-reference).
 */
class TempsTest {
    private val paris = ZoneId.of("Europe/Paris")

    private val motifsDate = listOf("EEEE d MMMM", "EEE d MMM", "d MMM", "EEEE", "MMMM yyyy", "EEEE d MMMM yyyy", "EEE d",
        "d MMMM", "d", "d MMMM yyyy", "dd/MM", "yyyyMMdd")
    private val motifsHeure = listOf("H'h'mm", "HH'h'mm", "HH'h'", "HHmmss")
    private val motifsDateHeure = listOf("d MMM 'à' HH'h'mm", "dd/MM 'à' H'h'mm", "yyyyMMdd_HHmmss")

    private fun jours(): Sequence<java.time.LocalDate> =
        generateSequence(java.time.LocalDate.of(2025, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < 2029 }

    @Test
    fun `les dates s'écrivent comme avec java time en français`() {
        for (motif in motifsDate) {
            val jf = DateTimeFormatter.ofPattern(motif, Locale.FRENCH)
            val fr = FormatFr(motif)
            for (j in jours()) assertEquals("$motif $j", jf.format(j), fr.format(j.toKotlinLocalDate()))
        }
    }

    @Test
    fun `les heures s'écrivent comme avec java time`() {
        for (motif in motifsHeure) {
            val jf = DateTimeFormatter.ofPattern(motif, Locale.FRANCE)
            val fr = FormatFr(motif)
            for (s in 0 until 86400 step 37) {
                val j = java.time.LocalTime.ofSecondOfDay(s.toLong())
                assertEquals("$motif $j", jf.format(j), fr.format(LocalTime.fromSecondOfDay(s)))
            }
        }
        for (motif in motifsDateHeure) {
            val jf = DateTimeFormatter.ofPattern(motif, Locale.FRANCE)
            val fr = FormatFr(motif)
            for (j in jours()) {
                val jt = j.atTime(7, 5, 9)
                assertEquals(motif, jf.format(jt), fr.format(LocalDateTime(j.toKotlinLocalDate(), LocalTime(7, 5, 9))))
            }
        }
    }

    @Test
    fun `instants vus à Cesson comme avec java time, changements d'heure compris`() {
        // Toutes les 20 minutes sur quatre ans : passages à l'heure d'été et d'hiver inclus.
        var t = JInstant.parse("2025-01-01T00:00:00Z")
        val fin = JInstant.parse("2029-01-01T00:00:00Z")
        while (t < fin) {
            val z = t.atZone(paris)
            val k = Instant.fromEpochSeconds(t.epochSecond).atZone(FuseauParis)
            assertEquals(t.toString(), z.toLocalDate().toString(), k.toLocalDate().toString())
            assertEquals(t.toString(), z.hour, k.hour)
            assertEquals(t.toString(), z.minute, k.minute)
            assertEquals(t.toString(), z.plusDays(1).toInstant().epochSecond, k.plusDays(1).toInstant().epochSeconds)
            assertEquals(t.toString(), z.toLocalDate().atStartOfDay(paris).toInstant().epochSecond,
                ZonedDateTime.of(LocalDateTime(k.toLocalDate(), LocalTime(0, 0)), FuseauParis).toInstant().epochSeconds)
            t = t.plusSeconds(1200)
        }
    }

    @Test
    fun `calculs de jours comme avec java time`() {
        val ref = java.time.LocalDate.of(2026, 12, 12)
        for (j in jours()) {
            val k = j.toKotlinLocalDate()
            assertEquals(ChronoUnit.DAYS.between(ref, j), joursEntre(ref.toKotlinLocalDate(), k))
            assertEquals(j.lengthOfMonth(), k.lengthOfMonth())
            assertEquals(j.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY)).toKotlinLocalDate(),
                k.precedentOuMeme(DayOfWeek.SUNDAY))
            assertEquals(j.with(TemporalAdjusters.dayOfWeekInMonth(3, java.time.DayOfWeek.SUNDAY)).toKotlinLocalDate(),
                k.nemeJourDuMois(3, DayOfWeek.SUNDAY))
        }
        assertEquals(LocalDate(2026, 6, 21).toJavaLocalDate(), java.time.LocalDate.of(2026, 6, 21))
        assertEquals(LocalTime(0, 10), LocalTime(23, 50).plusMinutes(20))
    }

    @Test
    fun `les horodatages du backend se lisent comme avec java time`() {
        val ser = com.yogistudio.cesson.core.modele.InstantSerializer
        for (texte in listOf("2026-12-12T20:55:04Z", "2026-12-12T21:55:04+01:00", "2026-07-12T22:55:04+02:00",
            "2026-12-12T20:55:04.838176Z", "2026-12-12T20:55:04.5Z")) {
            val lu = com.yogistudio.cesson.core.modele.JsonCesson.decodeFromString(ser, "\"$texte\"")
            val attendu = java.time.OffsetDateTime.parse(texte).toInstant()
            assertEquals(texte, attendu.epochSecond, lu.epochSeconds)
            assertEquals(texte, attendu.nano, lu.nanosecondsOfSecond)
        }
    }

    @Test
    fun `noms des jours et des mois comme getDisplayName en français`() {
        for (j in java.time.DayOfWeek.entries) {
            val k = DayOfWeek(j.value)
            assertEquals(j.getDisplayName(java.time.format.TextStyle.FULL, Locale.FRENCH), k.nomFr())
            assertEquals(j.getDisplayName(java.time.format.TextStyle.SHORT, Locale.FRENCH), k.nomCourtFr())
        }
        for (m in java.time.Month.entries) {
            val k = kotlinx.datetime.Month(m.value)
            assertEquals(m.getDisplayName(java.time.format.TextStyle.FULL, Locale.FRENCH), k.nomFr())
            assertEquals(m.getDisplayName(java.time.format.TextStyle.SHORT, Locale.FRENCH), k.nomCourtFr())
        }
    }

    @Test
    fun `semaine ISO et changements d'heure comme avec java time`() {
        for (j in jours()) {
            assertEquals(j.toString(), j.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR),
                j.toKotlinLocalDate().semaineIso())
            val debut = j.atStartOfDay(paris).toInstant()
            val limite = j.plusDays(8).atStartOfDay(paris).toInstant()
            val attendu = paris.rules.nextTransition(debut)?.takeIf { it.instant < limite }
                ?.let { it.instant.epochSecond to (it.offsetAfter.totalSeconds - it.offsetBefore.totalSeconds) / 3600 }
            val obtenu = FuseauParis.prochainChangementHeure(Instant.fromEpochSeconds(debut.epochSecond), Instant.fromEpochSeconds(limite.epochSecond))?.let { it.first.epochSeconds to it.second }
            assertEquals(j.toString(), attendu, obtenu)
        }
    }
}
