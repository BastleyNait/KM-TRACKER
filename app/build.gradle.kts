plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "pe.hunterkm"
    compileSdk = 35

    defaultConfig {
        applicationId = "pe.hunterkm"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    // Firma: si existen las variables HUNTER_KEYSTORE (ruta), HUNTER_KEYSTORE_PASSWORD y HUNTER_KEY_ALIAS
    // se usa esa clave (así las actualizaciones se instalan encima). Si no, la clave de debug.
    val ksPath = System.getenv("HUNTER_KEYSTORE")
    signingConfigs {
        if (ksPath != null && file(ksPath).exists()) {
            create("own") {
                storeFile = file(ksPath)
                storePassword = System.getenv("HUNTER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("HUNTER_KEY_ALIAS") ?: "hunter"
                keyPassword = System.getenv("HUNTER_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDirs("src/main/kotlin")
}

dependencies {
    implementation(project(":core"))
}
