package com.yogistudio.cesson.familles

import androidx.compose.foundation.clickable
import java.time.LocalDate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PUCE_JOUR = DateTimeFormatter.ofPattern("EEE d", Locale.FRENCH)
private val PUCE_JOUR_MOIS = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

/** Menus de la cantine : un jour à la fois (puces de la semaine), rubrique par rubrique. */
@Composable
fun CarteMenus(etat: EtatModule<DonneesFamilles>, modifier: Modifier = Modifier, vacances: DonneesVacances? = null) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    val titre = "Menus de la cantine"
    when (etat) {
        EtatModule.Absent -> CarteDonnee(titre, Icons.Rounded.Restaurant, modifier, maintenant = maintenant) {
            TexteBientot("Menus pas encore reçus. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            val ici = maintenant.atZone(FuseauCesson)
            val aujourdhui = ici.toLocalDate()
            val vue = vueMenus(d, vacances, aujourdhui)
            val jours = vue.jours
            var choisi by rememberSaveable(jours.firstOrNull()?.jour) {
                mutableIntStateOf(jourParDefaut(jours, ici.toLocalDate(), ici.toLocalTime()))
            }
            CarteDonnee(titre, Icons.Rounded.Restaurant, modifier, etat.fraicheur, maintenant) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    vue.enCours?.let { p ->
                        Pastille(p.nomAffiche, Ton.NEUTRE)
                        Text(texteVacancesEnCours(p, aujourdhui, vue.centreEnCours), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (jours.isEmpty()) {
                        TexteBientot(if (vue.enCours != null) "Menu de la reprise pas encore en ligne."
                            else "Pas de menu publié pour les prochains jours (menu du mois pas encore en ligne).")
                    } else {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            jours.forEachIndexed { i, m ->
                                FilterChip(
                                    selected = i == choisi, onClick = { choisi = i },
                                    label = {
                                        val format = if (pucePorteLeMois(m.jour, aujourdhui)) PUCE_JOUR_MOIS else PUCE_JOUR
                                        Text(if (m.jour == aujourdhui) "Aujourd'hui" else format.format(m.jour).replaceFirstChar { it.uppercase() })
                                    },
                                )
                            }
                        }
                        val m = jours[choisi.coerceIn(jours.indices)]
                        if (m.note != null) {
                            Pastille("Pas de cantine", Ton.NEUTRE)
                            Text(m.note, style = MaterialTheme.typography.bodyMedium)
                        } else {
                            if (m.jour in vue.centre) Pastille("Centre de loisirs", Ton.INFO)
                            m.rubriques().forEach { (rubrique, plats) ->
                                Row {
                                    Text(rubrique, style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(76.dp).padding(top = 2.dp))
                                    Column(Modifier.weight(1f)) {
                                        plats.forEachIndexed { i, p ->
                                            Text(p, style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (rubrique == "Plat" && i == 0) FontWeight.SemiBold else FontWeight.Normal)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    vue.ensuite?.let { Text(texteVacancesEnsuite(it, vue.centreEnsuite), style = MaterialTheme.typography.bodyMedium) }
                    if (LocalCompact.current) return@Column  // compact : le menu du jour, sans le pied
                    d.restaurants?.let {
                        Text("Restaurants scolaires de $it. Menu susceptible de changer selon les livraisons.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    d.menu_pdf?.let { pdf -> TextButton(onClick = { runCatching { uri.openUri(pdf) } }) { Text("Menu du mois (PDF)") } }
                }
            }
        }
    }
}

/**
 * Actualités publiques du portail familles, présentées comme celles de la ville : date, titre, résumé, les plus
 * récentes en tête. Un appui ouvre l'actualité sur le portail ; l'app ne la recopie pas.
 */
@Composable
fun CarteActusFamilles(etat: EtatModule<DonneesFamilles>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    val titre = "Infos du portail familles"
    var tout by rememberSaveable { mutableStateOf(false) }
    when (etat) {
        EtatModule.Absent -> CarteDonnee(titre, Icons.Rounded.Campaign, modifier, maintenant = maintenant) {
            TexteBientot("Actualités pas encore reçues. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> CarteDonnee(titre, Icons.Rounded.Campaign, modifier, etat.fraicheur, maintenant) {
            // Compact : les 3 dernières, sans résumé.
            val compact = LocalCompact.current
            val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
            val actus = etat.fichier.donnees.actualites.filter { a -> a.au?.let { it >= aujourdhui } ?: true }
            Column {
                if (actus.isEmpty()) TexteBientot("Aucune actualité publique en ce moment.")
                val plein = LocalPleinEcran.current
                val visibles = if (compact) actus.take(3) else if (tout || plein) actus else actus.take(NB_ACTUS_REPLIE)
                visibles.forEachIndexed { i, a ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    LigneActuFamille(a, aujourdhui, resume = !compact)
                }
                if (!compact && !plein && actus.size > NB_ACTUS_REPLIE) BoutonToutVoir("Les ${actus.size} actualités")
            }
        }
    }
}

private const val NB_ACTUS_REPLIE = 3

@Composable
private fun LigneActuFamille(a: ActuFamille, aujourdhui: LocalDate, resume: Boolean) {
    val uri = LocalUriHandler.current
    val date = a.publie_le?.let { formaterDateActu(it, aujourdhui) }
    val categorie = a.categories.firstOrNull()
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Lire sur le portail") { runCatching { uri.openUri(a.lien) } }
            .padding(vertical = if (resume) 10.dp else 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(date, categorie, a.titre, a.resume.takeIf { resume })
                    .joinToString(". ")
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (date != null || categorie != null) Row(verticalAlignment = Alignment.CenterVertically) {
            date?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
            }
            if (estRecente(a, aujourdhui)) {
                Pastille("Nouveau", Ton.INFO)
                Spacer(Modifier.width(8.dp))
            }
            categorie?.let { Pastille(it, Ton.NEUTRE) }
        }
        Text(a.titre, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (resume) a.resume?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
