// Domaine équipements : horaires de la piscine, de la médiathèque, du golf et de la Base Sports Nature.
// Module Kotlin Multiplatform : code commun dans commonMain, ce qui dépend d'Android dans androidMain.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.yogistudio.cesson.equipements"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTestBuilder {}
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    // Cibles iOS : compilées sur Linux pour vérifier le code commun (voir core/build.gradle.kts).
    iosArm64()
    iosSimulatorArm64()
    jvm("desktop") // fenêtre de mise au point sur Linux (module desktop)

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit4)
        }
    }
}
