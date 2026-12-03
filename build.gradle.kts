// Stable, mutually compatible versions:
// Gradle 8.11.1 + Android Gradle Plugin 8.7.3 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28 + JDK 17 (or 21)
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
}
