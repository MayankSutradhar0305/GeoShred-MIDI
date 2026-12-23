import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.geoshred.midi"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.geoshred.midi"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-O3", "-ffast-math")
            }
        }
    }

    signingConfigs {
        create("release") {
            val sf = System.getenv("KEYSTORE_FILE") ?: keystoreProps.getProperty("storeFile") ?: "../keystore/geoshred-release.jks"
            val sp = System.getenv("KEYSTORE_PASSWORD") ?: keystoreProps.getProperty("storePassword")
            val ka = System.getenv("KEY_ALIAS") ?: keystoreProps.getProperty("keyAlias") ?: "geoshred"
            val kp = System.getenv("KEY_PASSWORD") ?: keystoreProps.getProperty("keyPassword") ?: sp
            val ksFile = file(sf)
            if (ksFile.exists() && sp != null && kp != null) {
                storeFile = ksFile
                storePassword = sp
                keyAlias = ka
                keyPassword = kp
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        disable += setOf("SetTextI18n", "DiscouragedApi", "ChromeOsAbiSupport", "GradleDependency")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    testImplementation("junit:junit:4.13.2")
}

gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any {
        it.project == project && (
            it.name == "assembleRelease" ||
            it.name == "bundleRelease" ||
            it.name == "installRelease" ||
            it.name.startsWith("packageRelease") ||
            it.name.startsWith("signRelease") ||
            it.name == "validateSigningRelease"
        )
    }
    if (wantsRelease) {
        val rel = android.signingConfigs.getByName("release")
        if (rel.storeFile == null || !rel.storeFile!!.exists()) {
            throw GradleException(
                "Release signing keystore not configured. Set KEYSTORE_FILE/KEYSTORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD or keystore/keystore.properties."
            )
        }
    }
}
