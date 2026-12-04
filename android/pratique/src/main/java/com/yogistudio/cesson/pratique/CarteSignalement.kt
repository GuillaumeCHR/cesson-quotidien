package com.yogistudio.cesson.pratique

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Signaler un problème sur l'espace public : photo prise depuis l'app, position à coller dans le formulaire, puis
 * formulaire de la ville ou de Rennes Métropole selon le sujet. L'app n'envoie rien : la photo reste sur le
 * téléphone (dans ses photos depuis Android 10) et la position ne quitte la carte que si l'utilisateur la copie.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarteSignalement(
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val compact = LocalCompact.current
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var enAttente by rememberSaveable { mutableStateOf<String?>(null) }
    var vignette by remember { mutableStateOf<Bitmap?>(null) }
    var positionDemandee by rememberSaveable { mutableStateOf(false) }
    var copie by remember { mutableStateOf(false) }
    var sansAppareil by remember { mutableStateOf(false) }

    val prendre = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { reussie ->
        val uri = enAttente?.let(Uri::parse)
        if (reussie && uri != null) photo = uri.toString()
        else if (uri != null) PhotoSignalement.abandonner(context, uri)
        enAttente = null
    }
    fun photographier() {
        val uri = PhotoSignalement.nouvelle(context) ?: return
        enAttente = uri.toString()
        sansAppareil = false
        try { prendre.launch(uri) } catch (_: ActivityNotFoundException) {
            PhotoSignalement.abandonner(context, uri)
            enAttente = null
            sansAppareil = true
        }
    }
    LaunchedEffect(photo) {
        vignette = photo?.let { p -> withContext(Dispatchers.IO) { PhotoSignalement.miniature(context, Uri.parse(p)) } }
    }
    val lieu = position?.takeIf { positionDemandee }?.let(::texteLieu)

    CarteDonnee("Signaler un problème", Icons.Rounded.ReportProblem, modifier, repliable = false) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!compact) Text("Un jeu cassé, une branche tombée, un trou dans la chaussée, un lampadaire éteint : " +
                "prenez une photo, ajoutez votre position, puis envoyez-les par le formulaire du bon service.",
                style = MaterialTheme.typography.bodyMedium)

            // 1. Photo
            Etape("1. La photo")
            val image = vignette
            if (photo != null && image != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(image.asImageBitmap(), contentDescription = "Photo du signalement",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (PhotoSignalement.dansLesPhotos()) "Enregistrée dans vos photos, dossier CessonApp : " +
                            "joignez-la au formulaire (« Pièce jointe »)." else "Partagez-la vers le service concerné.",
                            style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { PhotoSignalement.partager(context, Uri.parse(photo), lieu) }) {
                                IconeTexte(Icons.Rounded.Share, "Partager")
                            }
                            TextButton(onClick = ::photographier) { IconeTexte(Icons.Rounded.PhotoCamera, "Reprendre") }
                        }
                    }
                }
            } else {
                Button(onClick = ::photographier) { IconeTexte(Icons.Rounded.PhotoCamera, "Prendre une photo") }
                if (sansAppareil) Text("Aucune application d'appareil photo sur ce téléphone.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            // 2. Lieu
            Etape("2. Le lieu")
            when {
                lieu != null -> {
                    Text(lieu.substringBefore(" — "), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Lieu du signalement", lieu))
                        copie = true
                    }) { IconeTexte(Icons.Rounded.ContentCopy, if (copie) "Copiée, à coller dans « Lieu »" else "Copier la position") }
                }
                rechercheEnCours -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Recherche de votre position…", style = MaterialTheme.typography.bodySmall)
                }
                else -> OutlinedButton(onClick = { positionDemandee = true; copie = false; onDemanderPosition() }) {
                    IconeTexte(Icons.Rounded.MyLocation, "Ajouter ma position")
                }
            }
            if (!compact && lieu == null) Text("Ou décrivez-le dans le formulaire : rue, numéro, repère proche.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // 3. Envoi
            Etape("3. L'envoi")
            ContenuFormulaires()
        }
    }
}

@Composable
private fun Etape(texte: String) {
    Text(texte, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

@Composable
private fun IconeTexte(icone: ImageVector, texte: String) {
    Icon(icone, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(texte)
}

/** Qui fait quoi : la ville (parcs, propreté, bâtiments) ou Rennes Métropole (voirie, éclairage, eau, déchets). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContenuFormulaires() {
    val uri = LocalUriHandler.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    val compact = LocalCompact.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (compact) "Ville : parcs, aires de jeux, propreté, plaques de rue." else
            "À la ville : parcs, espaces verts et aires de jeux, élagage, chemins piétons, bâtiments publics, plaques de rue, propreté.",
            style = MaterialTheme.typography.bodySmall)
        Lien("Signaler à la ville", principal = true) { ouvrir(URL_SIGNALEMENT_VILLE) }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(if (compact) "Métropole : voirie, éclairage, eau, déchets." else
            "À Rennes Métropole : voirie (trou, barrière, ralentisseur), éclairage public, eau et assainissement, déchets.",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Lien("Formulaire de la Métropole", principal = false) { ouvrir(URL_SIGNALEMENT_METROPOLE) }
            TextButton(onClick = { ouvrir("tel:0223621010") }) {
                Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("02 23 62 10 10")
            }
        }
        if (!compact) Text("Par téléphone : 8h30-17h30 en semaine, 9h-12h30 le samedi. Aussi par l'application « Ici Rennes ».",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
