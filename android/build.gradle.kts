plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// Compatibilité avec les anciens Android, dans chaque module : un appel à une fonction plus récente que minSdk est
// une erreur fatale, donc vérifiée aussi par l'analyse rapide de la version signée (lintVital). Voir
// docs/COMPATIBILITE.md.
val compatibilite: com.android.build.api.dsl.Lint.() -> Unit = {
    abortOnError = true
    fatal += listOf("NewApi", "InlinedApi", "WrongConstant")
}
subprojects {
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> { lint(compatibilite) }
    }
    // Modules partagés avec l'iPhone : sans le module lint d'Android, leur code Android n'est pas analysé du tout.
    pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
        pluginManager.apply("com.android.lint")
        extensions.configure<com.android.build.api.dsl.Lint> { compatibilite() }
    }
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> { lint(compatibilite) }
    }
}
