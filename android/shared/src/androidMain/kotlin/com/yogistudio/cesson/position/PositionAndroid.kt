package com.yogistudio.cesson.position

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.yogistudio.cesson.core.modele.Coord
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.time.Instant

/** Localisation sur Android : LocationManager, sans les services Google. */
private object Localisation {
    fun autorisee(context: Context): Boolean = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission") // vérifiée par autorisee() juste avant
    suspend fun localiser(context: Context, ageMaxS: Int = AGE_MAX_TRI_S): Coord? {
        if (!autorisee(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val fournisseurs = lm.getProviders(true)
        val recente = fournisseurs.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < ageMaxS * 1000L }
            .maxByOrNull { it.time }
        val loc = recente ?: withTimeoutOrNull(15_000) { courante(lm, fournisseurs) }
            ?: if (ageMaxS < AGE_MAX_TRI_S) null
            else fournisseurs.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        return loc?.let { Coord(it.latitude, it.longitude) }
            ?.also { Position.retenir(it, Instant.fromEpochMilliseconds(loc.time)) }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun courante(lm: LocationManager, fournisseurs: List<String>): Location? {
        // Le réseau (Wi-Fi, antennes) répond en une seconde ; s'il ne sait pas, le GPS.
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { it in fournisseurs }
            .forEach { f -> mesurer(lm, f)?.let { return it } }
        return null
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun mesurer(lm: LocationManager, f: String): Location? {
        return suspendCancellableCoroutine { suite ->
            if (Build.VERSION.SDK_INT >= 30) {
                val annulation = CancellationSignal()
                suite.invokeOnCancellation { annulation.cancel() }
                lm.getCurrentLocation(f, annulation, { it.run() }) { suite.resume(it) }
            } else {
                // Un objet complet, pas une lambda : avant Android 11, les autres méthodes de LocationListener n'ont pas
                // d'implémentation par défaut et l'app plante quand le système les appelle.
                val ecoute = object : LocationListener {
                    override fun onLocationChanged(location: Location) { if (suite.isActive) suite.resume(location) }
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                suite.invokeOnCancellation { lm.removeUpdates(ecoute) }
                lm.requestSingleUpdate(f, ecoute, android.os.Looper.getMainLooper())
            }
        }
    }
}

@Composable
actual fun rememberDemandePosition(ageMaxS: Int): DemandePosition {
    val context = LocalContext.current
    val portee = rememberCoroutineScope()
    var enCours by remember { mutableStateOf(false) }
    var echec by remember { mutableStateOf(false) }
    fun localiser() = portee.launch {
        enCours = true
        echec = false
        echec = Localisation.localiser(context, ageMaxS) == null
        enCours = false
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) localiser() else echec = true
    }
    return DemandePosition(enCours, echec) {
        if (Localisation.autorisee(context)) localiser()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}

/** Relève la position sans rien demander, si l'autorisation est déjà donnée et la position pas encore connue. */
@Composable
actual fun LocaliserSiAutorise() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { if (Position.actuelle.value == null) Localisation.localiser(context) }
}
