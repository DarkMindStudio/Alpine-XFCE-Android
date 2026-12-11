plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.nanomuse.alpine"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.nanomuse.alpine"
        minSdk = 26
        // targetSdk 28 on purpose: Android 10+ forbids execve() of files inside the
        // app data dir for apps targeting 29+. proot needs to run its own binaries.
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // debug key so the produced APK installs without extra setup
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
        // huge rootfs tarball must stay stored, not deflated, so we can stream it
        noCompress += listOf("gz", "tar.gz")
    }

    packaging {
        // keep the proot binaries as real files on disk (extracted from the APK)
        jniLibs {
            useLegacyPackaging = true
            // proot binaries are prebuilt Termux ELFs; don't let AGP strip them
            keepDebugSymbols += listOf("**/libproot.so", "**/libproot-loader.so")
        }
    }

    // fail the build early when the CI scripts did not fetch the payload
    applicationVariants.all {
        // no-op hook; payload check happens in scripts/fetch-rootfs.sh
    }
}

dependencies {
    // intentionally dependency-free: the whole UI is platform WebView + Service
}