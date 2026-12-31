package com.yogistudio.cesson.core.modele

import com.yogistudio.cesson.core.texte.decimales
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Distance à vol d'oiseau en mètres (assez précise à l'échelle d'une agglomération). */
fun distanceM(a: Coord, b: Coord): Double =
    hypot((b.lon - a.lon) * 111_320 * cos((a.lat * (PI / 180))), (b.lat - a.lat) * 110_540)

/** « 350 m », « 1,2 km ». */
fun formaterDistance(m: Double): String =
    if (m < 1000) "${(m / 10).roundToInt() * 10} m" else decimales(m / 1000, 1) + " km"
