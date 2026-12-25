import java.util.Properties

// Release signing: ~/.zlo-mobile/keystore.properties (storeFile, storePassword,
// keyAlias, keyPassword), or the path in ZLO_MOBILE_KEYSTORE_PROPERTIES.
// Without it the release build is left unsigned.
val keystoreProperties = Properties().apply {
    val file = file(
        System.getenv("ZLO_MOBILE_KEYSTORE_PROPERTIES")
            ?: "${System.getProperty("user.home")}/.zlo-mobile/keystore.properties",
    )
    if (file.isFile) file.inputStream().use { load(it) }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.zlo.mobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zlo.mobile"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.9.0"
    }

    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            // R8 makes Compose several times faster than an unshrunk build
            // (inlined lambdas, removed debug paths, AOT-friendly dex).
            // `-Pprofile` builds what scripts/profile.sh records from: the same code under its own names.
            val recording = providers.gradleProperty("profile").isPresent
            isMinifyEnabled = !recording
            isShrinkResources = !recording
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures { compose = true }

    // The app speaks English; a library's hundred translations of "Close" don't ship with it.
    androidResources { localeFilters += "en" }

    packaging {
        // Phones are ARM. The one native library is Compose's, for paths before Android 14.
        if (!providers.gradleProperty("x86").isPresent) jniLibs.excludes += setOf("lib/x86/**", "lib/x86_64/**")
        resources.excludes += setOf(
            "META-INF/**", "kotlin/**", "**/*.kotlin_builtins", "DebugProbesKt.bin", "kotlin-tooling-metadata.json",
            // OkHttp's list of public domains is for cookies, and there are none.
            "okhttp3/internal/publicsuffix/**",
        )
    }
    dependenciesInfo { includeInApk = false }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(project(":core:net"))
    implementation(project(":feature:connect"))
    implementation(project(":feature:inbox"))
    implementation(project(":feature:thread"))
    implementation(project(":feature:inspector"))
    implementation(project(":feature:notify"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    // Installs the baseline profiles Compose and the other AndroidX libraries ship,
    // so first launch and first scroll run precompiled code instead of the interpreter.
    implementation(libs.androidx.profileinstaller)

    testImplementation(libs.junit)
}

// Opt in only for design renders. Ordinary unit tests need neither resources nor Robolectric.
if (providers.gradleProperty("screens").isPresent) {
    android.sourceSets["testDebug"].java.srcDir("src/screens/kotlin")
    android.testOptions.unitTests.isIncludeAndroidResources = true
    dependencies {
        testImplementation("org.robolectric:robolectric:4.15.1")
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
    tasks.withType<Test>().configureEach {
        systemProperty("screens.dir", rootProject.layout.buildDirectory.dir("screens").get().asFile)
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        // Each fork unpacks Android's native libraries: here, not in a /tmp that may be small or full.
        val scratch = layout.buildDirectory.dir("tmp/scenes").get().asFile
        doFirst { scratch.mkdirs() }
        systemProperty("java.io.tmpdir", scratch.path)
        maxHeapSize = "2g"
        maxParallelForks = 3 // one per scene class
        outputs.upToDateWhen { false }
    }
}
