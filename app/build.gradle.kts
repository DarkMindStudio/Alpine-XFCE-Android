
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.nanomuse.alpine"
    compileSdk = 34

    // Disable only the expired target SDK lint check.
    lint {
        disable += "ExpiredTargetSdkVersion"
    }

    defaultConfig {
        applicationId = "org.nanomuse.alpine"
        minSdk = 26

        // Keep targetSdk 28 for the Proot execution compatibility requirement.
        targetSdk = 28

        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    androidResources {
        // Keep the large RootFS archive uncompressed.
        noCompress += listOf("gz", "tar.gz")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += listOf(
                "**/libproot.so",
                "**/libproot-loader.so"
            )
        }
    }

    applicationVariants.all {
        // Payload validation happens in fetch-rootfs.sh.
    }
}

dependencies {
    // Intentionally dependency-free.
}
