import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use(::load)
}
val releaseStoreFile = System.getenv("LISA_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    ?: keystoreProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.lisa.ai"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.lisa.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        ndk {
            // Vosk ships native libs; keep phone + emulator ABIs (drop legacy x86).
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        val localProps = Properties().apply {
            val f = rootProject.file("local.properties")
            if (f.exists()) {
                f.inputStream().use { input -> load(input) }
            }
        }
        val geminiModel = (localProps.getProperty("LISA_GEMINI_MODEL") ?: "gemini-3.5-flash-lite").trim()
        buildConfigField("String", "GEMINI_MODEL", "\"$geminiModel\"")
    }

    signingConfigs {
        create("lisaRelease") {
            if (!releaseStoreFile.isNullOrBlank()) {
                storeFile = file(releaseStoreFile)
                storePassword = System.getenv("LISA_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: keystoreProps.getProperty("storePassword")
                keyAlias = System.getenv("LISA_KEY_ALIAS")?.takeIf { it.isNotBlank() }
                    ?: keystoreProps.getProperty("keyAlias")
                keyPassword = System.getenv("LISA_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            val hasKey = !releaseStoreFile.isNullOrBlank() && file(releaseStoreFile).exists()
            signingConfig = if (hasKey) {
                signingConfigs.getByName("lisaRelease")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.3")
    // Gemini Live full-duplex voice WebSocket transport (LV protocol).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Offline wake-word engine (Vosk) + its JNA native bridge.
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
