import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from keystore.properties (not committed).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "online.vikou.ripstream"
    compileSdk = 35

    defaultConfig {
        applicationId = "online.vikou.ripstream"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "1.4.1"
        // Defaults shown on first launch. Set them in ~/.gradle/gradle.properties
        // (ripstream.server=https://rip.example.com, ripstream.navidromeWeb=https://music.example.com)
        // or pass -Pripstream.server=... ; see docs/ANDROID.md.
        fun prop(name: String) = (project.findProperty(name) as String?).orEmpty()
        buildConfigField("String", "DEFAULT_SERVER", "\"${prop("ripstream.server")}\"")
        buildConfigField("String", "NAVIDROME_WEB", "\"${prop("ripstream.navidromeWeb")}\"")
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.01.01")
    implementation(composeBom)
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Network tests of the Lidarr-mode link reader (run with RIPSTREAM_NET_TESTS=1, see docs/LIDARR.md)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
