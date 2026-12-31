plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The release workflow passes the version in with -PappVersion=0.1.1 (the same number as the Windows app).
val appVersion = (findProperty("appVersion") as String?) ?: "0.1.1"
val appVersionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "com.simplemodding.adbtool"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.simplemodding.adbtool"
        // Wireless debugging (and pairing codes) only exist on Android 11 and newer.
        minSdk = 30
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersion
    }

    // The release workflow supplies a stable key through these variables so updates install over older builds.
    // Without them (for example a local build) the debug key is used.
    val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
    packaging {
        resources.excludes += setOf(
            "META-INF/versions/**",
            "META-INF/*.version",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            "META-INF/DEPENDENCIES",
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
        )
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Needed by the bundled ADB protocol code (libadb-android, copied into this project).
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")
    implementation("com.github.MuntashirAkon.spake2-java:spake2-java:3.0.0")
    // Used only to create the app's own self-signed certificate.
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.87")
    // TLS 1.3 with key export, which pairing needs; the system copy hides it from apps.
    implementation("org.conscrypt:conscrypt-android:2.5.3")
}
