package com.yogistudio.cesson.core.ui

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

// Mêmes fichiers que les polices Android (core/src/androidMain/res/font), copiés dans l'app iOS par le projet Xcode.
// Absents, l'app garde la police du système au lieu de planter.
actual val Atkinson: FontFamily = famille(
    police("atkinson_regular", FontWeight.Normal),
    police("atkinson_italic", FontWeight.Normal, FontStyle.Italic),
    police("atkinson_bold", FontWeight.Bold),
)

actual val RobotoFlex: FontFamily = famille(
    police("roboto_flex", FontWeight.Normal, graisse = 400),
    police("roboto_flex", FontWeight.Medium, graisse = 500),
    police("roboto_flex", FontWeight.SemiBold, graisse = 600),
)

private fun famille(vararg polices: Font?): FontFamily =
    polices.filterNotNull().takeIf { it.size == polices.size }?.let { FontFamily(it) } ?: FontFamily.Default

/** [graisse] : axe « wght » d'une police variable ; null pour une police ordinaire. */
private fun police(fichier: String, poids: FontWeight, style: FontStyle = FontStyle.Normal, graisse: Int? = null): Font? {
    val chemin = NSBundle.mainBundle.pathForResource(fichier, ofType = "ttf") ?: return null
    return Font(
        identity = "$fichier-${graisse ?: poids.weight}",
        getData = { NSData.dataWithContentsOfFile(chemin)?.octets() ?: ByteArray(0) },
        weight = poids,
        style = style,
        variationSettings = graisse?.let { FontVariation.Settings(FontVariation.weight(it)) } ?: FontVariation.Settings(),
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.octets(): ByteArray = ByteArray(length.toInt()).also { t ->
    if (t.isNotEmpty()) t.usePinned { memcpy(it.addressOf(0), bytes, length) }
}
