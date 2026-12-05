import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Built-in Gemini key for AI Shot. Never committed: it comes from android/local.properties
// (lumiq.geminiKey=...) or the LUMIQ_GEMINI_KEY environment variable (Codemagic secret).
val builtInGeminiKey: String = run {
    val local = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { local.load(it) }
    (local.getProperty("lumiq.geminiKey") ?: System.getenv("LUMIQ_GEMINI_KEY") ?: "").trim()
}

// Optional Groq key for AI Shot's fast second AI: android/local.properties (lumiq.groqKey=...) or LUMIQ_GROQ_KEY.
val builtInGroqKey: String = run {
    val local = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { local.load(it) }
    (local.getProperty("lumiq.groqKey") ?: System.getenv("LUMIQ_GROQ_KEY") ?: "").trim()
}

// In-app updates. GitHub Actions (.github/workflows/android-release.yml) passes a versionCode that grows
// with every build, and the owner/repo whose public Releases the app checks. Local and Codemagic builds
// keep the fixed fallback below. Set LUMIQ_UPDATE_REPO to an empty string to build without the updater.
val ciVersionCode: Int? = System.getenv("LUMIQ_VERSION_CODE")?.trim()?.takeIf { it.isNotEmpty() }?.let {
    it.toIntOrNull()?.takeIf { code -> code in 1..2_100_000_000 } ?: error("LUMIQ_VERSION_CODE must be a positive integer, got '$it'")
}
// Shown version: every GitHub build counts up the last number (3.2.5, 3.2.6, ...) from its versionCode,
// which the workflow sets to 100 + run number. Change VERSION_BASE for a bigger release (e.g. "3.3").
// Local and Codemagic builds show 3.2.1.
val VERSION_BASE = "3.2"
val appVersionName: String = "$VERSION_BASE.${ciVersionCode?.let { (it - 100).coerceAtLeast(1) } ?: 1}-android"
val updateRepo: String = (System.getenv("LUMIQ_UPDATE_REPO") ?: "r3hal/lumiq").trim().also {
    require(it.isEmpty() || Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(it)) { "LUMIQ_UPDATE_REPO must look like owner/repo" }
}

// AI Shot learning server (ai-server on Cloudflare). LUMIQ_LEARNING_URL overrides it; "off" builds without
// the "Help AI Shot learn" feature.
val learningUrl: String = (System.getenv("LUMIQ_LEARNING_URL")?.trim()?.takeIf { it.isNotEmpty() } ?: "https://lumiq-ai.tsmanatomic.workers.dev")
    .let { if (it.equals("off", ignoreCase = true)) "" else it }.trimEnd('/').also {
    require(it.isEmpty() || Regex("^https://[A-Za-z0-9.-]+(/[A-Za-z0-9._~/-]*)?$").matches(it)) { "LUMIQ_LEARNING_URL must be an https:// URL" }
}

android {
    namespace = "app.lumiq"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.lumiq"
        minSdk = 26
        targetSdk = 36
        versionCode = ciVersionCode ?: 2
        versionName = appVersionName
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        buildConfigField("String", "LEARNING_URL", "\"$learningUrl\"")
        buildConfigField("String", "BUILT_IN_GROQ_KEY", "\"${builtInGroqKey.replace("\"", "")}\"")
        buildConfigField("String", "BUILT_IN_GEMINI_KEY", "\"${builtInGeminiKey.replace("\"", "")}\"")
    }

    // Fixed sideload key so each new APK installs over the previous one.
    // Personal sideloading only; it is not a Play Store upload key.
    signingConfigs {
        create("sideload") {
            storeFile = file("lumiq-sideload.keystore")
            storePassword = "lumiq-sideload"
            keyAlias = "lumiq"
            keyPassword = "lumiq-sideload"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sideload")
        }
        debug {
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { jvmToolchain(17) }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.07.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    // On-device subject detection for the classic live guide (bundled model, works offline).
    implementation("com.google.mlkit:object-detection:17.0.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
