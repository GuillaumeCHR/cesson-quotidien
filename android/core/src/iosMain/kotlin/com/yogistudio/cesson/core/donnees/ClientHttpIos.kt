package com.yogistudio.cesson.core.donnees

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

/** Client Ktor sur NSURLSession : cache HTTP, cookies et redirections gérés par iOS ; mêmes délais que sur Android. */
fun clientHttpIos(delaiSecondes: Double = 20.0): HttpClient = HttpClient(Darwin) {
    expectSuccess = false
    engine {
        configureSession { timeoutIntervalForRequest = delaiSecondes }
    }
}
