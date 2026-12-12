package com.yogistudio.cesson.pratique

import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

class EnvoiSignalementTest {
    private val page = File("src/androidHostTest/resources/signalement_ville.html").readText()

    @Test
    fun litLeFormulaireDeLaVille() {
        val f = lireFormulaire(page)!!
        assertEquals("/faire-un-signalement/", f.action)
        assertEquals(OBJETS_VILLE, f.objets)
        assertTrue(f.cleAntiSpam!!.length > 20)
        assertEquals("input_7", f.champPhoto)
        assertEquals("5", f.parametresPhoto["form_id"])
        assertTrue(f.parametresPhoto.keys.any { it.startsWith("_gform_file_upload_nonce") })
        assertTrue(f.urlPhoto!!.startsWith("https://www.ville-cesson-sevigne.fr/?gf_page="))
        assertTrue(f.cachés["state_5"]!!.isNotEmpty())
        assertEquals("5", f.cachés["gform_submit"])
        assertTrue("input_14" in f.champs && "rgpd-checkbox" in f.champs)
    }

    @Test
    fun formulaireAbsentOuIncomplet() {
        assertNull(lireFormulaire("<html><body>Page en travaux</body></html>"))
        assertNull(lireFormulaire(page.replace("name='input_8'", "name='input_80'")))
    }

    @Test
    fun litLesReponses() {
        val ok = lireReponse("<div id='gform_confirmation_wrapper_5'><div id='gform_confirmation_message_5' class='gform_confirmation_message_5 gform_confirmation_message'>Merci, votre signalement a bien été envoyé.</div></div>")
        assertEquals(ResultatEnvoi.Envoye("Merci, votre signalement a bien été envoyé."), ok)
        val refus = lireReponse("<div class='gform_validation_errors'><h2 class='gform_submission_error'>Il y a eu un problème.</h2></div>" +
            "<div class='gform_wrapper gform_validation_error'><div id='validation_message_5_6' class='gfield_description validation_message gfield_validation_message'>L&#039;adresse e-mail n&#039;est pas valide.</div>")
        assertEquals(ResultatEnvoi.Refuse(listOf("L'adresse e-mail n'est pas valide.")), refus)
        assertTrue(lireReponse("<html>Erreur 500</html>") is ResultatEnvoi.Erreur)
    }

    /** Parcours complet contre un faux site : page, photo, formulaire ; les champs partent comme depuis le navigateur. */
    @Test
    fun envoieLaPhotoPuisLeFormulaire() = runTest {
        val serveur = MockWebServer()
        val requetes = mutableListOf<Pair<String, String>>()
        serveur.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val corps = request.body?.utf8() ?: ""
                synchronized(requetes) { requetes += request.url.toString() to corps }
                val base = serveur.url("/").toString().removeSuffix("/").replace("/", "\\/")
                return when {
                    request.method == "GET" -> MockResponse.Builder()
                        .body(page.replace("https:\\/\\/www.ville-cesson-sevigne.fr", base))
                        .setHeader("Set-Cookie", "session=abc; Path=/").build()
                    request.url.queryParameter("gf_page") != null -> MockResponse.Builder()
                        .body("""{"status":"ok","data":{"temp_filename":"x_input_7_o_1.jpg","uploaded_filename":"signalement.jpg"}}""").build()
                    else -> MockResponse.Builder()
                        .body("<div id='gform_confirmation_message_5' class='gform_confirmation_message'>Merci !</div>").build()
                }
            }
        }
        serveur.start()
        val envoi = EnvoiSignalement(clientSignalement(OkHttpClient()), serveur.url("/faire-un-signalement/").toString())
        val s = Signalement(OBJETS_VILLE[1], "Balançoire cassée", "Parc de Bourgchevreuil", "Camille", "Martin", "camille@example.org")
        assertEquals(ResultatEnvoi.Envoye("Merci !"), envoi.envoyer(s, byteArrayOf(1, 2, 3)))

        assertEquals(3, requetes.size)
        val photo = requetes[1].second
        assertTrue(photo.contains("name=\"_gform_file_upload_nonce_5_7\""))
        assertTrue(photo.contains("filename=\"signalement.jpg\""))
        val idUnique = Regex("name=\"gform_unique_id\"\\r\\n(?:.*\\r\\n)*?\\r\\n(\\w+)").find(photo)!!.groupValues[1]

        val champs = requetes[2].second.split('&').associate {
            val (k, v) = it.split('=', limit = 2); URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
        assertEquals("Entretien aires de jeux", champs["input_13"])
        assertEquals("Camille", champs["input_4.3"])
        assertEquals("Martin", champs["input_4.6"])
        assertEquals("", champs["input_14"])
        assertEquals("on", champs["rgpd-checkbox"])
        assertEquals(idUnique, champs["gform_unique_id"])
        assertTrue(champs["gf_zero_spam_key"]!!.length > 20)
        assertTrue(champs["state_5"]!!.isNotEmpty())
        assertEquals("""{"input_7":[{"temp_filename":"x_input_7_o_1.jpg","uploaded_filename":"signalement.jpg"}]}""", champs["gform_uploaded_files"])
        serveur.close()
    }

    /** Comme un navigateur : le cookie de la page repart avec chaque envoi, et une redirection après le POST est suivie en GET. */
    @Test
    fun cookiesEtRedirectionApresEnvoi() = runTest {
        val serveur = MockWebServer()
        val requetes = mutableListOf<Triple<String, String, String?>>()
        serveur.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requetes) { requetes += Triple(request.method ?: "", request.url.encodedPath, request.headers["Cookie"]) }
                val base = serveur.url("/").toString().removeSuffix("/").replace("/", "\\/")
                return when {
                    request.url.encodedPath == "/merci/" -> MockResponse.Builder()
                        .body("<div id='gform_confirmation_message_5' class='gform_confirmation_message'>Merci !</div>").build()
                    request.method == "GET" -> MockResponse.Builder()
                        .body(page.replace("https:\\/\\/www.ville-cesson-sevigne.fr", base))
                        .setHeader("Set-Cookie", "session=abc; Path=/").build()
                    else -> MockResponse.Builder().code(302).setHeader("Location", "/merci/").build()
                }
            }
        }
        serveur.start()
        val envoi = EnvoiSignalement(clientSignalement(OkHttpClient()), serveur.url("/faire-un-signalement/").toString())
        val s = Signalement(OBJETS_VILLE[1], "Balançoire cassée", "Parc de Bourgchevreuil", "Camille", "Martin", "camille@example.org")
        assertEquals(ResultatEnvoi.Envoye("Merci !"), envoi.envoyer(s, null))
        assertEquals(listOf("GET", "POST", "GET"), requetes.map { it.first })
        assertEquals("/merci/", requetes[2].second)
        assertEquals(listOf(null, "session=abc", "session=abc"), requetes.map { it.third })
        serveur.close()
    }

    @Test
    fun objetInconnuRenvoieAuSite() = runTest {
        val serveur = MockWebServer()
        serveur.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse.Builder().body(page).build()
        }
        serveur.start()
        val envoi = EnvoiSignalement(clientSignalement(OkHttpClient()), serveur.url("/faire-un-signalement/").toString())
        val s = Signalement("Nids-de-poule", "Trou", "Rue", "A", "B", "a@b.fr")
        assertEquals(ResultatEnvoi.FormulaireChange, envoi.envoyer(s, null))
        serveur.close()
    }
}
