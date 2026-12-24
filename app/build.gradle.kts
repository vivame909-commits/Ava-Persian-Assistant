plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ir.ava"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.ava"
        minSdk = 26
        targetSdk = 34
        // هر ساخت شمارهٔ بالاتری دارد تا روی نسخهٔ قبلی نصب شود
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.2"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // امضای ثابت: کلید از بخش Secrets گیت‌هاب می‌آید و در کد نیست
    signingConfigs {
        create("ava") {
            storeFile = file(System.getenv("KEYSTORE_FILE") ?: "missing.jks")
            storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = "ava"
            keyPassword = System.getenv("SIGNING_PASSWORD")
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("ava") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging { jniLibs { pickFirsts += "**/libc++_shared.so" } }
}

dependencies {
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("com.alphacephei:vosk-android:0.3.47")
}
