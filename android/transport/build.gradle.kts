// Domaine transport : prochains départs STAR (métro b et bus) demandés directement à STAR, lignes de Cesson
// (puis trains à la halte, vélos et parcs-relais).
// Module Kotlin Multiplatform : code commun dans commonMain, ce qui dépend d'Android dans androidMain.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.yogistudio.cesson.transport"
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
            implementation(libs.jb.lifecycle.runtime.compose)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit4)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp.mockwebserver)
        }
    }
}
