package com.yogistudio.cesson.core

import com.yogistudio.cesson.core.donnees.avecParametre
import com.yogistudio.cesson.core.donnees.parametre
import com.yogistudio.cesson.core.donnees.resoudreUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** Les adresses construites avec Ktor doivent être celles qu'OkHttp construisait. */
class ReseauTest {
    private val bases = listOf(
        "https://www.ville-cesson-sevigne.fr/faire-un-signalement/",
        "https://cesson-pi.tail7e6f0d.ts.net/",
        "http://127.0.0.1:8000/",
        "https://exemple.fr/a/b/page?x=1#ancre",
    )
    private val liens = listOf(
        "manifest.json", "affiches/103.jpg", "/faire-un-signalement/#gf_1", "/faire-un-signalement/",
        "https://www.ville-cesson-sevigne.fr/?gf_page=upload", "?gf_page=upload", "../autre/", "./ici", "#gf_1", "",
        "//cdn.exemple.fr/x.js", "logos-associations/w4F7keZx5-20261105T101010.png", "/wp-admin/admin-ajax.php",
    )

    @Test
    fun `résolution des liens comme OkHttp`() {
        for (b in bases) for (l in liens) {
            val attendu = b.toHttpUrl().resolve(l)?.toString()
            assertEquals("$b + $l", attendu, resoudreUrl(b, l))
        }
    }

    @Test
    fun `paramètres de requête lus comme OkHttp les envoyait`() {
        val valeurs = listOf("nomarret=\"Cesson-Viasilva\"", "100", "depart", "Pôle d'échanges & co = 2+2", "061062c316d94cfe", "a b")
        for (v in valeurs) {
            val ktor = avecParametre("https://data.explore.star.fr/api/x/records", "where", v)
            val ok = "https://data.explore.star.fr/api/x/records".toHttpUrl().newBuilder().addQueryParameter("where", v).build()
            assertEquals(v, ok.queryParameter("where"), parametre(ktor, "where"))
            assertEquals(v, ok.queryParameter("where"), ktor.toHttpUrl().queryParameter("where"))
        }
    }
}
