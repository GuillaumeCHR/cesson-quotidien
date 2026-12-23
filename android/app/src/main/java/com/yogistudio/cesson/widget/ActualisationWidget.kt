package com.yogistudio.cesson.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Change à chaque demande d'actualisation : un widget en cours d'affichage relit alors le cache et les réglages. */
internal val versionWidget = MutableStateFlow(0)

/** Redessine les widgets avec les données en cache et les réglages du moment. */
suspend fun actualiserWidgets(context: Context) {
    versionWidget.update { it + 1 }
    runCatching { WidgetCesson().updateAll(context.applicationContext) }
}
