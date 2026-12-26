// ZLO Mobile, drawn by Blood. See README.md.
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val ws = layout.buildDirectory.dir("ws").get().asFile

// The same key as the app before, or the phone would not take this as its next version: see app/build.gradle.kts.
val keystoreProperties = Properties().apply {
    val file = file(System.getenv("ZLO_MOBILE_KEYSTORE_PROPERTIES") ?: "${System.getProperty("user.home")}/.zlo-mobile/keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

android {
    namespace = "com.zlo.mobile"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.zlo.mobile"
        minSdk = 28 // Blood's own floor
        targetSdk = 36
        versionCode = 12
        versionName = "0.10.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) create("release") {
            storeFile = file(keystoreProperties.getProperty("storeFile"))
            storePassword = keystoreProperties.getProperty("storePassword")
            keyAlias = keystoreProperties.getProperty("keyAlias")
            keyPassword = keystoreProperties.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    sourceSets["main"].apply {
        java.srcDir(ws.resolve("vendor/blood/pkg/ui/android/java"))
        jniLibs.srcDir(layout.buildDirectory.dir("jni"))
        assets.srcDir(layout.buildDirectory.dir("assets"))
    }
    // Blood opens a font where it lies in the package.
    androidResources { noCompress += "ttf" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += setOf("META-INF/**", "kotlin/**", "**/*.kotlin_builtins", "DebugProbesKt.bin", "okhttp3/internal/publicsuffix/**") }
    dependenciesInfo { includeInApk = false }
}

dependencies {
    implementation(project(":core:net"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
}
