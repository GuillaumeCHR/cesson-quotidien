package com.yogistudio.cesson.widget

import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.donnees.DispatcherES
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.temps.*
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDefaults
import kotlin.time.Clock
import kotlin.time.Instant

/** Dossier commun à l'app et à son widget (iosApp/project.yml). */
private const val GROUPE = "group.com.yogistudio.cesson"

/** Places du format moyen, sous la ligne de tête. */
private const val PLACES = 4

@Serializable
private data class TuileJson(val picto: String, val titre: String, val detail: String, val fond: Long, val glypheClair: Boolean)

@Serializable
private data class MeteoJson(val icone: String, val libelle: String, val temperature: Int, val min: Int, val max: Int, val vent: Int?)

@Serializable
private data class EntreeJson(
    val date: Long, val meteo: MeteoJson?, val alertes: List<TuileJson>, val tuiles: List<TuileJson>, val cachees: Int,
    val lever: String?, val coucher: String?, val source: String?,
)

/**
 * Contenu du widget iOS. Le widget (iosApp/Widget, en SwiftUI) ne contient aucune logique : l'app lui prépare, heure par
 * heure, ce qu'il affichera jusqu'au lendemain, et le refait à chaque passage.
 */
object WidgetIos {
    private const val CLE_POSE = "widget_pose"

    /** Recharge le widget ; fourni par le code Swift, WidgetKit n'étant pas accessible depuis Kotlin. */
    internal var recharger: () -> Unit = {}

    /** Un widget de l'app est sur l'écran d'accueil (dit par Swift à chaque ouverture). */
    internal var pose: Boolean
        get() = NSUserDefaults.standardUserDefaults.boolForKey(CLE_POSE)
        set(v) = NSUserDefaults.standardUserDefaults.setBool(v, forKey = CLE_POSE)

    internal suspend fun actualiser(app: ServicesCesson) {
        val dossier = NSFileManager.defaultManager.containerURLForSecurityApplicationGroupIdentifier(GROUPE)?.path ?: return
        val instants = instants(Clock.System.now())
        val entrees = lireContenus(app, instants).mapIndexed { i, c -> entree(instants[i], c) }
        withContext(DispatcherES) {
            runCatching {
                val tmp = "$dossier/.widget.tmp".toPath()
                FileSystem.SYSTEM.write(tmp) { writeUtf8(JsonCesson.encodeToString(entrees)) }
                FileSystem.SYSTEM.atomicMove(tmp, "$dossier/widget.json".toPath())
            }
        }
        recharger()
    }

    /** Tous les quarts d'heure pendant une heure (bus, trains), puis à chaque heure pleine pendant un jour. */
    private fun instants(maintenant: Instant): List<Instant> {
        val heure = maintenant.epochSeconds / 3600
        return (0L..3L).map { maintenant.plusSeconds(it * 900) } +
            (2L..24L).map { Instant.fromEpochSeconds((heure + it) * 3600) }.filter { it.isAfter(maintenant.plusSeconds(2700)) }
    }

    private fun entree(quand: Instant, c: ContenuWidget): EntreeJson {
        val b = c.bandeau
        val t = choisirTuiles(b.alertes, c.informations, PLACES)
        return EntreeJson(
            quand.epochSeconds,
            b.meteo?.let { MeteoJson("meteo_" + iconeMeteo(it.code, it.jour).name.lowercase(), it.libelle, it.temperature, it.min, it.max, it.vent) },
            b.alertes.map(::tuile), t.visibles.map(::tuile), t.alertesCachees, b.lever, b.coucher, b.source,
        )
    }

    private fun tuile(t: TuileWidget) = TuileJson("alerte_" + t.picto.name.lowercase(), t.titre, t.detail, t.fond, t.glypheClair)
}
