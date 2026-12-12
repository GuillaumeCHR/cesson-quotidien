package com.yogistudio.cesson.pratique

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.yogistudio.cesson.core.donnees.clientHttp
import com.yogistudio.cesson.core.donnees.lireTexte
import com.yogistudio.cesson.core.donnees.reussie
import com.yogistudio.cesson.core.donnees.resoudreUrl
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.parameters
import kotlinx.io.IOException
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Envoi d'un signalement par le formulaire en ligne de la ville (« Faire un signalement », Gravity Forms sous
 * WordPress), comme le ferait le navigateur : lecture de la page pour ses jetons, envoi de la photo, puis du
 * formulaire. Les données partent du téléphone directement vers le site de la ville, sans passer par nous.
 *
 * Ce formulaire n'est pas une API : si la ville le change, [envoyer] répond [ResultatEnvoi.FormulaireChange] et la
 * carte propose alors le formulaire du site.
 */
const val URL_CONFIDENTIALITE_VILLE = "https://www.ville-cesson-sevigne.fr/systeme/politique-de-confidentialite/"

/** Objets proposés par le formulaire de la ville (champ « Indiquez l'objet de votre signalement »). */
val OBJETS_VILLE = listOf(
    "Élagage, entretien des parcs, espaces verts",
    "Entretien aires de jeux",
    "Entretien des chemins piétonniers et ruraux",
    "Gestion des bâtiments publics",
    "Plaques et numéros de rue",
    "Propreté urbaine",
)

data class Signalement(
    val objet: String,
    val description: String,
    val lieu: String,
    val prenom: String,
    val nom: String,
    val courriel: String,
    val telephone: String = "",
)

sealed interface ResultatEnvoi {
    /** La ville a accusé réception ; [message] est son texte de confirmation. */
    data class Envoye(val message: String) : ResultatEnvoi
    /** La ville a refusé le formulaire (champ manquant, courriel invalide…) : ses messages, tels quels. */
    data class Refuse(val messages: List<String>) : ResultatEnvoi
    /** La page ne ressemble plus au formulaire attendu : passer par le site. */
    data object FormulaireChange : ResultatEnvoi
    /** Pas de réseau, site injoignable ou réponse incompréhensible. */
    data class Erreur(val raison: String) : ResultatEnvoi
}

/** Ce que l'app tire de la page du formulaire avant l'envoi. */
data class FormulaireVille(
    val action: String,
    val cachés: Map<String, String>,
    val champs: Set<String>,
    val objets: List<String>,
    val cleAntiSpam: String?,
    val urlPhoto: String?,
    val parametresPhoto: Map<String, String>,
    val champPhoto: String?,
)

private const val FORM_ID = "5"
private val CHAMPS_ATTENDUS = setOf("input_13", "input_3", "input_8", "input_4.3", "input_4.6", "input_5", "input_6")

/** Lit le formulaire n° 5 de la page ; null s'il n'y est plus ou qu'il manque un champ attendu. */
fun lireFormulaire(html: String): FormulaireVille? {
    val debut = html.indexOf("id='gform_$FORM_ID'").takeIf { it >= 0 } ?: html.indexOf("id=\"gform_$FORM_ID\"")
    if (debut < 0) return null
    val ouverture = html.lastIndexOf("<form", debut)
    val fin = html.indexOf("</form>", debut)
    if (ouverture < 0 || fin < 0) return null
    val form = html.substring(ouverture, fin)
    val action = attributs(form.substringBefore('>'))["action"] ?: return null

    val cachés = linkedMapOf<String, String>()
    val champs = mutableSetOf<String>()
    Regex("<(input|textarea|select)\\b[^>]*>").findAll(form).forEach { m ->
        val a = attributs(m.value)
        val nom = a["name"] ?: return@forEach
        if (m.groupValues[1] == "input" && a["type"].equals("hidden", ignoreCase = true)) cachés[nom] = a["value"] ?: ""
        else champs += nom
    }
    if (!champs.containsAll(CHAMPS_ATTENDUS)) return null

    val select = Regex("<select\\b[^>]*name=['\"]input_13['\"][^>]*>(.*?)</select>", RegexOption.DOT_MATCHES_ALL)
        .find(form)?.groupValues?.get(1).orEmpty()
    val objets = Regex("<option\\b[^>]*value=(['\"])(.*?)\\1").findAll(select)
        .map { decoderEntites(it.groupValues[2]) }.filter { it.isNotBlank() }.toList()

    val cle = Regex("gf_zero_spam_key['\"];.*?\\.value\\s*=\\s*['\"]([^'\"]+)['\"]", RegexOption.DOT_MATCHES_ALL)
        .find(html)?.groupValues?.get(1)

    // Pièce jointe : réglages du module d'envoi (adresse, jeton, numéro de champ), en JSON dans un attribut.
    val reglages = Regex("id=['\"]gform_multifile_upload_${FORM_ID}_\\d+['\"][^>]*data-settings='([^']*)'")
        .find(form)?.groupValues?.get(1)?.let { brut ->
            runCatching { Json.parseToJsonElement(decoderEntites(brut)).jsonObject }.getOrNull()
        }
    val parametres = reglages?.get("multipart_params")?.jsonObject?.mapValues { (_, v) ->
        v.jsonPrimitive.contentOrNull ?: v.toString()
    }.orEmpty()
    return FormulaireVille(
        action = action,
        cachés = cachés,
        champs = champs,
        objets = objets,
        cleAntiSpam = cle,
        urlPhoto = reglages?.get("url")?.jsonPrimitive?.contentOrNull,
        parametresPhoto = parametres,
        champPhoto = parametres["field_id"]?.let { "input_$it" },
    )
}

/** Réponse du site après l'envoi du formulaire. */
fun lireReponse(html: String): ResultatEnvoi {
    Regex("id=['\"]gform_confirmation_message_$FORM_ID['\"][^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL).find(html)?.let {
        return ResultatEnvoi.Envoye(texte(it.groupValues[1]).ifBlank { "Signalement envoyé." })
    }
    if (html.contains("gform_validation_error") || html.contains("gform_submission_error")) {
        val messages = Regex("<div[^>]*class=['\"][^'\"]*validation_message[^'\"]*['\"][^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).map { texte(it.groupValues[1]) }.filter { it.isNotBlank() }.distinct().toList()
        return ResultatEnvoi.Refuse(messages.ifEmpty { listOf("Le formulaire a été refusé par le site de la ville.") })
    }
    return ResultatEnvoi.Erreur("Réponse inattendue du site de la ville.")
}

/**
 * Client de l'envoi sur Android : une session à part, avec ses cookies, comme un navigateur sur la page du formulaire ;
 * délais longs pour la photo.
 */
fun clientSignalement(okHttp: OkHttpClient): HttpClient = clientHttp(
    okHttp.newBuilder()
        .cookieJar(CookiesEnMemoire())
        .writeTimeout(90, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
)

/** [client] doit garder les cookies de la session (voir [clientSignalement]). */
class EnvoiSignalement(private val client: HttpClient, private val adresse: String = URL_SIGNALEMENT_VILLE) {

    /** Envoie le signalement et, s'il y en a une, la photo (octets JPEG). */
    suspend fun envoyer(s: Signalement, photo: ByteArray?): ResultatEnvoi = withContext(Dispatchers.Default) {
        try {
            val page = client.lireTexte(adresse) { francais() }
            val f = lireFormulaire(page) ?: return@withContext ResultatEnvoi.FormulaireChange
            if (f.objets.isNotEmpty() && s.objet !in f.objets) return@withContext ResultatEnvoi.FormulaireChange
            val idUnique = (1..8).joinToString("") { Random.nextInt(16).toString(16) }

            val fichiers = if (photo == null) null else {
                val url = f.urlPhoto ?: return@withContext ResultatEnvoi.FormulaireChange
                val champ = f.champPhoto ?: return@withContext ResultatEnvoi.FormulaireChange
                val corps = formData {
                    append("name", "o_$idUnique${Random.nextInt(1000, 9999)}.jpg")
                    f.parametresPhoto.forEach { (k, v) -> append(k, v) }
                    append("gform_unique_id", idUnique)
                    append("original_filename", "signalement.jpg")
                    append("file", photo, Headers.build {
                        append(HttpHeaders.ContentType, "image/jpeg")
                        append(HttpHeaders.ContentDisposition, "filename=\"signalement.jpg\"")
                    })
                }
                val reponse = reussie(client.submitFormWithBinaryData(resoudre(url), corps) { francais() }).bodyAsText()
                val json = runCatching { Json.parseToJsonElement(reponse).jsonObject }.getOrNull()
                    ?: return@withContext ResultatEnvoi.Erreur("La photo n'a pas pu être envoyée.")
                if (json["status"]?.jsonPrimitive?.contentOrNull != "ok") {
                    val raison = (json["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    return@withContext ResultatEnvoi.Erreur("Photo refusée par le site de la ville" + (raison?.let { " : $it" } ?: "."))
                }
                val donnees = json["data"]?.jsonObject ?: return@withContext ResultatEnvoi.Erreur("La photo n'a pas pu être envoyée.")
                buildJsonObject { put(champ, buildJsonArray { add(donnees) }) }.toString()
            }

            val corps = parameters {
                fun add(k: String, v: String) = append(k, v)
                f.cachés.forEach { (k, v) ->
                    when (k) {
                        "gform_unique_id" -> add(k, idUnique)
                        "gform_uploaded_files" -> add(k, fichiers ?: v)
                        else -> add(k, v)
                    }
                }
                add("input_13", s.objet)
                add("input_3", s.description)
                add("input_8", s.lieu)
                add("input_4.3", s.prenom)
                add("input_4.6", s.nom)
                add("input_5", s.telephone)
                add("input_6", s.courriel)
                // Champ piège contre les robots : il doit rester vide.
                if ("input_14" in f.champs) add("input_14", "")
                if ("rgpd-checkbox" in f.champs) add("rgpd-checkbox", "on")
                f.cleAntiSpam?.let { add("gf_zero_spam_key", it) }
            }
            lireReponse(reussie(client.submitForm(resoudre(f.action), corps) { francais() }).bodyAsText())
        } catch (e: IOException) {
            ResultatEnvoi.Erreur("Site de la ville injoignable. Vérifiez votre connexion.")
        }
    }

    private fun resoudre(lien: String): String = resoudreUrl(adresse, lien) ?: throw IOException("adresse invalide : $lien")

    private fun HttpRequestBuilder.francais() = header("Accept-Language", "fr-FR,fr")
}

private class CookiesEnMemoire : CookieJar {
    private val cookies = mutableMapOf<String, Cookie>()
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { this.cookies["${it.domain}|${it.path}|${it.name}"] = it }
    }
    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.values.filter { it.matches(url) }
}

private fun attributs(balise: String): Map<String, String> =
    Regex("([\\w.:-]+)\\s*=\\s*(?:'([^']*)'|\"([^\"]*)\")").findAll(balise).associate { m ->
        m.groupValues[1].lowercase() to decoderEntites(m.groupValues[2].ifEmpty { m.groupValues[3] })
    }

private fun texte(html: String): String =
    decoderEntites(html.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

internal fun decoderEntites(s: String): String =
    Regex("&(#x[0-9a-fA-F]+|#\\d+|quot|amp|lt|gt|apos|nbsp);").replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "quot" -> "\""
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "apos" -> "'"
            "nbsp" -> " "
            else -> {
                val code = if (e.startsWith("#x")) e.drop(2).toInt(16) else e.drop(1).toInt()
                String(Character.toChars(code))
            }
        }
    }
