// Domaine pratique : carburants (puis déchets, défibrillateurs, accessibilité, bornes).
// Module Kotlin Multiplatform : code commun dans commonMain, ce qui dépend d'Android dans androidMain.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.yogistudio.cesson.pratique"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
        }
        minSdk = libs.versions.minSdk.get().toInt()
        androidResources { enable = true }
        withHostTestBuilder {}
        // Tests sur téléphone (photo du signalement) : ANDROID_SERIAL=… ./gradlew :pratique:connectedAndroidDeviceTest
        withDeviceTestBuilder {}.configure { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    // Cibles iOS : compilées sur Linux pour vérifier le code commun (voir core/build.gradle.kts).
    iosArm64()
    iosSimulatorArm64()
    jvm("desktop") // fenêtre de mise au point sur Linux (module desktop)

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            implementation(project(":equipements"))
        }
        // Signalement : appareil photo (TakePicture) et FileProvider pour les téléphones d'avant Android 10.
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit4)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp.mockwebserver)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.junit4)
            implementation(libs.androidx.test.runner)
        }
    }
}
