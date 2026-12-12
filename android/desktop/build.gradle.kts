// Fenêtre de mise au point sur Linux : les écrans partagés (module shared) au format d'un téléphone, avec les vraies
// données, pour retoucher l'interface sans iPhone ni simulateur. Pas une app à distribuer : ./gradlew :desktop:run
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// Mêmes réglages que l'app Android (app/build.gradle.kts) : adresse des données, clé STAR hors du dépôt, contact.
val donneesUrl = providers.gradleProperty("cesson.donneesUrl").orNull ?: "http://127.0.0.1:8000/"
val starCle: String = providers.gradleProperty("cesson.starCle").orNull
    ?: File(System.getProperty("user.home"), ".config/cesson/star.env").takeIf { it.isFile }?.readLines()
        ?.firstOrNull { it.startsWith("cle_api=") }?.substringAfter("=")?.trim()?.trim('"', '\'')
    ?: ""
val contact = providers.gradleProperty("cesson.contact").getOrElse("contact@example.org")

dependencies {
    implementation(project(":shared"))
    implementation(project(":core"))
    implementation(project(":pratique"))
    implementation(project(":transport"))
    implementation(compose.desktop.currentOs)
}

compose.desktop {
    application {
        mainClass = "com.yogistudio.cesson.desktop.MainKt"
        jvmArgs += listOf(
            "-Dcesson.donneesUrl=$donneesUrl",
            "-Dcesson.starCle=${starCle.filter { it.isLetterOrDigit() }}",
            "-Dcesson.contact=$contact",
        )
    }
}
