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
        versionCode = 11
        versionName = "0.11.0"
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
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("test")
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            // Version de test non « débogable » : Android l'optimise comme une vraie appli (défilement bien plus fluide)
            isDebuggable = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("test")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Pas de dépendance aux services Google (GrapheneOS, F-Droid)
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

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
