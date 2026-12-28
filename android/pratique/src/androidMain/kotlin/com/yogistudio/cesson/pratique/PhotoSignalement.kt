package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDateTime
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.FileProvider
import com.yogistudio.cesson.core.modele.Coord
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * Photo d'un signalement. Depuis Android 10, elle est enregistrée dans les photos du téléphone (dossier
 * « Pictures/CessonApp ») : on la retrouve pour le guichet de la Métropole. Avant, elle reste dans le cache de l'app
 * et passe par le partage. Elle ne part vers la ville qu'avec un signalement envoyé depuis la carte.
 */
object PhotoSignalement {
    private const val DOSSIER = "CessonApp"

    /** Côté le plus long de la photo envoyée, en pixels, comme sur iPhone : bien assez lisible, et légère en 4G. */
    private const val COTE_MAX = 2048
    private val NOM = FormatFr("yyyyMMdd_HHmmss")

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

    /**
     * Photo à envoyer à la ville : redessinée droite et réduite, comme sur iPhone. L'image redessinée ne porte ni lieu, ni
     * date, ni modèle de téléphone (EXIF) : la ville ne reçoit que ce qui est écrit dans le formulaire. L'originale, dans
     * les photos du téléphone, n'est pas touchée. Null si elle est illisible : jamais l'originale à la place.
     */
    fun lire(context: Context, uri: Uri): ByteArray? = runCatching {
        fun <T> ouvrir(bloc: (InputStream) -> T): T = context.contentResolver.openInputStream(uri)!!.use(bloc)
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ouvrir { BitmapFactory.decodeStream(it, null, bornes) }
        val cote = maxOf(bornes.outWidth, bornes.outHeight)
        // Première réduction dès la lecture, pour ne pas charger 50 mégapixels en mémoire.
        var pas = 1
        while (cote / (pas * 2) >= COTE_MAX) pas *= 2
        val image = ouvrir { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = pas }) }!!
        val sens = ouvrir { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        val echelle = minOf(1f, COTE_MAX.toFloat() / maxOf(image.width, image.height))
        val redresser = Matrix().apply {
            postScale(echelle, echelle)
            when (sens) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            }
        }
        val droite = Bitmap.createBitmap(image, 0, 0, image.width, image.height, redresser, true)
        ByteArrayOutputStream().also { check(droite.compress(Bitmap.CompressFormat.JPEG, 85, it)) }.toByteArray()
    }.getOrNull()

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
