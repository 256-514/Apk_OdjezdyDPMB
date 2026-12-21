import java.util.Properties

// hesla k podpisovému klíči z keystore.properties (není na GitHubu)
val podpis = Properties().apply {
    val soubor = rootProject.file("keystore.properties")
    if (soubor.exists()) soubor.inputStream().use { load(it) }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cz.odjezdy.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "cz.odjezdy.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // jen 64bit ARM (Honor 200 i všechny novější telefony) – appka je o desítky MB menší
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        create("release") {
            storeFile = podpis.getProperty("storeFile")?.let { file(it) }
            storePassword = podpis.getProperty("storePassword")
            keyAlias = podpis.getProperty("keyAlias")
            keyPassword = podpis.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isMinifyEnabled = true
            // vyhodí nepoužité obrázky, texty a další zdroje
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    packaging {
        // licenční a metadata soubory knihoven appka nepotřebuje
        resources {
            excludes += setOf(
                "META-INF/*.version",
                "META-INF/*.kotlin_module",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "kotlin/**",
                "DebugProbesKt.bin"
            )
        }
    }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0") // pridano manualne
    implementation("org.jsoup:jsoup:1.18.3") // pridano manualne
    implementation("org.maplibre.gl:android-sdk:13.7.1") // pridano manualne
    implementation("com.google.zxing:core:3.5.3") // pridano manualne
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}