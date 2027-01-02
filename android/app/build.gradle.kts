plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.opensecond"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.opensecond"
        minSdk = 29          // Android 10
        targetSdk = 35
        versionCode = 16
        versionName = "0.14.0"
    }

    signingConfigs {
        // Clé de TEST, publique, commune à toutes les constructions : permet de mettre à jour l'APK
        // de test sans désinstaller. La version publiée aura sa propre clé, gardée secrète.
        create("test") {
            storeFile = file("opensecond-test.keystore")
            storePassword = "opensecond-test"
            keyAlias = "test"
            keyPassword = "opensecond-test"
        }
        // Clé PUBLIQUE de l'appli : jamais dans le dépôt. GitHub la fournit à partir des secrets
        // RELEASE_KEYSTORE_B64 et RELEASE_PASSWORD, seulement quand on publie une version (tag v…).
        val ks = System.getenv("RELEASE_KEYSTORE")
        if (ks != null) create("release") {
            storeFile = file(ks)
            storePassword = System.getenv("RELEASE_PASSWORD")
            keyAlias = "opensecond"
            keyPassword = System.getenv("RELEASE_PASSWORD")
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("test")
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            // Version de test non « débogable » : Android l'optimise comme une vraie appli (défilement bien plus fluide)
            isDebuggable = false
            // Même optimisation que la version publique, pour tester exactement ce qui sera publié
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "IS_TEST", "true")
            buildConfigField("String", "DRIVE_CLIENT_ID", "\"293362328955-spbbfrmmancvjevs7huudt040pui5a68.apps.googleusercontent.com\"")
        }
        release {
            // Réduction du code (R8) : APK bien plus léger, testée d'abord dans la version de test
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sans la clé secrète (ex. construction par F-Droid), l'APK sort non signé : F-Droid le signe lui-même
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("boolean", "IS_TEST", "false")
            // Identifiant Google de la version publique (paquet app.opensecond + clé publique)
            buildConfigField("String", "DRIVE_CLIENT_ID", "\"293362328955-41v5gspr26djk6bqt2gjs1k4qkcga35m.apps.googleusercontent.com\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    // Pas de dépendance aux services Google (GrapheneOS, F-Droid)
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Les notes de version (textes des catalogues) sont copiées dans l'appli pour la fenêtre « Nouveautés »
val copyWhatsNew by tasks.registering(Copy::class) {
    from("../../fastlane/metadata/android") { include("fr-FR/changelogs/*.txt", "en-US/changelogs/*.txt") }
    into(layout.buildDirectory.dir("generated/nouveautes/nouveautes"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/nouveautes"))
tasks.named("preBuild") { dependsOn(copyWhatsNew) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")   // sauvegarde serveur / WebDAV
    implementation("com.google.zxing:core:3.5.3")          // lecture du QR code d'appairage (sans service Google)

    val camerax = "1.4.1"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-common:$media3")
}
