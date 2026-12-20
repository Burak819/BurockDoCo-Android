import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * Downloads pinned pure-Python wheels, checks their SHA-256 and puts them in assets/wheels.
 * Only gallery-dl is needed: its dependencies come with the Python package.
 */
abstract class FetchWheels : DefaultTask() {
    @get:Input
    abstract val wheels: MapProperty<String, String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun fetch() {
        val dir = outputDir.get().asFile.resolve("wheels")
        dir.deleteRecursively()
        dir.mkdirs()
        wheels.get().forEach { (url, sha256) ->
            val bytes = URI(url).toURL().openStream().use { it.readBytes() }
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            check(actual == sha256) { "SHA-256 mismatch for $url" }
            dir.resolve(url.substringAfterLast('/')).writeBytes(bytes)
        }
    }
}

val pypi = "https://files.pythonhosted.org/packages"
val fetchWheels = tasks.register<FetchWheels>("fetchWheels") {
    wheels.set(
        mapOf(
            "$pypi/9a/17/a923cb2070245a450d306b17918d5e6ba8d152c3edb7a2855d34cae9e5d3/gallery_dl-1.32.22-py3-none-any.whl" to
                "f174599733cb80aa579efc14304850de9b1704f217b220b52bbd34f9d5187655",
        ),
    )
}

// The app ships for arm64 phones only. The PC emulator cannot run its arm64 programs, so
// `-Pemulator` turns the debug build into an x86_64 copy for testing there.
val debugAbi = if (providers.gradleProperty("emulator").isPresent) "x86_64" else "arm64-v8a"

android {
    namespace = "com.burock.doco"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.burock.doco"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        debug {
            // Can sit next to the signed app later.
            applicationIdSuffix = ".debug"
            ndk { abiFilters += debugAbi }
        }
        release {
            // Unsigned until the real signing key exists.
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        compose = true
    }
    androidResources {
        // Lists Turkish and English on Android's own "app language" page.
        generateLocaleConfig = true
        localeFilters += listOf("en", "tr")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs {
            // Python, ffmpeg and QuickJS are run as programs, so they must be real files on disk.
            useLegacyPackaging = true
            // These are zip archives named .so, not libraries.
            keepDebugSymbols += "**/*.zip.so"
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(fetchWheels, FetchWheels::outputDir)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.window:window-core:1.5.1")
    // Only native files and the yt-dlp file are used, so their Android UI dependencies stay out.
    implementation("io.github.deniscerri:ytdlnis_packages.python:3.14.10-1") { isTransitive = false }
    implementation("io.github.deniscerri:ytdlnis_packages.ffmpeg:9.0.2-1") { isTransitive = false }
    testImplementation("junit:junit:4.13.2")
}
