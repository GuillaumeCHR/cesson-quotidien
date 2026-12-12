package com.yogistudio.cesson.core

import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.donnees.ResultatRafraichissement
import com.yogistudio.cesson.core.modele.Etat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import com.yogistudio.cesson.core.donnees.DossierFichiers
import com.yogistudio.cesson.core.donnees.clientHttp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DepotModulesTest {
    @get:Rule val dossier = TemporaryFolder()
    private val serveur = MockWebServer()

    @Serializable data class D(val n: Int)

    @Before fun demarrer() = serveur.start()
    @After fun arreter() = serveur.close()

    private fun manifest(version: String, etat: String = "ok", recupere: String = "2026-11-14T22:56:00Z") = """
        {"version_schema":1,"genere_le":"$recupere","modules":{"m":{"fichier":"m.json","version":"$version",
         "recupere_le":"$recupere","valide_jusqu_a":"2026-11-15T23:30:00Z","etat":"$etat"}}}"""

    private fun module(n: Int) = """
        {"module":"m","version_schema":1,"champ_futur":true,
         "meta":{"source":"S","licence":"L","recupere_le":"2026-11-14T22:56:00Z","valide_jusqu_a":"2026-11-15T23:30:00Z","etat":"ok"},
         "donnees":{"n":$n}}"""

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    private fun depot() = DepotModules(serveur.url("/").toString(), DossierFichiers(dossier.root), clientHttp(OkHttpClient()))

    @Test
    fun telechargeSeulementLesModulesQuiOntChange() = runTest {
        val depot = depot()
        serveur.enqueue(ok(manifest("v1")))
        serveur.enqueue(ok(module(1)))
        assertEquals(ResultatRafraichissement.Reussi(listOf("m")), depot.rafraichir())

        // Même version, collecte plus récente : seul le manifest est relu, la fraîcheur suit.
        serveur.enqueue(ok(manifest("v1", recupere = "2026-11-15T06:05:00Z")))
        assertEquals(ResultatRafraichissement.Reussi(emptyList()), depot.rafraichir())
        assertEquals(3, serveur.requestCount)
        val e = depot.suivre("m", D.serializer()).first() as EtatModule.Disponible
        assertEquals(1, e.fichier.donnees.n)
        assertEquals("2026-11-15T06:05:00Z", e.fraicheur.recupereLe.toString())
    }

    @Test
    fun unModuleEnCacheHttpNePassePasPourSaNouvelleVersion() = runTest {
        // Le serveur autorisait deux minutes de cache : juste après une collecte, le manifest frais annonçait v2 mais
        // le cache HTTP resservait l'ancien module, gardé ensuite sous le numéro v2 (cinéma du 29/11/2026).
        val client = OkHttpClient.Builder().cache(Cache(dossier.newFolder("http"), 1024 * 1024)).build()
        val depot = DepotModules(serveur.url("/").toString(), DossierFichiers(dossier.root), clientHttp(client))
        fun enCache(body: String) = MockResponse.Builder().code(200).addHeader("Cache-Control", "public, max-age=120").body(body).build()
        serveur.enqueue(enCache(manifest("v1")))
        serveur.enqueue(enCache(module(1)))
        depot.rafraichir()
        serveur.enqueue(enCache(manifest("v2")))
        serveur.enqueue(enCache(module(2)))
        assertEquals(ResultatRafraichissement.Reussi(listOf("m")), depot.rafraichir())
        assertEquals(2, (depot.suivre("m", D.serializer()).first() as EtatModule.Disponible).fichier.donnees.n)
        assertEquals(4, serveur.requestCount)
    }

    @Test
    fun horsConnexionLeCacheResteDisponibleEtMarquePerime() = runTest {
        serveur.enqueue(ok(manifest("v1", etat = "perime")))
        serveur.enqueue(ok(module(7)))
        depot().rafraichir()

        // Nouveau démarrage de l'app, sans réseau.
        serveur.close()
        val depot = depot()
        depot.chargerCache()
        assertTrue(depot.rafraichir() is ResultatRafraichissement.Echec)
        val e = depot.suivre("m", D.serializer()).first() as EtatModule.Disponible
        assertEquals(7, e.fichier.donnees.n)
        assertEquals(Etat.PERIME, e.fraicheur.etat)
    }

    @Test
    fun unFichierIllisibleNEcrasePasLaVersionValide() = runTest {
        val depot = depot()
        serveur.enqueue(ok(manifest("v1")))
        serveur.enqueue(ok(module(1)))
        depot.rafraichir()
        serveur.enqueue(ok(manifest("v2")))
        serveur.enqueue(ok("<html>erreur</html>"))
        depot.rafraichir()
        val e = depot.suivre("m", D.serializer()).first() as EtatModule.Disponible
        assertEquals(1, e.fichier.donnees.n)
    }
}
