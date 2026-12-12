package com.yogistudio.cesson.core.texte

actual class Verrou actual constructor() {
    actual fun <T> avec(bloc: () -> T): T = synchronized(this) { bloc() }
}
