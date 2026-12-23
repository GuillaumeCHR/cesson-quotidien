package com.yogistudio.cesson.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.LocalInfosApp
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Water
import androidx.compose.material.icons.rounded.AccountBalance
import com.yogistudio.cesson.actus.CANAL_CESSON_ENTRAIDE
import com.yogistudio.cesson.actus.CANAL_WHATSAPP_VILLE
import com.yogistudio.cesson.actus.Canal
import com.yogistudio.cesson.actus.LiensCanaux
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.ui.intro.CessonAppLogotype
import com.yogistudio.cesson.ui.intro.YogiStudioLogo
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.sp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.donnees.Fraicheur
import com.yogistudio.cesson.core.signalement.ContexteSignalement
import com.yogistudio.cesson.core.signalement.LocalSignaleur
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LigneFraicheur
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.rememberMaintenant
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonElement

// --- Onglets dont les modules arrivent aux étapes suivantes ----------------------------------



// --- Sources et licences ---------------------------------------------------------------------

private class JeuDetaille(val module: String, val producteur: String, val intitule: String, val url: String, val licence: String)

/**
 * Jeux de données précis des cartes Maladies virales et Délibérations : intitulé, lien et licence exacts (métadonnées
 * d'Odissé et de data.gouv.fr, vérifiées le 13/12/2026). Chacun remplace, dans la liste, la ligne générale de son module.
 */
private val JEUX_DETAILLES = listOf(
    JeuDetaille("epidemies", "Santé publique France (Odissé, réseau OSCOUR®)", "Grippe : Passages aux urgences et Actes SOS Médecins (Département)",
        "https://odisse.santepubliquefrance.fr/explore/dataset/grippe-passages-aux-urgences-et-actes-sos-medecins-departement/information/",
        "Licence Ouverte 2.0"),
    JeuDetaille("epidemies", "Santé publique France (Odissé, réseau OSCOUR®)", "COVID-19 : Passages aux urgences et Actes SOS Médecins (Département)",
        "https://odisse.santepubliquefrance.fr/explore/dataset/covid-19-passages-aux-urgences-et-actes-sos-medecins-departement/information/",
        "Licence Ouverte 2.0"),
    JeuDetaille("epidemies", "Santé publique France (Odissé, SUM'eau)", "SUM'eau : Surveillance du COVID-19 dans les eaux usées",
        "https://odisse.santepubliquefrance.fr/explore/dataset/sum-eau-indicateurs/information/", "Licence Ouverte 2.0"),
    JeuDetaille("deliberations", "Mégalis Bretagne, via data.gouv.fr", "Délibérations des organismes adhérents de Mégalis Bretagne",
        "https://www.data.gouv.fr/datasets/deliberations-des-organismes-adherents-de-megalis-bretagne", "Licence Ouverte 2.0"),
    JeuDetaille("velo", "Rennes Métropole", "Parkings vélos sur Rennes Métropole",
        "https://data.rennesmetropole.fr/explore/dataset/parkings_velos_sur_rennes_metropole/", "ODbL"),
    JeuDetaille("velo", "Rennes Métropole", "Stations de réparation et gonflage pour vélo sur Rennes Métropole",
        "https://data.rennesmetropole.fr/explore/dataset/stations-reparation-velo/", "ODbL"),
    JeuDetaille("velo", "Rennes Métropole", "Aménagements cyclables sur Rennes Métropole",
        "https://data.rennesmetropole.fr/explore/dataset/amenagement_cyclable/", "ODbL"),
    JeuDetaille("balades", "Contributeurs d'OpenStreetMap", "Tracés des balades à pied et à vélo",
        "https://www.openstreetmap.org/copyright", "ODbL"),
    JeuDetaille("balades", "Ville de Cesson-Sévigné", "Randonnée pédestre et course à pied : départs et distances",
        "https://www.ville-cesson-sevigne.fr/transitions/randonnee-pedestre-et-course-a-pieds/", "Informations publiques de la Ville"),
)

private class LigneSource(
    val cle: String, val titre: String, val producteur: String?, val licence: String, val fraicheur: Fraicheur, val url: String?,
)

/** Liste les jeux de données réellement reçus, avec leur source, leur licence et leur fraîcheur. */
@Composable
fun EcranSources(app: ServicesCesson) {
    val manifest by app.depot.manifest.collectAsStateWithLifecycle()
    val modules = manifest?.modules?.keys?.sorted().orEmpty()
    val etats by remember(modules) {
        if (modules.isEmpty()) flowOf(emptyList())
        else combine(modules.map { app.depot.suivre(it, JsonElement.serializer()) }) { it.toList() }
    }.collectAsStateWithLifecycle(emptyList())
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current

    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Text(
                "Les données proviennent de sources publiques, sauf les passages des food trucks, repris avec l'accord de " +
                    "HelloTrucks. Chacune est citée avec sa licence. " +
                    "Les fichiers dérivés de données sous ODbL sont eux-mêmes diffusés sous ODbL.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (etats.isEmpty()) {
            item { Text("Aucune donnée reçue pour l'instant.", Modifier.padding(16.dp)) }
        }
        // Une ligne par source : la qualité de l'air, les pollens et les épisodes de pollution viennent tous d'Atmo.
        // Maladies virales et délibérations : une ligne par jeu de données, avec son intitulé exact.
        val lignes = etats.filterIsInstance<EtatModule.Disponible<JsonElement>>().distinctBy { it.fichier.meta.source }
            .flatMap { e ->
                val meta = e.fichier.meta
                val jeux = JEUX_DETAILLES.filter { it.module == e.fichier.module }
                if (jeux.isEmpty()) listOf(LigneSource(e.fichier.module, meta.source, null, meta.licence, e.fraicheur, meta.urlSource))
                else jeux.map { LigneSource("${it.module}|${it.url}", it.intitule, it.producteur, it.licence, e.fraicheur, it.url) }
            }
        items(lignes, key = { it.cle }) { l ->
            ListItem(
                headlineContent = { Text(l.titre) },
                supportingContent = {
                    Column {
                        l.producteur?.let { Text(it) }
                        Text("Licence : ${l.licence}")
                        LigneFraicheur(l.fraicheur, maintenant)
                    }
                },
                trailingContent = l.url?.let { url ->
                    { IconButtonLien(url) { uri.openUri(url) } }
                },
            )
            HorizontalDivider()
        }
        item {
            // Fiches des films : logo et mention exigés par les conditions de l'API TMDB.
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Fiches des films", style = MaterialTheme.typography.titleSmall)
                Image(LogoTmdb, contentDescription = "Logo de The Movie Database (TMDB)",
                    modifier = Modifier.height(14.dp))
                Text("Affiches, synopsis, réalisation et distribution : The Movie Database (TMDB). This product uses the " +
                    "TMDB API but is not endorsed or certified by TMDB. Liens Wikipédia et Allociné : Wikidata (CC0). " +
                    "Le serveur de l'app récupère fiches et affiches : votre téléphone ne contacte jamais TMDB.\n\n" +
                    "Vignettes des spectacles : OpenAgenda (Ville de Cesson-Sévigné), avec le crédit de chaque photo, " +
                    "récupérées de la même façon.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
        item {
            Text(
                "Prochains passages du métro et des bus : STAR (Rennes Métropole, Keolis Rennes), en temps réel, " +
                    "sous licence ODbL. L'app les demande directement à STAR, comme l'occupation du parc relais.\n\n" +
                    "Vigilance météo : Source : Météo-France (vigilance.meteofrance.fr), sous Licence Ouverte Etalab 2.0. " +
                    "La date du bulletin de Météo-France est indiquée avec chaque vigilance.\n\n" +
                    "Carte de Cesson : © les contributeurs d'OpenStreetMap (ODbL). Tuiles de la Fondation OpenStreetMap, " +
                    "relayées et gardées en cache par le serveur de l'app : OpenStreetMap ne voit pas les utilisateurs.\n\n" +
                    "Polices Atkinson Hyperlegible et Roboto Flex, sous licence SIL Open Font License 1.1.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun IconButtonLien(url: String, onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Ouvrir la source $url")
    }
}

// --- À propos --------------------------------------------------------------------------------

private val CANAUX_OFFICIELS = listOf(
    Canal("Ville de Cesson-Sévigné", "Le site officiel de la mairie.", "https://www.ville-cesson-sevigne.fr/",
        icone = Icons.Rounded.AccountBalance),
    Canal("Vigicrues", "La vigilance crues officielle de l'État.", "https://www.vigicrues.gouv.fr/", icone = Icons.Rounded.Water),
    Canal("FR-Alert", "Le système d'alerte des populations sur le téléphone.", "https://fr-alert.gouv.fr/",
        icone = Icons.Rounded.Campaign),
    Canal("STAR", "Le réseau de bus et de métro de Rennes Métropole.", "https://www.star.fr/", icone = Icons.Rounded.DirectionsBus),
    Canal("SNCF / TER BreizhGo", "Les trains régionaux de Bretagne.", "https://www.ter.sncf.com/bretagne", icone = Icons.Rounded.Train),
)

const val URL_CODE_SOURCE = "https://github.com/GuillaumeCHR/cesson-quotidien"
const val URL_VERSION_WEB = "https://guillaumechr.github.io/cesson-quotidien/"
const val URL_CONFIDENTIALITE = "https://guillaumechr.github.io/cesson-quotidien-site/confidentialite.html"

@Composable
fun EcranAPropos(onVosIdees: () -> Unit) {
    val uri = LocalUriHandler.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CessonAppLogotype(fontSize = 34.sp, modifier = Modifier.semantics { heading() })
        Text("Cesson-Sévigné, au quotidien · version ${LocalInfosApp.current.version}", style = MaterialTheme.typography.bodyMedium)
        YogiStudioLogo(markSize = 48.dp)
        Text(PROMESSE, style = MaterialTheme.typography.titleMedium)
        LocalInfosApp.current.mentionAlertes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        OutlinedButton(onClick = { runCatching { uri.openUri(URL_CONFIDENTIALITE) } }, modifier = Modifier.fillMaxWidth()) {
            Text("Politique de confidentialité", Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
        }
        Titre("Application non officielle")
        Text(
            "Cette application n'est éditée ni par la Ville de Cesson-Sévigné ni par Rennes Métropole. Elle ne " +
                "remplace ni les canaux officiels de la ville, ni Vigicrues, ni FR-Alert. Son contenu est strictement " +
                "informatif et factuel.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Titre("Canaux officiels")
        LiensCanaux(CANAUX_OFFICIELS + CANAL_WHATSAPP_VILLE)
        Titre("Entre habitants")
        LiensCanaux(listOf(CANAL_CESSON_ENTRAIDE))
        Titre("Version web")
        Text("Les mêmes informations dans un navigateur, pour un iPhone ou un ordinateur, sans les rappels ni les alertes. " +
            "Le lien se partage avec les proches.", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { runCatching { uri.openUri(URL_VERSION_WEB) } }, modifier = Modifier.fillMaxWidth()) {
            Text("Ouvrir la version web", Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
        }
        Titre("Code source")
        Text("L'app et son serveur sont des logiciels libres, sous licence GNU GPL v3 : le code est public, chacun peut " +
            "le lire, vérifier ce qu'il fait et proposer une amélioration.", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { runCatching { uri.openUri(URL_CODE_SOURCE) } }, modifier = Modifier.fillMaxWidth()) {
            Text("Le projet sur GitHub", Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
        }
        Titre("Contact")
        Text("Une idée, une erreur ? ${LocalInfosApp.current.contact}", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onVosIdees) { Text("Vos idées / signaler une erreur") }
        Spacer(Modifier.height(8.dp))
        Credits()
    }
}

@Composable
private fun Titre(t: String) =
    Text(t, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).semantics { heading() })

// --- Vos idées / signaler une erreur ---------------------------------------------------------

@Composable
fun EcranVosIdees() {
    val signaleur = LocalSignaleur.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Un horaire faux, une fermeture oubliée, une idée de rubrique ? Écrivez-nous : c'est le moyen le " +
                "plus rapide de corriger l'application.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Votre application mail s'ouvre avec un message prêt à compléter. Rien n'est envoyé sans votre accord, " +
                "et vous pouvez retirer le contexte technique joint.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { signaleur.signaler(ContexteSignalement("signaler une erreur")) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Flag, contentDescription = null)
            Text("  Signaler une erreur")
        }
        OutlinedButton(onClick = { signaleur.signaler(ContexteSignalement("une idée")) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Lightbulb, contentDescription = null)
            Text("  Proposer une idée")
        }
    }
}
