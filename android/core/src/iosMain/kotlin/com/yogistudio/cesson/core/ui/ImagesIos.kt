package com.yogistudio.cesson.core.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

actual fun decoderImage(octets: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(octets).toComposeImageBitmap() }.getOrNull()
