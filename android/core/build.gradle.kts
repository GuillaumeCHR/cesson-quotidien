// Socle partagé par tous les domaines : modèle commun (miroir de backend/cesson/commun/modele.py),
// lecture du manifest, cache disque hors connexion, préférences locales, thème et composants.
// Module Kotlin Multiplatform : pour l'instant la seule cible est Android. commonMain reçoit le code
// sans dépendance à Android ni à java.time ; réseau par Ktor (moteur OkHttp sur Android).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.yogistudio.cesson.core"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        androidResources { enable = true }
        withHostTestBuilder {}.configure { isReturnDefaultValues = true }
        // Même cible que les autres modules (sourceCompatibility 17), sans exiger un JDK 17 installé.
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    // Cibles iOS : sur Linux, Kotlin compile le code commun pour iOS (klib) sans pouvoir lier l'app, ce qui suffit à
    // vérifier que commonMain n'utilise rien d'Android ni de Java. L'app iOS elle-même se construit sur la CI (macOS).
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.datetime)
            api(libs.ktor.client.core)
            api(libs.androidx.datastore.preferences.core)
            api(libs.cmp.runtime)
            api(libs.cmp.foundation)
            api(libs.cmp.ui)
            api(libs.cmp.material3)
            api(libs.cmp.material.icons)
        }
        androidMain.dependencies {
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.coroutines.android)
            api(libs.okhttp)
            api(libs.ktor.client.okhttp)
            api(libs.androidx.datastore.preferences)
            implementation(libs.androidx.core.ktx)

            api(project.dependencies.platform(libs.androidx.compose.bom))
            api(libs.androidx.compose.ui)
            api(libs.androidx.compose.material3)
            api(libs.androidx.compose.material.icons)
            api(libs.androidx.compose.ui.tooling.preview)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit4)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp.mockwebserver)
        }
    }
}
