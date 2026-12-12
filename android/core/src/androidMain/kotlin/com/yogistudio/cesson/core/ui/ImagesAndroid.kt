package com.yogistudio.cesson.core.ui

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun decoderImage(octets: ByteArray): ImageBitmap? =
    runCatching { BitmapFactory.decodeByteArray(octets, 0, octets.size)?.asImageBitmap() }.getOrNull()
