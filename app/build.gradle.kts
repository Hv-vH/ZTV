import java.util.Properties

plugins {
    id("com.android.application")
}

val releaseKeyFile = rootProject.file("keystore.properties")
val releaseKey = Properties().apply {
    if (releaseKeyFile.isFile) {
        releaseKeyFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.example.cztvtv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.cztvtv"
        minSdk = 23
        targetSdk = 36
        versionCode = 11
        versionName = "1.1.0-alpha.1"
        testInstrumentationRunner = "com.example.cztvtv.MotionChecks"
    }

    signingConfigs {
        if (releaseKeyFile.isFile) {
            create("localRelease") {
                storeFile = rootProject.file(releaseKey.getProperty("storeFile"))
                storePassword = releaseKey.getProperty("storePassword")
                keyAlias = releaseKey.getProperty("keyAlias")
                keyPassword = releaseKey.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            signingConfig = signingConfigs.findByName("localRelease")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        noCompress += "ttf"
    }
}

dependencies {
    implementation(project(":core"))
    // 1.16+ requires Android 7. Keep Android 6 TVs supported.
    //noinspection GradleDependency
    implementation("androidx.webkit:webkit:1.15.0")
}
