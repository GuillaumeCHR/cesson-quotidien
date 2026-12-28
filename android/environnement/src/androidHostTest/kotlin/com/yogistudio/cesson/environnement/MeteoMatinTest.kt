package com.yogistudio.cesson.environnement

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.modele.Lieu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MeteoMatinTest {
    private val paris = FuseauParis
    private val jour = LocalDate.parse("2026-12-11")
    private val septHeures = ZonedDateTime.of(jour.atTime(7, 0), paris).toInstant()

    private fun heure(h: Int) = ZonedDateTime.of(jour.atTime(h, 0), paris).toInstant()

    /** 24 heures à partir de 7 h ; [temp], [pluie], [code] et [rafales] par heure du jour (défauts ailleurs). */
    private fun meteo(
        temp: (Int) -> Double = { 8.0 + (it - 7).coerceIn(0, 7) },
        ressenti: (Int) -> Double? = { null },
        pluie: (Int) -> Double = { 0.0 },
        code: (Int) -> Int = { 3 },
        rafales: (Int) -> Double? = { 20.0 },
    ): DonneesMeteo {
        val heures = (0 until 24).map { i ->
            val t = heure(7).plusSeconds(3600L * i)
            val h = t.atZone(paris).hour
            MeteoHeure(t, temp(h), code(h), "", h in 8..17, pluie(h), ressenti(h), rafales(h))
        }
        return DonneesMeteo(
            Lieu("meteo:cesson-sevigne", "Cesson-Sévigné", "commune"),
            MeteoActuelle(heure(7), temp(7), temp(7), 3, "Couvert", false, 10.0, 20.0, 0.0),
            listOf(MeteoJour(jour, 7.0, 15.0, 3, "Couvert", 0.0, 30.0, heure(8), heure(17))),
            heures,
        )
    }

    @Test
    fun journeeSeche() {
        val r = resumeMatin(meteo(), null, septHeures)!!
        assertEquals("Aujourd'hui 9° → 15° · pas de pluie prévue", r.titre)
        assertEquals("Ce matin 9°, jusqu'à 15° l'après-midi. Pas de pluie prévue. À prévoir : manteau.", r.texte)
    }

    @Test
    fun pluieEnPlagesEtRessenti() {
        val r = resumeMatin(
            meteo(ressenti = { 5.0 }, pluie = { if (it in 14..16) 1.0 else if (it == 19) 0.5 else 0.0 }, rafales = { if (it == 15) 47.0 else 20.0 }),
            null, septHeures,
        )!!
        assertEquals("Aujourd'hui 9° → 15° · pluie de 14h à 17h et vers 19h", r.titre)
        assertEquals(
            "Ce matin 9° (ressenti 5°), jusqu'à 15° l'après-midi. Pluie de 14h à 17h et vers 19h, environ 3,5 mm. " +
                "Vent jusqu'à 45 km/h. À prévoir : manteau imperméable à capuche.",
            r.texte,
        )
    }

    @Test
    fun bruineSousLeSeuilNEstPasDeLaPluie() {
        val r = resumeMatin(meteo(pluie = { 0.1 }, code = { 51 }), null, septHeures)!!
        assertTrue(r.texte.contains("Pas de pluie prévue."))
    }

    @Test
    fun froidEtVerglas() {
        val r = resumeMatin(meteo(temp = { if (it < 11) 0.0 else 3.0 }, ressenti = { -3.0 }, pluie = { if (it == 8) 0.4 else 0.0 }), null, septHeures)!!
        assertTrue(r.texte, r.texte.contains("Risque de verglas."))
        assertTrue(r.texte, r.texte.contains("À prévoir : manteau, bonnet et gants, parapluie."))
    }

    @Test
    fun bonnetSeulementSousSeptDegres() {
        // Matin du 12/12 : 8,5° au thermomètre, 7° ressentis, 10° l'après-midi : le manteau suffit.
        val doux = resumeMatin(meteo(temp = { if (it < 12) 8.5 else 10.0 }, ressenti = { 6.8 }), null, septHeures)!!
        assertTrue(doux.texte, doux.texte.endsWith("À prévoir : manteau."))
        val froid = resumeMatin(meteo(temp = { if (it < 12) 6.0 else 10.0 }), null, septHeures)!!
        assertTrue(froid.texte, froid.texte.endsWith("À prévoir : manteau, bonnet et gants."))
    }

    @Test
    fun beauEtChaud() {
        val r = resumeMatin(meteo(temp = { if (it < 12) 18.0 else 27.0 }, code = { 0 }), null, septHeures)!!
        assertEquals("Ce matin 18°, jusqu'à 27° l'après-midi. Pas de pluie prévue. À prévoir : vêtements légers, lunettes de soleil.", r.texte)
    }

    @Test
    fun matinFraisApresMidiChaud() {
        val r = resumeMatin(meteo(temp = { if (it < 12) 12.0 else 26.0 }, code = { 3 }), null, septHeures)!!
        assertTrue(r.texte, r.texte.endsWith("À prévoir : veste ou pull le matin, vêtements légers l'après-midi."))
    }

    @Test
    fun ventFortSansPluie() {
        val r = resumeMatin(meteo(ressenti = { 12.0 }, rafales = { 55.0 }), null, septHeures)!!
        assertTrue(r.texte, r.texte.endsWith("Vent jusqu'à 55 km/h. À prévoir : coupe-vent."))
    }

    @Test
    fun canicule() {
        val r = resumeMatin(meteo(temp = { if (it < 12) 24.0 else 33.0 }, code = { 0 }), null, septHeures)!!
        assertEquals(
            "Ce matin 24°, jusqu'à 33° l'après-midi. Pas de pluie prévue. " +
                "Fortes chaleurs : buvez souvent et restez à l'ombre aux heures les plus chaudes. " +
                "À prévoir : vêtements légers et clairs, chapeau, crème solaire, lunettes de soleil et de l'eau.",
            r.texte,
        )
    }

    @Test
    fun previsionDeLaVeillePasDeNotification() {
        // Données d'hier 8 h : leurs 24 heures s'arrêtent ce matin à 7 h.
        assertNull(resumeMatin(meteo(), null, septHeures.plusSeconds(3600L * 20)))
    }

    @Test
    fun vigilanceDuJourEnTete() {
        val vigilance = JsonCesson.decodeFromString(
            FichierModule.serializer(DonneesVigilanceMeteo.serializer()),
            File("src/androidHostTest/resources/vigilance_meteo.json").readText(),
        ).donnees
        // Le fichier de test annonce une vigilance jaune le 17/11 : on se place ce jour-là.
        val le17 = LocalDate.parse("2026-11-17")
        val sept = ZonedDateTime.of(le17.atTime(7, 0), paris).toInstant()
        val m = meteo().let { d ->
            val decalage = Duration.between(septHeures, sept)
            d.copy(heures = d.heures.map { it.copy(horodatage = it.horodatage.plus(decalage)) },
                jours = d.jours.map { it.copy(date = le17) })
        }
        val r = resumeMatin(m, vigilance, sept)!!
        assertEquals("Vigilance jaune vent violent, pluie-inondation, orages · 9° → 15°", r.titre)
        assertTrue(r.texte, r.texte.endsWith("Source : Météo-France, bulletin du 16/11 à 16h02."))
        // Sans vigilance aujourd'hui, rien n'est ajouté.
        assertFalse(resumeMatin(meteo(), vigilance, septHeures)!!.texte.contains("Vigilance"))
    }

    /** Vigilance du jour sur [phenomenes] (id, couleur), de 6 h à minuit. */
    private fun vigilance(vararg phenomenes: Pair<String, CouleurVigilance>) = DonneesVigilanceMeteo(
        departement = "35",
        misAJour = heure(6),
        jours = listOf(
            JourVigilance(
                "J", ZonedDateTime.of(jour.atStartOfDay(), paris).toInstant(), ZonedDateTime.of(jour.plusDays(1).atStartOfDay(), paris).toInstant(),
                phenomenes.maxOf { it.second },
                phenomenes.map { (id, c) -> PhenomeneVigilance(id, mapOf("1" to "vent violent", "3" to "orages", "9" to "vagues-submersion")[id]!!, c) },
            ),
        ),
    )

    @Test
    fun vigilanceOrangeVentConseilEtPasDeCoupeVent() {
        val r = resumeMatin(meteo(ressenti = { 12.0 }, rafales = { 90.0 }), vigilance("1" to CouleurVigilance.ORANGE), septHeures)!!
        assertTrue(r.texte, r.texte.contains("À prévoir : veste ou pull. "))
        assertTrue(r.texte, r.texte.contains("Vigilance orange : vent violent. Limitez vos déplacements, attention aux chutes d'arbres. Source"))
    }

    @Test
    fun vigilanceJauneSansConseil() {
        val r = resumeMatin(meteo(ressenti = { 12.0 }, rafales = { 60.0 }), vigilance("1" to CouleurVigilance.JAUNE, "3" to CouleurVigilance.JAUNE), septHeures)!!
        assertTrue(r.texte, r.texte.contains("coupe-vent."))
        assertTrue(r.texte, r.texte.contains("Vigilance jaune : vent violent ; orages. Source"))
    }

    @Test
    fun vaguesSubmersionIgnoree() {
        val r = resumeMatin(meteo(), vigilance("9" to CouleurVigilance.ORANGE), septHeures)!!
        assertFalse(r.texte, r.texte.contains("Vigilance"))
        assertTrue(r.titre, r.titre.startsWith("Aujourd'hui"))
    }

    /** Le tableau de [tenue], case par case. */
    private fun conseil(
        ressenti: Double, pluie: Boolean = false, vent: Boolean = false, neige: Boolean = false, max: Double = 17.0,
        temperature: Double = ressenti.coerceAtLeast(8.0), ventOrange: Boolean = false, grandFroid: Boolean = false,
        canicule: Boolean = false, soleil: Boolean = false,
    ) = tenue(ressenti, temperature, max, pluie, neige, vent, ventOrange, grandFroid, canicule, soleil).joinToString(", ")

    @Test
    fun unVetementParCombinaison() {
        assertEquals("manteau", conseil(5.0))
        assertEquals("manteau bien fermé", conseil(5.0, vent = true))
        assertEquals("manteau et parapluie", conseil(5.0, pluie = true))
        assertEquals("manteau imperméable à capuche", conseil(5.0, pluie = true, vent = true))
        assertEquals("veste ou pull", conseil(12.0))
        assertEquals("coupe-vent", conseil(12.0, vent = true))
        assertEquals("veste et parapluie", conseil(12.0, pluie = true))
        assertEquals("imperméable à capuche", conseil(12.0, pluie = true, vent = true))
        assertEquals("", conseil(17.0))
        assertEquals("coupe-vent léger", conseil(17.0, vent = true))
        assertEquals("parapluie", conseil(17.0, pluie = true))
        assertEquals("imperméable léger", conseil(17.0, pluie = true, vent = true))
    }

    @Test
    fun complementsDeLaTenue() {
        assertEquals("manteau imperméable à capuche, bonnet et gants", conseil(1.0, pluie = true, vent = true, temperature = 4.0))
        assertEquals("manteau, bonnet et gants, chaussures pour la neige", conseil(-3.0, neige = true, temperature = 0.0))
        assertEquals("veste le matin, vêtements légers l'après-midi, parapluie", conseil(12.0, pluie = true, max = 26.0))
        assertEquals("imperméable à capuche, vêtements légers l'après-midi", conseil(12.0, pluie = true, vent = true, max = 26.0))
        assertEquals("vêtements légers", conseil(18.0, vent = true, max = 27.0))
        // Vigilance orange vent : ni coupe-vent, ni parapluie.
        assertEquals("veste ou pull", conseil(12.0, vent = true, ventOrange = true))
        assertEquals("imperméable à capuche", conseil(12.0, pluie = true, vent = true, ventOrange = true))
    }

    @Test
    fun jamaisDeuxVetementsDuDessus() {
        val ouiNon = listOf(false, true)
        val dessus = Regex("^(manteau|veste|coupe-vent|imperméable)")
        for (ressenti in -10..35) for (ecart in listOf(0, 3)) for (max in listOf(ressenti + ecart, ressenti + 12))
            for (pluie in ouiNon) for (neige in ouiNon) for (vent in ouiNon) for (orange in ouiNon)
                for (grandFroid in ouiNon) for (canicule in ouiNon) for (soleil in ouiNon) {
                    if (pluie && neige) continue // l'un ou l'autre, voir resumeMatin
                    val t = tenue(ressenti.toDouble(), (ressenti + ecart).toDouble(), max.toDouble(), pluie, neige, vent, orange,
                        grandFroid, canicule, soleil)
                    val cas = "$ressenti° max $max pluie=$pluie neige=$neige vent=$vent orange=$orange : $t"
                    assertTrue(cas, t.count { dessus.containsMatchIn(it) } <= 1)
                    assertEquals(cas, t.distinct(), t)
                    if (vent || orange || neige) assertFalse(cas, t.any { "parapluie" in it })
                    if (pluie) assertTrue(cas, t.any { "parapluie" in it || "imperméable" in it })
                    if (ressenti < 10) assertTrue(cas, t.first().startsWith("manteau"))
                }
    }

    @Test
    fun plages() {
        assertEquals(listOf(14 to 17, 19 to 20), plagesHoraires(listOf(16, 14, 15, 19)))
    }
}
