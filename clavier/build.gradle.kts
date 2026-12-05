plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "fr.clavierbt"
    compileSdk = 34

    defaultConfig {
        applicationId = "fr.clavierbt"
        // Le mode « clavier Bluetooth » d'Android existe depuis Android 9.
        minSdk = 28
        targetSdk = 34
        versionCode = runNumber
        versionName = "1.$runNumber"
    }

    // Même clé fixe que « Mon traitement » : les mises à jour s'installent par-dessus.
    signingConfigs {
        create("perso") {
            storeFile = file("../app/perso.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("perso")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
