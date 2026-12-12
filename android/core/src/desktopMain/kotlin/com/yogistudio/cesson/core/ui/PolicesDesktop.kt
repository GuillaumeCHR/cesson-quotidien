package com.yogistudio.cesson.core.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

// Mêmes fichiers que les polices Android (core/src/androidMain/res/font), lus dans le classpath.
actual val Atkinson: FontFamily = FontFamily(
    Font("atkinson_regular.ttf", FontWeight.Normal),
    Font("atkinson_italic.ttf", FontWeight.Normal, FontStyle.Italic),
    Font("atkinson_bold.ttf", FontWeight.Bold),
)

actual val RobotoFlex: FontFamily = FontFamily(
    Font("roboto_flex.ttf", FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font("roboto_flex.ttf", FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font("roboto_flex.ttf", FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)
