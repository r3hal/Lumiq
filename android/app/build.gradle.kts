import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val builtInGeminiKey: String = run {
    val local = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { local.load(it) }
    (local.getProperty("lumiq.geminiKey") ?: System.getenv("LUMIQ_GEMINI_KEY") ?: "").trim()
}

val builtInGroqKey: String = run {
    val local = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { local.load(it) }
    (local.getProperty("lumiq.groqKey") ?: System.getenv("LUMIQ_GROQ_KEY") ?: "").trim()
}

val releaseSigning: Pair<File, String>? = run {
    val local = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { local.load(it) }
    val path = (local.getProperty("lumiq.keystore") ?: System.getenv("LUMIQ_KEYSTORE_FILE") ?: "").trim()
    val password = (local.getProperty("lumiq.keystorePassword") ?: System.getenv("LUMIQ_KEYSTORE_PASSWORD") ?: "").trim()
    if (path.isEmpty() || password.isEmpty()) null else Pair(file(path).also { require(it.isFile) { "Signing key not found: $it" } }, password)
}

val ciVersionCode: Int? = System.getenv("LUMIQ_VERSION_CODE")?.trim()?.takeIf { it.isNotEmpty() }?.let {
    it.toIntOrNull()?.takeIf { code -> code in 1..2_100_000_000 } ?: error("LUMIQ_VERSION_CODE must be a positive integer, got '$it'")
}
val VERSION_BASE = "3.2"
val appVersionName: String = "$VERSION_BASE.${ciVersionCode?.let { (it - 100).coerceAtLeast(1) } ?: 1}-android"
val updateRepo: String = (System.getenv("LUMIQ_UPDATE_REPO") ?: "r3hal/lumiq").trim().also {
    require(it.isEmpty() || Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(it)) { "LUMIQ_UPDATE_REPO must look like owner/repo" }
}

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

    signingConfigs {
        releaseSigning?.let { (keystore, password) ->
            create("lumiq") {
                storeFile = keystore
                storeType = "PKCS12"
                storePassword = password
                keyAlias = "lumiq"
                keyPassword = password
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("lumiq")
        }
        debug {
            signingConfigs.findByName("lumiq")?.let { signingConfig = it }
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

    implementation("com.google.mlkit:object-detection:17.0.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
