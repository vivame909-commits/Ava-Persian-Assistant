// بستهٔ «داده‌های آوا»: فقط مدل صدا و مدل تشخیص گفتار؛ هیچ کدی ندارد و یک بار نصب می‌شود
plugins {
    id("com.android.application")
}

android {
    namespace = "ir.ava.data"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.ava.data"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1"
    }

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
}
