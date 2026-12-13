plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.paparazzi)
}

// App signing key. It stays out of git: the keystore is keystore/signalvision.jks (gitignored) and its password is
// SIGNING_PASSWORD, read from the environment (CI secrets) or from .env locally. SIGNING_STORE_FILE overrides the path.
val dotEnv: Map<String, String> =
    providers
        .fileContents(rootProject.layout.projectDirectory.file(".env"))
        .asText.orNull
        ?.lineSequence()
        ?.map(String::trim)
        ?.filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
        ?.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim().removeSurrounding("\"") }
        .orEmpty()

fun secret(name: String): String? = providers.environmentVariable(name).orNull?.takeIf(String::isNotBlank) ?: dotEnv[name]

val appKeystore = rootProject.layout.projectDirectory.file(secret("SIGNING_STORE_FILE") ?: "keystore/signalvision.jks")
val appKeyPassword = secret("SIGNING_PASSWORD")
val hasAppKey = appKeyPassword != null && providers.fileContents(appKeystore).asBytes.isPresent

android {
    namespace = "app.signalvision"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.signalvision"
        minSdk = 26
        targetSdk = 36
        versionCode = 23
        versionName = "0.19.0"
        // Real phones are ARM. Dropping x86/x86_64 halves the APK (MapLibre's native lib is ~13 MB per ABI).
        // Add "x86_64" here to run on an emulator.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        if (hasAppKey) {
            create("app") {
                storeFile = appKeystore.asFile
                storePassword = appKeyPassword
                keyAlias = "signalvision"
                keyPassword = appKeyPassword
            }
        }
    }

    // Without the private key, builds use Android's debug key: they work, but don't install over real builds.
    val buildKey = signingConfigs.findByName("app") ?: signingConfigs.getByName("debug")

    buildTypes {
        debug {
            signingConfig = buildKey
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = buildKey
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    jvmToolchain(21)
}

// Database schema history, kept in git so future versions can write migrations.
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)

    implementation(libs.maplibre)
    implementation(libs.okhttp)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.arcore)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
