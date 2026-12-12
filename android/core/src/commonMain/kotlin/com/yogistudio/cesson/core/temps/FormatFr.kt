package com.yogistudio.cesson.core.temps

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

/**
 * Format de date en français, avec les motifs de DateTimeFormatter.ofPattern(…, Locale.FRENCH) dont l'app se sert :
 * EEEE (lundi), EEE (lun.), d, dd, MMMM (janvier), MMM (janv.), MM, M, yyyy, yy, HH, H, mm, ss, et le texte entre
 * apostrophes ('h', 'à'). Les noms sont ceux de java.time en français (données CLDR) : TempsTest le vérifie.
 */
class FormatFr(motif: String) {
    private val elements: List<Element> = analyser(motif)

    fun format(date: LocalDate): String = ecrire(date, null)
    fun format(heure: LocalTime): String = ecrire(null, heure)
    fun format(dateHeure: LocalDateTime): String = ecrire(dateHeure.date, dateHeure.time)
    fun format(dateHeure: ZonedDateTime): String = format(dateHeure.toLocalDateTime())

    private fun ecrire(date: LocalDate?, heure: LocalTime?): String = buildString {
        for (e in elements) when (e) {
            is Element.Texte -> append(e.texte)
            is Element.Champ -> append(champ(e.lettre, e.nombre, date, heure))
        }
    }

    private fun champ(lettre: Char, n: Int, date: LocalDate?, heure: LocalTime?): String {
        fun d() = date ?: throw IllegalArgumentException("Le motif « $lettre » demande une date")
        fun h() = heure ?: throw IllegalArgumentException("Le motif « $lettre » demande une heure")
        return when (lettre) {
            'E' -> if (n >= 4) JOURS[d().dayOfWeek.isoDayNumber - 1] else JOURS_COURTS[d().dayOfWeek.isoDayNumber - 1]
            'd' -> d().day.toString().padStart(n, '0')
            'M' -> when {
                n >= 4 -> MOIS[d().month.number - 1]
                n == 3 -> MOIS_COURTS[d().month.number - 1]
                else -> d().month.number.toString().padStart(n, '0')
            }
            'y' -> if (n == 2) (d().year % 100).toString().padStart(2, '0') else d().year.toString().padStart(n, '0')
            'H' -> h().hour.toString().padStart(n, '0')
            'm' -> h().minute.toString().padStart(n, '0')
            's' -> h().second.toString().padStart(n, '0')
            else -> throw IllegalArgumentException("Motif de date non pris en charge : $lettre")
        }
    }

    private sealed interface Element {
        data class Texte(val texte: String) : Element
        data class Champ(val lettre: Char, val nombre: Int) : Element
    }

    private companion object {
        val JOURS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
        val JOURS_COURTS = listOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
        val MOIS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre",
            "octobre", "novembre", "décembre")
        val MOIS_COURTS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.",
            "nov.", "déc.")

        fun analyser(motif: String): List<Element> {
            val elements = mutableListOf<Element>()
            var i = 0
            while (i < motif.length) {
                val c = motif[i]
                when {
                    c == '\'' -> {
                        // '' : une apostrophe ; 'texte' : du texte tel quel ('' à l'intérieur : une apostrophe).
                        if (i + 1 < motif.length && motif[i + 1] == '\'') { elements += Element.Texte("'"); i += 2; continue }
                        val texte = StringBuilder()
                        i++
                        while (i < motif.length) {
                            if (motif[i] == '\'') {
                                if (i + 1 < motif.length && motif[i + 1] == '\'') { texte.append('\''); i += 2; continue }
                                break
                            }
                            texte.append(motif[i]); i++
                        }
                        i++ // apostrophe fermante
                        elements += Element.Texte(texte.toString())
                    }
                    c.isLetter() -> {
                        var j = i
                        while (j < motif.length && motif[j] == c) j++
                        elements += Element.Champ(c, j - i)
                        i = j
                    }
                    else -> { elements += Element.Texte(c.toString()); i++ }
                }
            }
            return elements
        }
    }
}

fun LocalDate.format(format: FormatFr): String = format.format(this)
fun LocalTime.format(format: FormatFr): String = format.format(this)
fun LocalDateTime.format(format: FormatFr): String = format.format(this)
fun ZonedDateTime.format(format: FormatFr): String = format.format(this)

/** « lundi », comme getDisplayName(TextStyle.FULL, Locale.FRENCH). */
fun kotlinx.datetime.DayOfWeek.nomFr(): String = FormatFr("EEEE").format(LocalDate(2024, 1, isoDayNumber)) // 1er janvier 2024 : un lundi
/** « lun. », comme getDisplayName(TextStyle.SHORT, Locale.FRENCH). */
fun kotlinx.datetime.DayOfWeek.nomCourtFr(): String = FormatFr("EEE").format(LocalDate(2024, 1, isoDayNumber))
/** « janvier », comme getDisplayName(TextStyle.FULL, Locale.FRENCH). */
fun kotlinx.datetime.Month.nomFr(): String = FormatFr("MMMM").format(LocalDate(2024, number, 1))
/** « janv. », comme getDisplayName(TextStyle.SHORT, Locale.FRENCH). */
fun kotlinx.datetime.Month.nomCourtFr(): String = FormatFr("MMM").format(LocalDate(2024, number, 1))
