// هر صدا یک بستهٔ نصبی جدا و بدون کد است
plugins {
    id("com.android.application")
}

android {
    namespace = "ir.ava.voice"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.ava.voice"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1"
    }

    flavorDimensions += "voice"
    productFlavors {
        mapOf("haaniye" to "صدای هانیه", "amir" to "صدای امیر", "reza" to "صدای رضا", "ganji" to "صدای گنجی", "gyro" to "صدای گایرو")
            .forEach { (id, title) ->
                create(id) {
                    dimension = "voice"
                    applicationIdSuffix = ".$id"
                    manifestPlaceholders["title"] = title
                }
            }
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
