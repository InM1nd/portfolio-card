plugins {
    id("com.android.application")
}

// CI passes the run number, so every release is strictly newer than the last (required for in-place updates).
val code = (findProperty("versionCode") as String?)?.toInt() ?: 1
val keystore: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "io.github.inm1nd.card"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.inm1nd.card"
        minSdk = 26
        targetSdk = 34
        versionCode = code
        versionName = "v$code"
        buildConfigField("String", "RELEASES_API", "\"https://api.github.com/repos/InM1nd/portfolio-card/releases/latest\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        create("release") {
            if (keystore != null) {
                storeFile = file(keystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Same key every release, or Android refuses to install the update over the old app.
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core:1.13.1")
    testImplementation("junit:junit:4.13.2")
}
