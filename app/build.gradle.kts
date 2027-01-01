import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

/**
 * Release signing, from (in order) the KIBORDE_KEYSTORE_* environment variables (CI) or the
 * properties file named by KIBORDE_SIGNING_PROPERTIES / `kiborde.signing.properties` in
 * local.properties (local builds). The keystore itself never lives in the repository.
 */
val releaseSigning: Map<String, String>? = run {
    System.getenv("KIBORDE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { file ->
        return@run mapOf(
            "storeFile" to file,
            "storePassword" to System.getenv("KIBORDE_KEYSTORE_PASSWORD").orEmpty(),
            "keyAlias" to System.getenv("KIBORDE_KEY_ALIAS").orEmpty(),
            "keyPassword" to System.getenv("KIBORDE_KEY_PASSWORD").orEmpty(),
        )
    }
    val local = Properties().apply {
        rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    val path = System.getenv("KIBORDE_SIGNING_PROPERTIES") ?: local.getProperty("kiborde.signing.properties")
    path?.let(::file)?.takeIf { it.exists() }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }.let { p ->
            p.stringPropertyNames().associateWith { p.getProperty(it) }
        }
    }
}

android {
    namespace = "dev.kiborde"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.kiborde.keyboard"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "0.6.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = file(releaseSigning.getValue("storeFile"))
                storePassword = releaseSigning.getValue("storePassword")
                keyAlias = releaseSigning.getValue("keyAlias")
                keyPassword = releaseSigning.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The stable release key keeps updates installable over each other. Without it (a
            // contributor's machine) fall back to the debug key; the release workflow refuses that.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // One APK per architecture plus a universal one. The only native code is a tiny AndroidX
    // library (~10 KB per ABI), so they differ little in size; all share the same versionCode.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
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

    androidResources {
        // Dictionaries and the emoji font are memory-mapped / streamed: keep them uncompressed.
        noCompress += listOf("kdict", "knlm", "ttf")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":engine"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.customview) // The keys, for screen readers.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.savedstate.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.emoji2.bundled) // Emoji that the fonts of older phones lack.

    testImplementation(libs.junit)
    // Android's org.json is a stub on the JVM: use the real implementation in unit tests.
    testImplementation(libs.json)
}
