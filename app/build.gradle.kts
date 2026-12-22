plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "sk.altea.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "sk.altea.launcher"
        minSdk = 24          // Android 7.0+ (väčšina čínskych rádií)
        targetSdk = 35
        versionCode = 26
        versionName = "3.1.1"
    }

    // Stály podpisový kľúč: na GitHube zo Secrets (premenné prostredia), lokálne ~/.android/debug.keystore.
    // Je to ten istý kľúč – inak by sa APK nedalo nainštalovať ako aktualizácia. Do repozitára nikdy nepatrí.
    val keystorePath = System.getenv("POLARIS_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) create("stable") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("POLARIS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("POLARIS_KEY_ALIAS")
            keyPassword = System.getenv("POLARIS_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "stable" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1") // záloha na USB kľúč (SAF)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Offline vektorové mapy (bez internetu, bez Google služieb)
    implementation("org.mapsforge:mapsforge-map-android:0.25.0")
    implementation("org.mapsforge:mapsforge-themes:0.25.0")
    implementation("com.caverock:androidsvg:1.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // v testoch na PC je org.json z Androidu iba prázdna náhrada
}
