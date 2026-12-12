package com.yogistudio.cesson.core.donnees

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.UserAgent
import okhttp3.OkHttpClient

/**
 * Client Ktor sur un client OkHttp déjà réglé (cache HTTP, délais, cookies) : les requêtes partent exactement comme
 * avant le passage à Ktor. Les redirections restent suivies par OkHttp (Ktor les coupe d'habitude pour les suivre
 * lui-même) : les cookies d'une redirection passent par le CookieJar d'OkHttp, et un POST suivi d'une redirection
 * devient un GET, comme dans un navigateur. Même User-Agent qu'avant (celui d'OkHttp).
 */
fun clientHttp(okHttp: OkHttpClient): HttpClient = HttpClient(OkHttp) {
    followRedirects = false
    expectSuccess = false
    install(UserAgent) { agent = "okhttp/${okhttp3.OkHttp.VERSION}" }
    engine {
        preconfigured = okHttp
        config {
            followRedirects(true)
            followSslRedirects(true)
        }
    }
}
