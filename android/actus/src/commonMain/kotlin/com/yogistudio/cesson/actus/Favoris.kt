package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.texte.deuxChiffres
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import com.yogistudio.cesson.core.ui.FuseauCesson

// Favoris : spectacles de la saison culturelle, matchs (« handball:… », « football:… »), séances du cinéma
// (« cinema:… ») et animations de la médiathèque (« mediatheque:… »), dans une seule liste sur le téléphone. Chacun a un rappel 1 h avant son début ; spectacles et matchs
// ont aussi le rappel de la veille à 18h (Agenda.kt, Handball.kt).

/** Rappel des favoris, avant leur début. */
val AVANCE_RAPPEL: Duration = Duration.ofHours(1)

/** Les séances favorites partagent la liste des spectacles favoris, avec ce préfixe. */
const val PREFIXE_FAVORI_SEANCE = "cinema:"

/** « cinema:1765051200@Le Mage du Kremlin » : l'heure de la séance, puis le film. Sans « | », séparateur des rappels. */
fun cleFavoriSeance(film: Film, s: Seance): String =
    PREFIXE_FAVORI_SEANCE + s.debut.epochSecond + "@" + film.titre.replace("|", " ")

/** Les séances d'animation de la médiathèque favorites, même liste, avec ce préfixe. */
const val PREFIXE_FAVORI_ANIMATION = "mediatheque:"

/** « mediatheque:1765051200@Heure du conte » : l'heure de la séance, puis l'animation. */
fun cleFavoriAnimation(a: Animation, s: SeanceAnimation): String =
    PREFIXE_FAVORI_ANIMATION + s.debut.epochSecond + "@" + a.titre.replace("|", " ")

/** Favoris datés par leur clé (séance de cinéma, séance d'animation) : on les oublie une fois commencés. */
fun estFavoriDate(cle: String): Boolean = cle.startsWith(PREFIXE_FAVORI_SEANCE) || cle.startsWith(PREFIXE_FAVORI_ANIMATION)

/** Heure de la séance (cinéma ou médiathèque) d'une clé de favori, ou null si la clé n'en est pas une. */
fun debutSeanceFavorite(cle: String): Instant? =
    cle.takeIf(::estFavoriDate)?.substringAfter(":")?.substringBefore("@")
        ?.toLongOrNull()?.let(Instant::ofEpochSecond)

private val HEURE_SPECTACLE = Regex("""^(\d{1,2})h(\d{2})?""")

/** Début d'un spectacle d'un seul jour, lu dans ses horaires (« 20h00 », « 19h00 – 22h00 ») ; null sans heure. */
fun debutSpectacle(e: Evenement): Instant? {
    if (e.du != e.au) return null
    val m = HEURE_SPECTACLE.find(e.horaires?.trim() ?: return null) ?: return null
    val h = m.groupValues[1].toInt()
    val min = m.groupValues[2].ifEmpty { "0" }.toInt()
    if (h > 23 || min > 59) return null
    return e.du.atTime(h, min).atZone(FuseauCesson).toInstant()
}

/** Un favori daté, et le rappel qu'on enverra 1 h avant. */
data class Echeance(val id: String, val debut: Instant, val titre: String, val texte: String)

private fun heure(i: Instant) = i.atZone(FuseauCesson).let { "${it.hour}h${deuxChiffres(it.minute)}" }

/** Favoris à venir qui ont une heure de début connue : spectacles (pas annulés), matchs (horaire confirmé), séances de
 * cinéma et d'animation. */
fun echeancesFavoris(
    favoris: Set<String>,
    agenda: DonneesAgenda? = null,
    matchs: List<ProgrammeMatchs> = emptyList(),
    cinema: DonneesCinema? = null,
    mediatheque: DonneesMediatheque? = null,
): List<Echeance> = buildList {
    agenda?.evenements?.filter { it.id in favoris && it.statut == null }?.forEach { e ->
        val debut = debutSpectacle(e) ?: return@forEach
        val ou = e.lieu?.let { " au $it" }.orEmpty().replace(" au Auditorium", " à l'Auditorium")
            .replace(" au Médiathèque", " à la Médiathèque")
        add(Echeance(e.id, debut, "À ${heure(debut)} : ${titreSpectacle(e.titre)}", "Spectacle$ou. Bon spectacle !"))
    }
    matchs.forEach { p ->
        p.aVenir.filter { it.cleFavori(p.club) in favoris && !it.horaireAConfirmer }.forEach { m ->
            add(Echeance(m.cleFavori(p.club), m.debut, "À ${heure(m.debut)} : Cesson – ${m.adversaire}", texteRappelMatch(p.club, m)))
        }
    }
    cinema?.films?.forEach { f ->
        f.seances.filter { cleFavoriSeance(f, it) in favoris }.forEach { s ->
            add(Echeance(cleFavoriSeance(f, s), s.debut, "À ${heure(s.debut)} : ${f.titre}",
                "${cinema.salle}${s.version?.let { ", en $it" }.orEmpty()}. Bonne séance !"))
        }
    }
    mediatheque?.animations?.forEach { a ->
        a.seances.filter { cleFavoriAnimation(a, it) in favoris }.forEach { s ->
            add(Echeance(cleFavoriAnimation(a, s), s.debut, "À ${heure(s.debut)} : ${a.titre}",
                "Médiathèque du Pont des Arts. Bonne animation !"))
        }
    }
}

/** Rappels « 1 h avant » à envoyer maintenant : dans l'heure qui précède le début, jamais après. */
fun rappelsUneHeureAvant(echeances: List<Echeance>, maintenant: Instant, deja: Set<String>): List<RappelSpectacle> =
    echeances.filter { !maintenant.isBefore(it.debut.minus(AVANCE_RAPPEL)) && maintenant.isBefore(it.debut) }
        .map { RappelSpectacle("${it.id}|1h|${it.debut}", it.titre, it.texte) }
        .filter { it.cle !in deja }

/** Prochain instant où un rappel « 1 h avant » sera dû, pour réveiller le téléphone à temps. */
fun prochainRappelUneHeureAvant(echeances: List<Echeance>, maintenant: Instant): Instant? =
    echeances.map { it.debut.minus(AVANCE_RAPPEL) }.filter { it.isAfter(maintenant) }.minOrNull()
