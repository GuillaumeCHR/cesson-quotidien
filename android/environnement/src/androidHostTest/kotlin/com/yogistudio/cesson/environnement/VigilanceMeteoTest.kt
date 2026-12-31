package com.yogistudio.cesson.environnement

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import kotlinx.datetime.LocalTime
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fichier réel publié par le backend le 16 nov. 2026 au soir : vigilance jaune le 17 en Ille-et-Vilaine. */
class VigilanceMeteoTest {
    private val json = File("src/androidHostTest/resources/vigilance_meteo.json").readText()
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesVigilanceMeteo.serializer()), json).donnees
    private val soirDu16 = Instant.parse("2026-11-16T21:00:00Z")

    @Test
    fun jauneDemainPourTroisPhenomenes() {
        val j = d.aSignaler(soirDu16).single()
        assertEquals("2026-11-17", j.date().toString())
        assertEquals(CouleurVigilance.JAUNE, j.aSignaler().couleurMax())
        assertEquals(listOf("vent violent", "pluie-inondation", "orages"), j.aSignaler().map { it.nom })
    }

    /** 31/12/2026 : jaune ce jour-là, orange le lendemain ; le bandeau disait « orange aujourd'hui et demain ». */
    @Test
    fun titreDuBandeauJourParJour() {
        val demain = d.aSignaler(soirDu16).single()
        val vent = demain.phenomenes.first { it.nom == "vent violent" }
        fun jour(date: String, c: CouleurVigilance) = demain.copy(
            debut = Instant.parse("${date}T05:00:00Z"), phenomenes = listOf(vent.copy(couleur = c)))
        val aujourdhui = jour("2026-11-16", CouleurVigilance.JAUNE)
        val le16 = aujourdhui.date()
        assertEquals("Vigilance jaune aujourd'hui · vent violent\nVigilance orange demain · vent violent",
            titreVigilance(listOf(aujourdhui, jour("2026-11-17", CouleurVigilance.ORANGE)), le16))
        assertEquals("Vigilance jaune aujourd'hui et demain · vent violent",
            titreVigilance(listOf(aujourdhui, jour("2026-11-17", CouleurVigilance.JAUNE)), le16))
        // Même couleur, phénomènes différents : chaque jour garde les siens.
        assertEquals("Vigilance jaune aujourd'hui · vent violent\nVigilance jaune demain · vent violent, pluie-inondation, orages",
            titreVigilance(listOf(aujourdhui, demain), le16))
    }

    @Test
    fun plagesEnHeureDeParis() {
        val j = d.aSignaler(soirDu16).single()
        assertEquals("vent violent jusqu'à 8h et de 15h à 20h", j.aSignaler()[0].description())
        assertEquals("pluie-inondation jusqu'à 6h", j.aSignaler()[1].description())
        assertEquals("orages de 14h à 20h", j.aSignaler()[2].description())
    }

    @Test
    fun notificationDesJaune() {
        val n = notificationsVigilance(d, soirDu16, CouleurVigilance.JAUNE, emptySet()).single()
        assertEquals("vigilance:2026-11-17:jaune:1-2-3", n.cle)
        assertEquals("Vigilance jaune demain en Ille-et-Vilaine", n.titre)
        assertTrue(n.texte.startsWith("Vent violent jusqu'à 8h et de 15h à 20h ; pluie-inondation jusqu'à 6h ; orages de 14h à 20h. Soyez attentif"))
        assertTrue(n.texte.endsWith("Source : Météo-France, bulletin du 16/11 à 16h02."))
        assertTrue(notificationsVigilance(d, soirDu16, CouleurVigilance.JAUNE, setOf(n.cle)).isEmpty())
    }

    @Test
    fun seuilOrangeNeDeclenchePasSurDuJaune() {
        assertTrue(notificationsVigilance(d, soirDu16, CouleurVigilance.ORANGE, emptySet()).isEmpty())
    }

    @Test
    fun aggravationEnOrangePrevientDeNouveau() {
        val orange = d.copy(jours = d.jours.map { j ->
            j.copy(phenomenes = j.phenomenes.map { if (it.nom == "orages") it.copy(couleur = CouleurVigilance.ORANGE) else it })
        })
        val n = notificationsVigilance(orange, soirDu16, CouleurVigilance.ORANGE, setOf("vigilance:2026-11-17:jaune:1-2-3")).single()
        assertEquals("vigilance:2026-11-17:orange:3", n.cle)
        assertEquals("Vigilance orange demain en Ille-et-Vilaine", n.titre)
    }

    @Test
    fun finieApresLeDernierJour() {
        assertTrue(d.aSignaler(Instant.parse("2026-11-17T23:30:00Z")).isEmpty())
    }

    @Test
    fun couleurInconnueNeCassePasLeDecodage() {
        val f = JsonCesson.decodeFromString(FichierModule.serializer(DonneesVigilanceMeteo.serializer()),
            json.replace(Regex("\"couleur\": ?\"jaune\""), "\"couleur\": \"violette\""))
        assertTrue(f.donnees.aSignaler(soirDu16).isEmpty())
    }

    @Test
    fun controlesHorairesQuandLaVigilanceEstSuivie() {
        // 16/11 à 12h00 à Paris : avec la vigilance, prochain contrôle à 12h35 au lieu de 16h30.
        val midi = Instant.parse("2026-11-16T11:00:00Z")
        assertEquals(Instant.parse("2026-11-16T11:35:00Z"), prochainControleAir(midi, CONTROLES_AIR + CONTROLES_VIGILANCE))
        // Après 22h35 : le lendemain à 7h30.
        assertEquals(Instant.parse("2026-11-17T06:30:00Z"), prochainControleAir(Instant.parse("2026-11-16T21:40:00Z"),
            CONTROLES_AIR + CONTROLES_VIGILANCE))
        assertEquals(LocalTime.of(22, 35), CONTROLES_VIGILANCE.last())
    }
}
