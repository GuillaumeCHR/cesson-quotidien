package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.actus.DonneesAgenda
import com.yogistudio.cesson.actus.echeancesFavoris
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.environnement.DonneesMeteo
import com.yogistudio.cesson.pratique.DonneesCollecte
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** Les notifications confiées d'avance à iOS : bonne heure, bon texte, rien de passé. */
class ProgrammesTest {
    private fun <T> json(s: KSerializer<T>, texte: String): T = JsonCesson.decodeFromString(s, texte)

    private val collecte = json(DonneesCollecte.serializer(), """{
        "public":"particuliers","verifie_le":"2026-12-01","valable_au":"2027-12-31",
        "flux": [{"id":"om","nom":"Ordures ménagères","bac":"gris","regle":"Chaque jeudi"},{"id":"tri","nom":"Tri","bac":"jaune","regle":"Un jeudi sur deux"}],
        "passages": [{"flux":"om","date":"2026-12-24"},{"flux":"tri","date":"2026-12-24"},{"flux":"om","date":"2026-12-31"}]}""")

    @Test fun `collecte, la veille a 17h30`() {
        val p = programmeCollecte(collecte, Instant.parse("2026-12-23T10:00:00Z"))
        assertEquals(listOf("2026-12-23T16:30:00Z", "2026-12-30T16:30:00Z"), p.map { it.quand.toString() })
        assertEquals("Sortez le bac gris et bac jaune ce soir", p[0].titre)
        assertEquals("Sortez le bac gris ce soir", p[1].titre)
    }

    @Test fun `collecte, le rappel du soir deja passe n'est pas refait`() =
        assertEquals(listOf("collecte|2026-12-30"), programmeCollecte(collecte, Instant.parse("2026-12-23T16:30:00Z")).map { it.cle })

    private val agenda = json(DonneesAgenda.serializer(), """{"evenements": [
        {"id":"a","titre":"Concert","categorie":"Concert","du":"2027-01-07","au":"2027-01-07","horaires":"20h00 – 21h30","lieu":"Carré Sévigné","lien":"https://exemple.fr"},
        {"id":"b","titre":"Théâtre","categorie":"Théâtre","du":"2027-01-09","au":"2027-01-09","horaires":"20h00","statut":"Annulé","lien":"https://exemple.fr"}]}""")

    private fun favoris(maintenant: String, vararg ids: String) =
        programmeFavoris(ids.toSet(), agenda, emptyList(), echeancesFavoris(ids.toSet(), agenda), Instant.parse(maintenant))

    @Test fun `spectacle, la veille a 18h et une heure avant`() {
        val p = favoris("2026-12-23T10:00:00Z", "a")
        assertEquals(listOf("2027-01-06T17:00:00Z", "2027-01-07T18:00:00Z"), p.map { it.quand.toString() })
        assertTrue(p[0].titre.startsWith("Demain 20h00"))
        assertEquals("À 20h00 : Concert", p[1].titre)
    }

    @Test fun `spectacle annule ou non favori, rien de programme`() {
        assertEquals(emptyList<RappelProgramme>(), favoris("2026-12-23T10:00:00Z", "b"))
        assertEquals(emptyList<RappelProgramme>(), favoris("2026-12-23T10:00:00Z"))
    }

    @Test fun `spectacle, la veille passee, il reste une heure avant`() =
        assertEquals(1, favoris("2027-01-06T17:30:00Z", "a").size)

    /** 72 heures de prévision à partir de [debut]. */
    private fun meteo(debut: String): DonneesMeteo {
        val t0 = Instant.parse(debut).epochSeconds
        val heures = (0 until 72).joinToString(",") {
            """{"horodatage":"${Instant.fromEpochSeconds(t0 + it * 3600)}","temperature":8.0,"ressentie":6.0,"precipitation_mm":0.0,"code":3,"libelle":"Couvert","jour":true}"""
        }
        return json(DonneesMeteo.serializer(), """{"lieu":{"id":"cesson","nom":"Cesson-Sévigné","type":"commune"},"actuelle":{"horodatage":"$debut","temperature":8.0,"ressentie":6.0,"humidite":80,"precipitation_mm":0.0,
            "vent_kmh":10.0,"rafales_kmh":20.0,"direction_vent":200,"direction_vent_deg":200,"code":3,"libelle":"Couvert","jour":true},"heures":[$heures],"jours":[]}""")
    }

    @Test fun `meteo du matin, prevision fraiche sans mention`() {
        val p = programmeMeteoMatin(meteo("2026-12-23T04:00:00Z"), null, 7 * 60, Instant.parse("2026-12-23T04:40:00Z"))
        assertEquals("2026-12-23T06:00:00Z", p.first().quand.toString())
        assertFalse(p.first().texte.contains("Prévision du"))
    }

    @Test fun `meteo du matin, une prevision de la veille dit sa date, une plus ancienne se tait`() {
        val p = programmeMeteoMatin(meteo("2026-12-23T10:00:00Z"), null, 7 * 60, Instant.parse("2026-12-23T10:30:00Z"))
        assertEquals(listOf("meteo|2026-12-24"), p.map { it.cle }) // le 25 : plus de 36 h
        assertTrue(p.single().texte.endsWith("(Prévision du 23/12 à 11h.)"))
    }
}
