// Top-level build file. Version pinning kept deliberately conservative:
// AGP 8.5.2 + Kotlin 1.9.24 build cleanly on GitHub's ubuntu-latest runner (JDK 17).
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}
