plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.eskimo.auto"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.eskimo.auto"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "1.0.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // FIX for "App not installed": pin the debug signing key.
    // The GitHub runner creates a fresh Android debug key on every run,
    // so every rebuild has a DIFFERENT signature and Android refuses to
    // install it over the previous build of the same package. A committed
    // debug.keystore (app/debug.keystore, standard debug credentials
    // below, SHA-256 2E:EC:35:9D:05:5F:F2:9F:D1:7F:D4:37:04:9B:25:67:
    // 4F:02:0A:5F:79:57:0E:2C:ED:57:57:3C:14:B5:72:DA) makes every cloud
    // build sign with the SAME key, so updates install over it.
    // This is a debug key only - never use it for a Play Store release.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    buildFeatures {
        compose = true
    }
    // Classic Compose setup for Kotlin 1.9.24 (pairs with compiler 1.5.14).
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.5")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // TempMail.lol API client (plain HTTP, no SDK needed).
    // Gson for JSON: org.json is stubbed out in local JVM unit tests,
    // Gson parses the same way on Android and on the JVM.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Unit tests (TempMail client + code extractor). Run in CI with
    // ./gradlew testDebugUnitTest. No real API key is used in tests —
    // MockWebServer stands in for api.tempmail.lol.
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
