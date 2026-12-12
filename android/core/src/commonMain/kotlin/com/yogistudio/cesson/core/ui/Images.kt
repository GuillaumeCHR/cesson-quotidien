package com.yogistudio.cesson.core.ui

import androidx.compose.ui.graphics.ImageBitmap

/** Image JPEG ou PNG décodée pour Compose, ou null si les octets ne sont pas une image lisible. */
expect fun decoderImage(octets: ByteArray): ImageBitmap?
