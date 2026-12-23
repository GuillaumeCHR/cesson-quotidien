package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Fichier produit par le backend le 18 déc. 2026 (tracés © les contributeurs d'OpenStreetMap, ODbL). */
class BaladesTest {
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesBalades.serializer()),
        File("src/androidHostTest/resources/balades.json").readText()).donnees.balades

    @Test
    fun resumes() {
        assertEquals(11, d.size)
        assertEquals("12 km · environ 2 h 30", d.first { it.id == "parcs-et-jardins" }.resume())
        assertEquals("9,5 km · environ 2 h 20", d.first { it.id == "petit-pelerin" }.resume())
        assertEquals("1,1 km · environ 15 min", d.first { it.id == "dezerseul-1100" }.resume())
        assertEquals(listOf("cote-jardin", "vilaine-amont"), d.filter { it.mode == ModeBalade.VELO }.map { it.id })
        assertTrue(d.all { it.traces.isNotEmpty() })
    }

    @Test
    fun gpxLisible() {
        val b = d.first { it.id == "cote-jardin" }.copy(nom = "Côté <jardin> & \"Vilaine\"")
        val x = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(b.gpx().toByteArray()))
        assertEquals(b.nom, x.getElementsByTagName("name").item(0).textContent)
        assertEquals(b.traces.size, x.getElementsByTagName("trkseg").length)
        assertEquals(b.traces.sumOf { it.size }, x.getElementsByTagName("trkpt").length)
        val p = x.getElementsByTagName("trkpt").item(0).attributes
        assertTrue(p.getNamedItem("lat").nodeValue.toDouble() in 48.0..48.3 && p.getNamedItem("lon").nodeValue.toDouble() in -1.7..-1.5)
    }
}
