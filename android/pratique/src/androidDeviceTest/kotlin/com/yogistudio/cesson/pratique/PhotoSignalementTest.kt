package com.yogistudio.cesson.pratique

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs

/**
 * Photo envoyée avec un signalement, sur un vrai téléphone : le décodage JPEG et l'EXIF n'existent pas dans les tests sur
 * ordinateur. Les images sont fabriquées ici, dans le cache de l'app de test ; rien n'est envoyé.
 */
class PhotoSignalementTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fichier = File(context.cacheDir, "essai_signalement.jpg")

    @After
    fun effacer() {
        fichier.delete()
    }

    /** JPEG telle que le capteur l'enregistre : coin haut gauche rouge, haut droit vert, bas bleu ; EXIF complet. */
    private fun photo(largeur: Int, hauteur: Int, sens: Int): Uri {
        val image = Bitmap.createBitmap(largeur, hauteur, Bitmap.Config.RGB_565)
        val toile = Canvas(image)
        val (l, h) = largeur / 2f to hauteur / 2f
        toile.drawColor(Color.BLUE)
        toile.drawRect(0f, 0f, l, h, Paint().apply { color = Color.RED })
        toile.drawRect(l, 0f, largeur.toFloat(), h, Paint().apply { color = Color.GREEN })
        fichier.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        image.recycle()
        ExifInterface(fichier.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, sens.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "48/1,7/1,16/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "1/1,36/1,13/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "W")
            setAttribute(ExifInterface.TAG_MODEL, "Telephone d'essai")
            setAttribute(ExifInterface.TAG_DATETIME, "2026:12:28 10:00:00")
            saveAttributes()
        }
        return Uri.fromFile(fichier)
    }

    private fun lire(uri: Uri): ByteArray = PhotoSignalement.lire(context, uri).also { assertNotNull("photo illisible", it) }!!

    private fun decoder(octets: ByteArray): Bitmap = BitmapFactory.decodeByteArray(octets, 0, octets.size)

    private fun Bitmap.couleur(droite: Boolean, bas: Boolean): String {
        val c = getPixel(if (droite) width * 3 / 4 else width / 4, if (bas) height * 3 / 4 else height / 4)
        return listOf("rouge" to Color.red(c), "vert" to Color.green(c), "bleu" to Color.blue(c)).maxBy { it.second }.first
    }

    @Test
    fun sansLieuNiDateNiModele() {
        val uri = photo(4000, 3000, ExifInterface.ORIENTATION_ROTATE_90)
        // L'originale porte bien ces données : sans cela, le test ne prouverait rien.
        val avant = ExifInterface(fichier.path)
        assertTrue(avant.getLatLong(FloatArray(2)))
        assertEquals("Telephone d'essai", avant.getAttribute(ExifInterface.TAG_MODEL))
        val originale = fichier.readBytes()

        val octets = lire(uri)
        val apres = ExifInterface(ByteArrayInputStream(octets))
        assertFalse(apres.getLatLong(FloatArray(2)))
        for (champ in listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME))
            assertNull(champ, apres.getAttribute(champ))
        val texte = String(octets, Charsets.ISO_8859_1)
        assertFalse("bloc EXIF présent", texte.contains("Exif\u0000"))
        assertFalse(texte.contains("Telephone d'essai"))
        assertTrue("originale modifiée", originale.contentEquals(fichier.readBytes()))
    }

    /** Pour chaque sens EXIF (1 à 8) : où doivent arriver les coins haut gauche (rouge) et haut droit (vert) du capteur. */
    @Test
    fun droiteDansLesHuitSens() {
        val hg = false to false; val hd = true to false; val bg = false to true; val bd = true to true
        val attendus = mapOf(1 to (hg to hd), 2 to (hd to hg), 3 to (bd to bg), 4 to (bg to bd),
            5 to (hg to bg), 6 to (hd to bd), 7 to (bd to hd), 8 to (bg to hg))
        for ((sens, coins) in attendus) {
            val image = decoder(lire(photo(3000, 2000, sens)))
            val couchee = sens <= 4
            assertEquals("sens $sens", 2048, maxOf(image.width, image.height))
            assertEquals("sens $sens", couchee, image.width > image.height)
            assertTrue("sens $sens : proportions", abs(minOf(image.width, image.height) - 1365) <= 2)
            assertEquals("sens $sens", "rouge", image.couleur(coins.first.first, coins.first.second))
            assertEquals("sens $sens", "vert", image.couleur(coins.second.first, coins.second.second))
        }
    }

    @Test
    fun cinquanteMegapixels() {
        val image = decoder(lire(photo(8160, 6144, ExifInterface.ORIENTATION_ROTATE_90)))
        assertEquals(2048, image.height)
        assertTrue("${image.width}", abs(image.width - 1542) <= 2)
        assertEquals("rouge", image.couleur(droite = true, bas = false))
    }

    @Test
    fun petitePhotoPasAgrandie() {
        val image = decoder(lire(photo(800, 600, ExifInterface.ORIENTATION_NORMAL)))
        assertEquals(800 to 600, image.width to image.height)
    }

    @Test
    fun illisible() {
        assertNull(PhotoSignalement.lire(context, Uri.fromFile(File(context.cacheDir, "absente.jpg"))))
        fichier.writeText("ceci n'est pas une photo")
        assertNull(PhotoSignalement.lire(context, Uri.fromFile(fichier)))
    }
}
