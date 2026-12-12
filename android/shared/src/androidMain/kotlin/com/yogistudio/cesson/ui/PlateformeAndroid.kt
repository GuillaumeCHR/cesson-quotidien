package com.yogistudio.cesson.ui

import android.Manifest
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.yogistudio.cesson.core.preferences.AFFICHAGE_CLAIR
import com.yogistudio.cesson.core.preferences.AFFICHAGE_SOMBRE

actual val NOM_SYSTEME: String = "Android"

/** Notifications permises : toujours avant Android 13, sinon selon la permission POST_NOTIFICATIONS. */
fun notificationsAutorisees(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
actual fun rememberAutorisationNotifications(onResultat: (Boolean) -> Unit): AutorisationNotifications {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResultat)
    return remember(context, permission) {
        object : AutorisationNotifications {
            override fun autorisees() = notificationsAutorisees(context)
            override fun demander() {
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            override fun ouvrirReglages() {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
        }
    }
}

/**
 * Android 12+ : le choix est aussi confié au système, pour que l'écran de démarrage et les fenêtres de l'app
 * (avant même que Compose ne dessine) suivent le même thème. Avant Android 12, seul l'affichage de l'app suit.
 */
@Composable
actual fun rememberAffichageSysteme(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { mode -> appliquerAffichageSysteme(context, mode) } }
}

private fun appliquerAffichageSysteme(context: Context, mode: String) {
    if (Build.VERSION.SDK_INT < 31) return
    val uiMode = context.getSystemService(UiModeManager::class.java) ?: return
    uiMode.setApplicationNightMode(
        when (mode) {
            AFFICHAGE_CLAIR -> UiModeManager.MODE_NIGHT_NO
            AFFICHAGE_SOMBRE -> UiModeManager.MODE_NIGHT_YES
            else -> UiModeManager.MODE_NIGHT_AUTO
        },
    )
}

@Composable
actual fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
