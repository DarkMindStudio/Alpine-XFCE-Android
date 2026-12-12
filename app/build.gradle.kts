plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Production signing is supplied exclusively through environment variables
// (locally or via GitHub Actions secrets). There is intentionally NO fallback
// to the debug keystore for release builds.
fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

// Target ABI for source builds. The shipped release is arm64-v8a; contributors
// can build another ABI with -PlmAbi=armeabi-v7a (or x86_64/x86) after fetching
// matching proot/ttyd binaries and a matching RootFS catalog.
val supportedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
val lmAbi: String = (project.findProperty("lmAbi") as String?)?.takeIf { it.isNotBlank() }
    ?: "arm64-v8a"
require(lmAbi in supportedAbis) {
    "Unsupported -PlmAbi=$lmAbi. Use one of $supportedAbis."
}
// Fail early with an actionable message instead of producing an APK that
// cannot start proot for the requested ABI.
val abiJniDir = file("src/main/jniLibs/$lmAbi")
require(abiJniDir.resolve("libproot.so").isFile) {
    "No proot binaries for $lmAbi. Run: bash scripts/fetch-proot.sh " +
        when (lmAbi) {
            "arm64-v8a" -> "aarch64"
            "armeabi-v7a" -> "arm"
            "x86_64" -> "x86_64"
            else -> "i686"
        } + "  (see docs/BUILD_VARIANTS_FA.md)"
}

val releaseKeystore: String? = env("LM_RELEASE_STORE_FILE")
val hasReleaseSigning: Boolean = releaseKeystore != null

android {
    namespace = "org.nanomuse.alpine"
    compileSdk = 34

    lint {
        // targetSdk 28 is a deliberate PRoot compatibility decision.
        disable += "ExpiredTargetSdkVersion"
        abortOnError = false
    }

    defaultConfig {
        applicationId = "org.nanomuse.alpine"
        minSdk = 26

        // targetSdk 28 keeps legacy exec/storage behaviour required by PRoot.
        targetSdk = 28

        versionCode = 2
        versionName = "1.1.0"

        // Current official release is ARM64 only. Other ABIs are an
        // independent, documented effort (docs/BUILD_VARIANTS_FA.md).
        ndk {
            abiFilters += listOf(lmAbi)
        }
    }

    signingConfigs {
        create("release") {
            if (releaseKeystore != null) {
                storeFile = file(releaseKeystore)
                storePassword = env("LM_RELEASE_STORE_PASSWORD")
                keyAlias = env("LM_RELEASE_KEY_ALIAS")
                keyPassword = env("LM_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
        }
        debug {
            // Normal debug builds keep the production applicationId so upgrade
            // paths can be tested. `-PlmTestApp` adds a suffix to install next to
            // a user's real installation without touching its data.
            if (project.hasProperty("lmTestApp")) {
                applicationIdSuffix = ".debug"
                versionNameSuffix = "-debug"
            }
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
        // RootFS payloads must stay uncompressed when bundled in tests.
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("org.tukaani:xz:1.10")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
