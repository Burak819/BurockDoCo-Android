buildscript {
    dependencies {
        // AGP has Kotlin built in; this picks a newer compiler than the one it ships with.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    // Writes the code behind Room's annotations.
    id("com.google.devtools.ksp") version "2.3.16" apply false
    id("androidx.room3") version "3.0.3" apply false
}
