package com.yogistudio.cesson.core.texte

import platform.Foundation.NSRecursiveLock

actual class Verrou actual constructor() {
    private val verrou = NSRecursiveLock()

    actual fun <T> avec(bloc: () -> T): T {
        verrou.lock()
        try {
            return bloc()
        } finally {
            verrou.unlock()
        }
    }
}
