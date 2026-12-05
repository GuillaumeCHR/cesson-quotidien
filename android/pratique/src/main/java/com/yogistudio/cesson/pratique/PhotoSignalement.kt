package com.yogistudio.cesson.pratique

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.FileProvider
import com.yogistudio.cesson.core.modele.Coord
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Photo d'un signalement. Depuis Android 10, elle est enregistrée dans les photos du téléphone (dossier
 * « Pictures/CessonApp ») : on la retrouve pour le guichet de la Métropole. Avant, elle reste dans le cache de l'app
 * et passe par le partage. Elle ne part vers la ville qu'avec un signalement envoyé depuis la carte.
 */
object PhotoSignalement {
    private const val DOSSIER = "CessonApp"
    private val NOM = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)

    fun dansLesPhotos(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** Emplacement où l'appareil photo écrira, ou null si le téléphone le refuse. */
    fun nouvelle(context: Context): Uri? = runCatching {
        val nom = "Signalement_${NOM.format(LocalDateTime.now())}.jpg"
        if (dansLesPhotos()) {
            val valeurs = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, nom)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$DOSSIER")
            }
            context.contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), valeurs)
        } else {
            val dossier = File(context.cacheDir, "signalements").apply { mkdirs() }
            // Une seule photo à la fois dans le cache : les précédentes ne servent plus.
            dossier.listFiles()?.forEach { it.delete() }
            FileProvider.getUriForFile(context, "${context.packageName}.photos", File(dossier, nom))
        }
    }.getOrNull()

    /** Prise de vue annulée : l'emplacement réservé dans les photos est rendu. */
    fun abandonner(context: Context, uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /** Vignette pour la carte (quelques centaines de pixels), ou null si la photo est illisible. */
    fun miniature(context: Context, uri: Uri, cote: Int = 480): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Tient compte de l'orientation enregistrée par l'appareil photo.
            context.contentResolver.loadThumbnail(uri, Size(cote, cote), null)
        } else {
            val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bornes) }
            var echelle = 1
            while (maxOf(bornes.outWidth, bornes.outHeight) / (echelle * 2) >= cote) echelle *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = echelle }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }
    }.getOrNull()

    /** Contenu JPEG de la photo, pour l'envoi à la ville ; null si elle est illisible. */
    fun lire(context: Context, uri: Uri): ByteArray? =
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()

    /** Partage de la photo (courriel, messagerie, application « Ici Rennes »…), avec le lieu en texte s'il est connu. */
    fun partager(context: Context, uri: Uri, lieu: String?) {
        val envoi = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (lieu != null) putExtra(Intent.EXTRA_TEXT, lieu)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(envoi, "Partager la photo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Lieu à coller dans le formulaire : coordonnées et lien vers la carte OpenStreetMap, au mètre près. */
fun texteLieu(c: Coord): String {
    val lat = "%.5f".format(Locale.ROOT, c.lat)
    val lon = "%.5f".format(Locale.ROOT, c.lon)
    return "Position GPS : $lat, $lon — https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=19/$lat/$lon"
}
