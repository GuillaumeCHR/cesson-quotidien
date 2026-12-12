package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.donnees.clientHttp
import io.ktor.client.HttpClient
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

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

private class CookiesEnMemoire : CookieJar {
    private val cookies = mutableMapOf<String, Cookie>()
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { this.cookies["${it.domain}|${it.path}|${it.name}"] = it }
    }
    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.values.filter { it.matches(url) }
}
