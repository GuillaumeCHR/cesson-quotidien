package com.yogistudio.cesson.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.LocalInfosApp
import com.yogistudio.cesson.ui.intro.NOM_APP
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Crédits de l'écran À propos, façon générique de film, sur le modèle de Molkky Board et de VYLIA, adaptés à une app
 * d'information locale : la vedette, ce sont les sources de données publiques. Ton léger, mais chaque affirmation est
 * vraie (comme la promesse de l'app).
 */
@Composable
fun Credits() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Générique", style = MaterialTheme.typography.titleLarge, modifier = Modifier.fillMaxWidth().semantics { heading() })
            Terminal()
            Text(NOM_APP, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            val infos = LocalInfosApp.current
            Text("Version ${infos.version} (build ${infos.build})", style = MaterialTheme.typography.titleMedium)
            Note("Compilée avec soin, café et ./gradlew ${if (infos.debug) "assembleDebug" else "assembleRelease"}.")
            CREDITS.forEach { Credit(it) }
            Rubrique("Statistiques de production")
            Statistiques()
            Rubrique("Remerciements")
            REMERCIEMENTS.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(12.dp))
            Note("Scène post-générique : un bac jaune attend sagement au bord du trottoir. Le camion passe mercredi, semaine paire.")
        }
    }
}

private class Bloc(val role: String, val nom: String, val note: String?, val logo: ImageVector? = null, val logoDescription: String? = null)

private val CREDITS = listOf(
    Bloc("Production", "Yogi Studio",
        "Studio indépendant, effectif total : une personne et un smartphone en posture du lotus."),
    Bloc("Développement, design, tests et service après-vente", "Yogi",
        "A aussi tenu le rôle de stagiaire, de chef de projet, de premier usager et de testeur au doigt."),
    Bloc("Pair programming", "Claude (Anthropic), via Claude Code",
        "A lu le calendrier des collectes scanné, case par case, et retrouvé ses 50 dates par le calcul."),
    Bloc("Transports", "STAR (Rennes Métropole, Keolis Rennes) et SNCF",
        "Métro, bus et trains en temps réel, sous licence ODbL. Quand le temps réel manque, l'app le dit."),
    Bloc("Circulation", "Rennes Métropole",
        "L'état du trafic sur la rocade et dans Cesson, relu toutes les quelques minutes, et les travaux de voirie " +
            "annoncés pour le mois, sous licence ODbL."),
    Bloc("À vélo", "Rennes Métropole",
        "Parkings vélos, stations de gonflage et pistes cyclables, sous licence ODbL. Le coup de pédale reste à votre charge."),
    Bloc("Balades", "OpenStreetMap, Ville de Cesson-Sévigné, Pays de Rennes et Pays de Châteaugiron",
        "Les tracés sont ceux des contributrices et contributeurs d'OpenStreetMap, sous ODbL ; les parcours, ceux des " +
            "collectivités. Les ampoules sont offertes."),
    Bloc("La Vilaine", "Hub'Eau et Vigicrues (SCHAPI)",
        "Ils surveillent la rivière à Pont Briand. Nous ne faisons que relayer, et renvoyer vers eux."),
    Bloc("Météo", "Open-Meteo, modèles de Météo-France",
        "Sous CC BY 4.0. Le parapluie reste à votre appréciation."),
    Bloc("Vigilance météo", "Source : Météo-France",
        "Vigilance météorologique et bulletins de Météo-France, sous Licence Ouverte Etalab 2.0, reproduits sans " +
            "modification avec la date de leur dernière mise à jour. Jaune, orange ou rouge : c'est Météo-France qui " +
            "décide, l'app ne fait que relayer."),
    Bloc("Eau du robinet", "Contrôle sanitaire de l'ARS Bretagne (ministère chargé de la Santé)",
        "Résultats publiés chaque mois sur data.gouv.fr, sous Licence Ouverte. La conclusion de l'ARS est reprise telle quelle."),
    Bloc("Associations", "Annuaire des associations de la Ville de Cesson-Sévigné",
        "Nom, activités, publics, présentation, site et logo de chaque association. Leurs coordonnées restent dans " +
            "l'annuaire de la Ville."),
    Bloc("Élections", "Service-Public.fr (Direction de l'information légale et administrative)",
        "Calendrier des élections et dates limites d'inscription sur les listes électorales, tirés des fiches " +
            "de Service-Public.fr, sous Licence Ouverte."),
    Bloc("Maladies virales", "Santé publique France, portail Odissé",
        "Grippe et Covid-19 : « Grippe : Passages aux urgences et Actes SOS Médecins (Département) » et « COVID-19 : " +
            "Passages aux urgences et Actes SOS Médecins (Département) » (réseau OSCOUR®), « SUM'eau : Surveillance du " +
            "COVID-19 dans les eaux usées » (station de Rennes), sous Licence Ouverte 2.0. Information à titre " +
            "indicatif : pour toute question de santé, consultez un professionnel."),
    Bloc("Délibérations du conseil municipal", "Mégalis Bretagne, via data.gouv.fr",
        "« Délibérations des organismes adhérents de Mégalis Bretagne », sous Licence Ouverte 2.0. L'app ne montre " +
            "que l'objet et le lien vers le PDF officiel ; le nom des particuliers est masqué."),
    Bloc("Qualité de l'air et pollens", "Source : Atmo France / AASQA",
        "Qualité de l'air, pollens et épisodes de pollution mesurés et prévus par Air Breizh, l'observatoire de l'air en Bretagne, " +
            "sous licence ODbL. Ils surveillent l'air de Cesson ; nous, on se contente de vous le dire."),
    Bloc("Accessibilité des lieux", "acceslibre (ministère de la Transition écologique)",
        "Entrées, marches, places réservées, sanitaires : décrits par les établissements et par des contributeurs, " +
            "sous Licence Ouverte. Une fiche incomplète se complète chez eux, en deux minutes."),
    Bloc("Prix à la pompe", "Ministère de l'Économie (data.economie.gouv.fr)",
        "Chaque prix garde sa date : un prix d'il y a dix jours n'est jamais « le moins cher »."),
    Bloc("Food trucks", "HelloTrucks (hellotrucks.app)",
        "Jours, horaires et emplacements habituels des camions à Cesson, repris avec l'accord de HelloTrucks. " +
            "Un merci spécial à Loïc, d'Acigné, qui a ouvert une API pour l'occasion."),
    Bloc("Fiches des films", "The Movie Database (TMDB) et Wikidata",
        "Affiches, synopsis, réalisation et distribution des films du Sévigné viennent de TMDB ; les liens Wikipédia " +
            "et Allociné, de Wikidata (CC0). This product uses the TMDB API but is not endorsed or certified by TMDB.",
        logo = LogoTmdb, logoDescription = "Logo de The Movie Database (TMDB)"),
    Bloc("Animations de la médiathèque", "Médiathèque du Pont des Arts, via Billetweb",
        "Ateliers, lectures et rendez-vous, avec leurs séances et leurs photos. L'inscription se fait sur Billetweb."),
    Bloc("Handball et football", "Cesson Rennes Métropole Handball et OC Cesson Football",
        "Matchs à domicile, résultats et billetterie, repris des sites des deux clubs. Les encouragements restent à votre charge."),
    Bloc("Sorties au Pont des Arts", "Guides des médiations du Pont des Arts, Ville de Cesson-Sévigné",
        "Spectacles, expositions et ateliers proposés aux classes, recopiés à la main des quatre guides de l'année."),
    Bloc("Photos des spectacles", "Pont des Arts et Carré Sévigné, via OpenAgenda",
        "Les vignettes de la saison culturelle sont celles que la Ville publie sur OpenAgenda, chacune avec le crédit " +
            "de son photographe."),
    Bloc("Cartographie", "Les contributrices et contributeurs d'OpenStreetMap",
        "La carte de l'intro et la carte de Cesson, c'est leur travail bénévole, sous ODbL. Les tuiles viennent des " +
            "serveurs de la Fondation OpenStreetMap, relayées par le serveur de l'app ; affichées avec osmdroid (Apache 2.0)."),
    Bloc("Éphéméride", "Astronomy Engine, de Don Cross — licence MIT",
        "Lever et coucher du soleil, phases de la lune et saisons sont calculés sur votre téléphone, sans réseau. " +
            "Les fêtes du jour suivent le calendrier usuel."),
    Bloc("Horaires et calendriers", "Ville de Cesson-Sévigné et Rennes Métropole",
        "Recopiés à la main depuis leurs sites, avec la date de vérification. La page officielle fait foi."),
    Bloc("Figurants du générique d'ouverture", "Les épingles, les horaires et les « ouvert, fermé »",
        "Ils apparaissent, informent et s'effacent : c'est tout ce qu'on attend d'une bonne information locale."),
    Bloc("Typographie", "Atkinson Hyperlegible et Roboto Flex — SIL Open Font License 1.1",
        "Choisies pour être lues d'un coup d'œil, même à l'arrêt de bus, sous la pluie."),
    Bloc("Matériel de test", "Un Fairphone en mode débogage, un PC portable sous Linux et un Raspberry Pi 4",
        "Le Pi dormait dans un tiroir. Il a repris du service : c'est lui qui publiera les données de l'app."),
)

private val REMERCIEMENTS = listOf(
    "Aux bénévoles d'OpenStreetMap, qui ont dessiné Cesson-Sévigné bien avant nous.",
    "Aux services de la Ville et de Rennes Métropole, qui publient horaires, calendriers et données ouvertes.",
    "À STAR, à la SNCF, à Hub'Eau, à l'ARS Bretagne, à Santé publique France, à Mégalis Bretagne, à Vigicrues, à Météo-France, à Open-Meteo, à Air Breizh, à acceslibre, à TMDB et à Wikidata, dont les " +
        "données ouvertes font tout le travail.",
    "À celles et ceux qui sortent leur bac la veille au soir.",
)

@Composable
private fun Credit(b: Bloc) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Rubrique(b.role)
        Text(b.nom, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        b.logo?.let {
            Spacer(Modifier.height(8.dp))
            Image(it, contentDescription = b.logoDescription, modifier = Modifier.height(14.dp))
        }
        b.note?.let { Note(it) }
    }
}

@Composable
private fun Rubrique(texte: String) {
    Text(
        texte.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 12.dp).semantics { heading() },
    )
}

@Composable
private fun Note(texte: String) {
    Text(texte, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

private val Ardoise = Color(0xFF23302B)
private val Sable = Color(0xFFE5E2D9)
private val Vert = Color(0xFF93D2B0)

/** Faux terminal, ardoise et vert dans les deux thèmes ; TalkBack le lit comme une seule phrase. */
@Composable
private fun Terminal() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Ardoise,
        contentColor = Sable,
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "Démarrage terminé : Vilaine surveillée, horaires et collectes à jour."
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$ cessonapp --generique", style = StyleTerminal(), color = Vert)
            listOf(
                "Tracé de la Vilaine" to "OK",
                "Horaires des équipements" to "OK",
                "Bacs gris et jaunes" to "à jour",
            ).forEach { (l, v) -> LigneTerminal(l, v) }
        }
    }
}

@Composable
private fun StyleTerminal() = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)

@Composable
private fun LigneTerminal(libelle: String, valeur: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("> $libelle", style = StyleTerminal(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(4f, fill = false))
        Text(".".repeat(60), style = StyleTerminal(), maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f))
        Text(" $valeur", style = StyleTerminal(), maxLines = 1, color = Vert)
    }
}

/** Les chiffres qui comptent. Les zéros sont vrais. */
@Composable
private fun Statistiques() {
    val lignes = listOf(
        "Sources de données publiques" to "36",  // sources distinctes du manifeste (SNCF une fois, sans HelloTrucks : accord privé) + TMDB et Wikidata
        "Serveurs Cesson'App" to "un Raspberry Pi, qui ne publie que des données publiques",
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lignes.forEach { (libelle, valeur) ->
            if (valeur.all { it.isDigit() }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(libelle, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(valeur, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 12.dp))
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Text(libelle, style = MaterialTheme.typography.bodyLarge)
                    Text(valeur, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
