import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

fun loadRootDotEnv(): Map<String, String> {
    val envFile = rootProject.file(".env")
    if (!envFile.exists()) return emptyMap()
    val result = linkedMapOf<String, String>()
    envFile.readLines(Charsets.UTF_8).forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) return@forEach
        val idx = line.indexOf('=')
        if (idx <= 0) return@forEach
        val key = line.substring(0, idx).trim()
        var value = line.substring(idx + 1).trim()
        if ((value.startsWith("\"") && value.endsWith("\"")) ||
            (value.startsWith("'") && value.endsWith("'"))
        ) {
            if (value.length >= 2) value = value.substring(1, value.length - 1)
        }
        result[key] = value
    }
    return result
}

fun quoteForBuildConfig(raw: String?): String {
    val escaped = (raw ?: "")
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "")
        .replace("\r", "")
    return "\"$escaped\""
}

val rootDotEnv = loadRootDotEnv()

android {
    namespace = "com.mnemo.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mnemo.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "mode"
    productFlavors {
        create("offline") {
            dimension = "mode"
            applicationIdSuffix = ".offline"
            buildConfigField("boolean", "IS_HYBRID_FLAVOR", "false")
            buildConfigField("String", "ELEVENLABS_API_KEY", "\"\"")
            buildConfigField("String", "ELEVENLABS_AGENT_ID", "\"\"")
            buildConfigField("String", "ELEVENLABS_VOICE_ID", "\"\"")
            buildConfigField("String", "ELEVENLABS_PROXY_URL", "\"\"")
            buildConfigField("String", "ELEVENLABS_PROXY_TOKEN", "\"\"")
            buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", "\"\"")
            buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"\"")
            buildConfigField("String", "CLOUDFLARE_WORKER_URL", "\"\"")
        }
        create("hybrid") {
            dimension = "mode"
            applicationIdSuffix = ".hybrid"
            buildConfigField("boolean", "IS_HYBRID_FLAVOR", "true")
            // Never bake ElevenLabs API keys or proxy bearer tokens into APKs; optional user runtime config only.
            buildConfigField("String", "ELEVENLABS_API_KEY", "\"\"")
            buildConfigField("String", "ELEVENLABS_AGENT_ID", "\"\"")
            buildConfigField(
                "String",
                "ELEVENLABS_VOICE_ID",
                quoteForBuildConfig(rootDotEnv["ELEVENLABS_VOICE_ID"]?.ifBlank { null } ?: "cjVigY5qzO86Huf0OWal")
            )
            buildConfigField("String", "ELEVENLABS_PROXY_URL", quoteForBuildConfig(rootDotEnv["ELEVENLABS_PROXY_URL"]))
            buildConfigField("String", "ELEVENLABS_PROXY_TOKEN", "\"\"")
            buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", quoteForBuildConfig(rootDotEnv["GOOGLE_OAUTH_CLIENT_ID"]))
            buildConfigField(
                "String",
                "GOOGLE_WEB_CLIENT_ID",
                quoteForBuildConfig(
                    rootDotEnv["GOOGLE_WEB_CLIENT_ID"]?.ifBlank { null }
                        ?: rootDotEnv["GOOGLE_OAUTH_CLIENT_ID"]
                )
            )
            buildConfigField("String", "CLOUDFLARE_WORKER_URL", quoteForBuildConfig(rootDotEnv["CLOUDFLARE_WORKER_URL"]))
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            languageVersion.set(KotlinVersion.KOTLIN_2_0)
            apiVersion.set(KotlinVersion.KOTLIN_2_0)
        }
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = true
        shaders = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Project module dependencies
    implementation(project(":core:model"))
    implementation(project(":core:database"))
    implementation(project(":core:security"))
    implementation(project(":intelligence"))
    implementation(project(":connectors"))

    // Compose BOM
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    // Android Core & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Compose UI & Material 3
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // Navigation Compose
    implementation(libs.androidx.navigation.compose)

    // Coroutines
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // Security & Biometrics
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)
    constraints {
        implementation("androidx.fragment:fragment:1.5.4") {
            because("Fix 16-bit requestCode crash with androidx.activity:1.9.3 ActivityResultRegistry")
        }
    }

    // Offline Voice & Speech Recognition (Vosk)
    implementation(libs.vosk.android)
    implementation("net.java.dev.jna:jna:5.13.0@aar")

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // ElevenLabs Conversational AI & Play Services Auth (strictly hybrid flavor only; excluded from offline APK)
    "hybridImplementation"(libs.elevenlabs.android)
    "hybridImplementation"(libs.play.services.auth)

    // Tooling & Tests
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
