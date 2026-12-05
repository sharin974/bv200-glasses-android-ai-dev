import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bvlab.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bvlab.app"
        minSdk = 29          // WifiNetworkSpecifier (connexion au hotspot des lunettes)
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0-test"
    }

    // Signature des APK publiés : clé hors dépôt, décrite dans keystore.properties (non versionné).
    // Sans ce fichier, la build release n'est simplement pas signée (compilez en debug).
    val ksFile = rootProject.file("keystore.properties")
    if (ksFile.exists()) {
        val ks = Properties().apply { ksFile.inputStream().use { load(it) } }
        signingConfigs {
            create("release") {
                storeFile = file(ks.getProperty("storeFile"))
                storePassword = ks.getProperty("storePassword")
                keyAlias = ks.getProperty("keyAlias")
                keyPassword = ks.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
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
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    // Santé Connect (remplace Google Fit) : FC et pas de la montre
    implementation("androidx.health.connect:connect-client:1.1.0-alpha11")

    // Assistant IA : SDK officiel Anthropic (Claude)
    implementation("com.anthropic:anthropic-java:3.16.0")
}
