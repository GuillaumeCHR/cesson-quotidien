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
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.LocalToutVoir
import com.yogistudio.cesson.core.ui.LocalCompact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.yogistudio.cesson.core.preferences.CoordonneesSignalement
import kotlinx.coroutines.launch

/**
 * Signaler un problème sur l'espace public : photo prise depuis l'app, lieu (position GPS ajoutée d'un geste), puis
 * envoi direct par le formulaire en ligne de la ville, rempli ici. Photo, lieu et coordonnées partent du téléphone
 * vers le site de la ville seulement, quand la personne appuie sur « Envoyer ». Pour ce qui relève de Rennes Métropole
 * (voirie, éclairage, eau, déchets), la carte renvoie vers son guichet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarteSignalement(
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    envoi: EnvoiSignalement,
    coordonnees: CoordonneesSignalement?,
    retenirCoordonnees: suspend (CoordonneesSignalement?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val compact = LocalCompact.current
    val portee = rememberCoroutineScope()
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var enAttente by rememberSaveable { mutableStateOf<String?>(null) }
    var vignette by remember { mutableStateOf<Bitmap?>(null) }
    var positionDemandee by rememberSaveable { mutableStateOf(false) }
    var sansAppareil by remember { mutableStateOf(false) }

    var objet by rememberSaveable { mutableStateOf<String?>(null) }
    var description by rememberSaveable { mutableStateOf("") }
    var lieu by rememberSaveable { mutableStateOf("") }
    var prenom by rememberSaveable { mutableStateOf("") }
    var nom by rememberSaveable { mutableStateOf("") }
    var courriel by rememberSaveable { mutableStateOf("") }
    var telephone by rememberSaveable { mutableStateOf("") }
    var retenir by rememberSaveable { mutableStateOf(true) }
    var modifierCoordonnees by rememberSaveable { mutableStateOf(false) }
    var accord by rememberSaveable { mutableStateOf(false) }
    var envoiEnCours by remember { mutableStateOf(false) }
    var resultat by remember { mutableStateOf<ResultatEnvoi?>(null) }

    // Coordonnées retenues : elles remplissent les champs encore vides.
    LaunchedEffect(coordonnees) {
        val c = coordonnees ?: return@LaunchedEffect
        if (prenom.isBlank()) prenom = c.prenom
        if (nom.isBlank()) nom = c.nom
        if (courriel.isBlank()) courriel = c.courriel
        if (telephone.isBlank()) telephone = c.telephone
    }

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
    // Position arrivée après « Ajouter ma position » : elle s'ajoute au lieu, sans effacer ce qui y est écrit.
    val gps = position?.takeIf { positionDemandee }?.let(::texteLieu)
    LaunchedEffect(gps) {
        if (gps != null && !lieu.contains(gps)) lieu = if (lieu.isBlank()) gps else "${lieu.trimEnd()}\n$gps"
    }

    fun nouveauSignalement() {
        photo = null; vignette = null; objet = null; description = ""; lieu = ""
        positionDemandee = false; accord = false; resultat = null
    }
    val coordonneesCompletes = prenom.isNotBlank() && nom.isNotBlank() && courrielValide(courriel)
    val pret = objet != null && description.isNotBlank() && lieu.isNotBlank() && coordonneesCompletes && accord

    fun envoyer() {
        val s = Signalement(objet ?: return, description.trim(), lieu.trim(), prenom.trim(), nom.trim(), courriel.trim(),
            telephone.trim())
        envoiEnCours = true
        resultat = null
        portee.launch {
            val octets = photo?.let { p ->
                withContext(Dispatchers.IO) { PhotoSignalement.lire(context, Uri.parse(p)) }
            }
            val r = envoi.envoyer(s, octets)
            if (r is ResultatEnvoi.Envoye) {
                retenirCoordonnees(if (retenir) CoordonneesSignalement(s.prenom, s.nom, s.courriel, s.telephone) else null)
                modifierCoordonnees = false
            }
            resultat = r
            envoiEnCours = false
        }
    }

    // La carte présente le service ; le formulaire s'ouvre en écran plein (« Faire un signalement »), où il garde
    // tout ce qui a été saisi (l'état est tenu ici, hors de la carte).
    val uriCarte = LocalUriHandler.current
    CarteDonnee("Signaler un problème", Icons.Rounded.ReportProblem, modifier) {
        val envoye = resultat as? ResultatEnvoi.Envoye
        if (envoye != null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Signalement envoyé à la ville", style = MaterialTheme.typography.titleSmall)
                }
                Text(envoye.message, style = MaterialTheme.typography.bodyMedium)
                Text("La réponse arrivera à $courriel.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = ::nouveauSignalement) { Text("Nouveau signalement") }
            }
            return@CarteDonnee
        }
        if (!LocalPleinEcran.current) {
            val brouillon = photo != null || description.isNotBlank() || lieu.isNotBlank()
            val toutVoir = LocalToutVoir.current
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
                Text(if (compact) "Un problème dans la ville ? La ville le reçoit directement." else
                    "Un jeu cassé, une branche tombée, un trottoir sale, une plaque de rue abîmée : décrivez-le, " +
                        "photo à l'appui, la ville reçoit votre signalement directement.",
                    style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { toutVoir?.invoke() }) {
                        IconeTexte(Icons.Rounded.ReportProblem, if (brouillon) "Reprendre mon signalement" else "Faire un signalement")
                    }
                    if (!compact) TextButton(onClick = { runCatching { uriCarte.openUri(URL_SIGNALEMENT_METROPOLE) } }) {
                        Text("Voirie, éclairage : la Métropole")
                    }
                }
            }
            return@CarteDonnee
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Un jeu cassé, une branche tombée, un trottoir sale, une plaque de rue abîmée : " +
                "décrivez-le ici, la ville reçoit votre signalement directement.",
                style = MaterialTheme.typography.bodyMedium)

            // 1. Photo
            Etape("1. La photo (facultative)")
            val image = vignette
            if (photo != null && image != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(image.asImageBitmap(), contentDescription = "Photo du signalement",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Jointe au signalement.", style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = ::photographier) { IconeTexte(Icons.Rounded.PhotoCamera, "Reprendre") }
                            TextButton(onClick = { photo = null; vignette = null }) { IconeTexte(Icons.Rounded.Close, "Retirer") }
                        }
                    }
                }
            } else {
                OutlinedButton(onClick = ::photographier) { IconeTexte(Icons.Rounded.PhotoCamera, "Prendre une photo") }
                if (sansAppareil) Text("Aucune application d'appareil photo sur ce téléphone.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            // 2. Le problème
            Etape("2. Le problème")
            ChoixObjet(objet) { objet = it }
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), minLines = 3,
                label = { Text("Décrivez le problème") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))

            // 3. Lieu
            Etape("3. Le lieu")
            OutlinedTextField(lieu, { lieu = it }, Modifier.fillMaxWidth(), minLines = 2,
                label = { Text("Indiquez le lieu") },
                placeholder = { Text("Rue, numéro, repère proche") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            when {
                rechercheEnCours -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Recherche de votre position…", style = MaterialTheme.typography.bodySmall)
                }
                gps == null || !lieu.contains(gps) -> TextButton(onClick = { positionDemandee = true; onDemanderPosition() }) {
                    IconeTexte(Icons.Rounded.MyLocation, "Ajouter ma position")
                }
            }

            // 4. Coordonnées
            Etape("4. Vos coordonnées")
            if (coordonnees != null && coordonneesCompletes && !modifierCoordonnees) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$prenom $nom · $courriel", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { modifierCoordonnees = true }) { Text("Modifier") }
                }
            } else {
                Text("La ville les demande pour vous répondre.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(prenom, { prenom = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text("Prénom") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
                    OutlinedTextField(nom, { nom = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text("Nom") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
                }
                OutlinedTextField(courriel, { courriel = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Courriel") },
                    isError = courriel.isNotBlank() && !courrielValide(courriel),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
                OutlinedTextField(telephone, { telephone = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Téléphone (facultatif)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done))
                CaseACocher(retenir, { retenir = it }, "Retenir sur ce téléphone pour les prochains signalements")
            }

            // 5. Envoi
            CaseACocher(accord, { accord = it },
                "J'accepte que mes données personnelles soient utilisées par la ville pour mener à bien ma demande.")
            val uri = LocalUriHandler.current
            TextButton(onClick = { runCatching { uri.openUri(URL_CONFIDENTIALITE_VILLE) } }) {
                Text("Politique de confidentialité de la ville", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = ::envoyer, enabled = pret && !envoiEnCours) {
                if (envoiEnCours) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Envoi en cours…")
                } else IconeTexte(Icons.AutoMirrored.Rounded.Send, "Envoyer à la ville")
            }
            when (val r = resultat) {
                is ResultatEnvoi.Refuse -> r.messages.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                is ResultatEnvoi.Erreur -> Text("${r.raison} Votre signalement n'est pas parti : réessayez.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                ResultatEnvoi.FormulaireChange -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Le formulaire de la ville a changé et l'app ne sait plus l'envoyer. Passez par le site : " +
                        "votre texte et le lieu sont copiés, à coller.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Lien("Formulaire de la ville", principal = false) {
                        copier(context, "Signalement", "${description.trim()}\n\nLieu : ${lieu.trim()}")
                        runCatching { uri.openUri(URL_SIGNALEMENT_VILLE) }
                    }
                }
                else -> {}
            }
            Text("Rien ne passe par nous : l'app envoie directement au site de la ville.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ContenuMetropole(photo?.let(Uri::parse), lieu.takeIf { it.isNotBlank() })
        }
    }
}

private fun courrielValide(c: String) = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(c.trim())

private fun copier(context: android.content.Context, titre: String, texte: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(titre, texte))
}

/** Liste des objets du formulaire de la ville. */
@Composable
private fun ChoixObjet(choisi: String?, onChoix: (String) -> Unit) {
    var ouvert by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { ouvert = true }, modifier = Modifier.fillMaxWidth()) {
            Text(choisi ?: "Choisir le sujet", modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = ouvert, onDismissRequest = { ouvert = false }) {
            OBJETS_VILLE.forEach { o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { onChoix(o); ouvert = false })
            }
        }
    }
}

@Composable
private fun CaseACocher(coche: Boolean, onChange: (Boolean) -> Unit, texte: String) {
    Row(
        Modifier.fillMaxWidth().toggleable(coche, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(coche, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(texte, style = MaterialTheme.typography.bodySmall)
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

/** Voirie, éclairage, eau, déchets : Rennes Métropole, par son guichet en ligne, son téléphone ou en partageant la photo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContenuMetropole(photo: Uri?, lieu: String?) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val compact = LocalCompact.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Voirie, éclairage, eau, déchets ?", style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() })
        Text(if (compact) "C'est Rennes Métropole, par son propre guichet." else
            "Un trou dans la chaussée, une barrière, un lampadaire éteint, une fuite, un bac de collecte : c'est Rennes " +
                "Métropole, par son propre guichet." +
                if (photo != null && PhotoSignalement.dansLesPhotos()) " Votre photo est dans vos photos, dossier CessonApp." else "",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Lien("Guichet de la Métropole", principal = false) {
                if (lieu != null) copier(context, "Lieu du signalement", lieu)
                ouvrir(URL_SIGNALEMENT_METROPOLE)
            }
            TextButton(onClick = { ouvrir("tel:0223621010") }) {
                Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("02 23 62 10 10")
            }
            if (photo != null) TextButton(onClick = { PhotoSignalement.partager(context, photo, lieu) }) {
                IconeTexte(Icons.Rounded.Share, "Partager la photo")
            }
        }
        if (!compact) Text("Par téléphone : 8h30-17h30 en semaine, 9h-12h30 le samedi. Le lieu saisi est copié en ouvrant le guichet.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
