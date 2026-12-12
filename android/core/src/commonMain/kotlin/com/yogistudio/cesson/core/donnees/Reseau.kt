package com.yogistudio.cesson.core.donnees

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.io.IOException

/*
 * Réseau commun (Ktor). Le client est créé par chaque plateforme : sur Android, Ktor sur le client OkHttp de l'app
 * (même cache HTTP, mêmes délais, redirections et cookies gérés par OkHttp comme avant) ; sur iOS, le moteur Darwin.
 * Une panne de réseau ou un statut d'erreur lève une IOException, comme avec OkHttp.
 */

/** Pour les lectures et écritures de fichiers, qui bloquent : Dispatchers.IO là où il existe. */
expect val DispatcherES: CoroutineDispatcher

/** Statut HTTP d'erreur (4xx, 5xx). */
class ErreurHttp(val code: Int, message: String = "HTTP $code") : IOException(message)

/** GET, et le corps en texte ; [ErreurHttp] si le statut n'est pas un succès. */
suspend fun HttpClient.lireTexte(url: String, requete: HttpRequestBuilder.() -> Unit = {}): String =
    reussie(get(url, requete)).bodyAsText()

/** GET, et le corps en octets ; [ErreurHttp] si le statut n'est pas un succès. */
suspend fun HttpClient.lireOctets(url: String, requete: HttpRequestBuilder.() -> Unit = {}): ByteArray =
    reussie(get(url, requete)).bodyAsBytes()

fun reussie(r: HttpResponse): HttpResponse = if (r.status.isSuccess()) r else throw ErreurHttp(r.status.value)

/** En-tête Cache-Control: no-cache : la réponse vient du serveur, jamais du cache HTTP (CacheControl.FORCE_NETWORK). */
fun HttpRequestBuilder.sansCache() = header("Cache-Control", "no-cache")

/**
 * [lien] (absolu, « /chemin », « chemin », « ?requete »…) résolu par rapport à [base], comme HttpUrl.resolve d'OkHttp
 * et un navigateur (RFC 3986). Null si le résultat n'est pas une adresse http(s).
 */
fun resoudreUrl(base: String, lien: String): String? {
    val b = decouper(base) ?: return null
    val r = decouper(lien.trim()) ?: return null
    val (schema, autorite, chemin, requete) = when {
        r.schema != null -> Quadruple(r.schema, r.autorite, sansPoints(r.chemin), r.requete)
        r.autorite != null -> Quadruple(b.schema, r.autorite, sansPoints(r.chemin), r.requete)
        r.chemin.isEmpty() -> Quadruple(b.schema, b.autorite, b.chemin, r.requete ?: b.requete)
        r.chemin.startsWith("/") -> Quadruple(b.schema, b.autorite, sansPoints(r.chemin), r.requete)
        else -> {
            val fusion = if (b.autorite != null && b.chemin.isEmpty()) "/" + r.chemin
            else b.chemin.substringBeforeLast('/', "") + "/" + r.chemin
            Quadruple(b.schema, b.autorite, sansPoints(fusion), r.requete)
        }
    }
    val s = schema?.lowercase() ?: return null
    if (s != "http" && s != "https" || autorite.isNullOrEmpty()) return null
    return buildString {
        append(s).append("://").append(autorite.lowercase())
        append(chemin.ifEmpty { "/" })
        requete?.let { append('?').append(it) }
        r.fragment?.let { append('#').append(it) }
    }
}

private data class Quadruple(val schema: String?, val autorite: String?, val chemin: String, val requete: String?)
private data class Parties(val schema: String?, val autorite: String?, val chemin: String, val requete: String?, val fragment: String?)

/** Découpage d'une adresse selon l'annexe B de la RFC 3986. */
private fun decouper(url: String): Parties? {
    val m = Regex("^(([^:/?#]+):)?(//([^/?#]*))?([^?#]*)(\\?([^#]*))?(#(.*))?").find(url) ?: return null
    val g = m.groups
    return Parties(g[2]?.value, g[4]?.value, g[5]?.value ?: "", g[7]?.value, g[9]?.value)
}

/** Retire les segments « . » et « .. » d'un chemin (RFC 3986, 5.2.4). */
private fun sansPoints(chemin: String): String {
    val sortie = mutableListOf<String>()
    val segments = chemin.split('/')
    for ((i, seg) in segments.withIndex()) {
        val dernier = i == segments.lastIndex
        when (seg) {
            "." -> if (dernier) sortie += ""
            ".." -> { if (sortie.size > 1) sortie.removeAt(sortie.lastIndex); if (dernier) sortie += "" }
            else -> sortie += seg
        }
    }
    return sortie.joinToString("/")
}

/** [url] avec un paramètre de requête en plus, encodé. */
fun avecParametre(url: String, nom: String, valeur: String): String =
    URLBuilder(url).apply { parameters.append(nom, valeur) }.buildString()

/** Le paramètre [nom] de [url], décodé (tests). */
fun parametre(url: String, nom: String): String? = Url(url).parameters[nom]
