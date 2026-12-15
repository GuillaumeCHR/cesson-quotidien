package com.yogistudio.cesson.core

import com.yogistudio.cesson.core.texte.decimales
import com.yogistudio.cesson.core.texte.deuxChiffres
import com.yogistudio.cesson.core.texte.milliers
import com.yogistudio.cesson.core.texte.encoderFormulaire
import com.yogistudio.cesson.core.texte.sansAccents
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random

/** Les utilitaires communs doivent écrire exactement ce qu'écrivaient String.format, Normalizer et URLEncoder. */
class TexteTest {
    @Test
    fun `décimales comme String format en français`() {
        val r = Random(42)
        val valeurs = buildList {
            addAll(listOf(0.0, 0.05, 0.15, 0.25, 0.35, 0.45, 1.005, 2.675, 1.955, 9.995, 99.95, 999.9999, 1.0, 10.0, 0.1, 0.0001,
                1.2345e-5, 1e7, 123456789.125, 1.7349999, 1.7351, 0.049, 0.05, 4.5, 5.5, 2.5e-3, 1.0E-4, 3.0E-10))
            repeat(20000) { add(r.nextDouble() * 10.0.pow(r.nextInt(-6, 8))) }
            repeat(5000) { add((r.nextInt(0, 3_000_000)) / 1000.0) } // prix au millième d'euro
            repeat(5000) { add((r.nextInt(0, 100_000)) / 100.0) }
            repeat(2000) { add(-r.nextDouble() * 100) }
        }
        for (x in valeurs) for (n in 0..3) {
            assertEquals("$x %.${n}f", String.format(Locale.FRANCE, "%.${n}f", x), decimales(x, n))
        }
    }

    private fun Double.pow(e: Int) = Math.pow(this, e.toDouble())

    @Test
    fun `deux chiffres comme 02d`() {
        for (n in -20..130) assertEquals("%02d".format(n), deuxChiffres(n))
    }

    @Test
    fun `milliers comme Java`() {
        for (n in listOf(0, 7, 999, 1000, 12345, 1_000_000, 999_999, -1, -999, -1234)) assertEquals(String.format(Locale.FRANCE, "%,d", n), milliers(n))
    }

    @Test
    fun `sans accents comme Normalizer`() {
        val tout = (0x20..0x24F).map { it.toChar() } + (0x1E00..0x1EFF).map { it.toChar() }
        for (c in tout) {
            val s = c.toString()
            val java = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            assertEquals("U+%04X".format(c.code), java, sansAccents(s))
        }
        for (s in listOf("Pôle Saint-Hélier", "Cœur de Cesson", "Médiathèque de l'Ourse", "Ça, c'est l'été !", "été")) {
            assertEquals(s, Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), ""), sansAccents(s))
        }
    }

    @Test
    fun `encodage de formulaire comme URLEncoder`() {
        val r = Random(7)
        val textes = listOf("Hôpital privé, 2 rue de l'Ouest", "pharmacie, Cesson-Sévigné", "a b*c~d_e.f-g+h/i?j&k=l", "Œuvre « ici » €", "😀") +
            List(2000) { String(CharArray(r.nextInt(0, 12)) { (r.nextInt(0x20, 0x2FF)).toChar() }) }
        for (t in textes) assertEquals(t, URLEncoder.encode(t, "UTF-8"), encoderFormulaire(t))
    }
}
