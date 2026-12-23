// Écrans partagés entre Android et iOS : accueil, onglets, réglages, guide, intro. L'app Android (app) et l'app iOS
// (iosApp) n'y ajoutent que l'entrée, les notifications, le widget et ce qui touche au système.
// Module Kotlin Multiplatform : code commun dans commonMain, ce qui dépend d'Android dans androidMain.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.yogistudio.cesson.shared"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTestBuilder {}
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    // Cibles iOS : compilées sur Linux pour vérifier le code commun (voir core/build.gradle.kts).
    // Sur macOS, elles donnent le framework Shared, lié par le projet Xcode (iosApp/project.yml).
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    jvm("desktop") // fenêtre de mise au point sur Linux (module desktop)

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            implementation(project(":actus"))
            implementation(project(":eau"))
            implementation(project(":environnement"))
            implementation(project(":equipements"))
            implementation(project(":familles"))
            implementation(project(":pratique"))
            implementation(project(":transport"))
            implementation(libs.jb.lifecycle.runtime.compose)
            implementation(libs.jb.navigation.compose)
        }
        // Position, permission de notification, réglages système et carte osmdroid.
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.osmdroid.android)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit4)
        }
    }
}
