import java.net.URI
import java.security.MessageDigest
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room3")
}

/** Downloads pinned files; a file that is not exactly the pinned one fails the build. */
abstract class PinnedDownload : DefaultTask() {
    protected fun download(url: String, sha256: String): ByteArray {
        val bytes = URI(url).toURL().openStream().use { it.readBytes() }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "SHA-256 mismatch for $url: $actual" }
        return bytes
    }
}

/**
 * Downloads pinned pure-Python wheels, checks their SHA-256 and puts them in assets/wheels.
 * Only gallery-dl is needed: its dependencies come with the Python package.
 */
abstract class FetchWheels : PinnedDownload() {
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
            dir.resolve(url.substringAfterLast('/')).writeBytes(download(url, sha256))
        }
    }
}

/**
 * Adds QuickJS-ng: downloads the official programs, checks their SHA-256 and packs them together with the script
 * that falls back to the older QuickJS. Android only extracts and runs files named lib*.so.
 */
abstract class FetchJsEngine : PinnedDownload() {
    @get:Input
    abstract val version: Property<String>

    /** Android ABI to "file name in the release, SHA-256". */
    @get:Input
    abstract val programs: MapProperty<String, Pair<String, String>>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val script: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun fetch() {
        val release = "https://github.com/quickjs-ng/quickjs/releases/download/v${version.get()}"
        programs.get().forEach { (abi, program) ->
            val dir = outputDir.get().asFile.resolve(abi)
            dir.mkdirs()
            dir.resolve("libqjs-ng.so").writeBytes(download("$release/${program.first}", program.second))
            // The phone's shell cannot read Windows line endings.
            dir.resolve("libqjs-run.so").writeText(script.get().asFile.readText().replace("\r\n", "\n"))
        }
    }
}

/**
 * Packs the yt-dlp of the build day, once a day: YouTube stops working with older ones. It replaces the file of the
 * same name in the Python package. Without internet the last one fetched stays, with a warning if it is over a month old.
 */
abstract class FetchYtDlp : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    /** Holds the day of the last successful fetch. */
    @get:Internal
    abstract val stamp: RegularFileProperty

    init {
        outputs.upToDateWhen { stamp.get().asFile.let { it.exists() && it.readText() == "${LocalDate.now()}" } }
    }

    @TaskAction
    fun fetch() {
        val file = outputDir.get().asFile.resolve("raw/ytdlp")
        try {
            val release = "https://github.com/yt-dlp/yt-dlp/releases/latest/download"
            val sums = String(get("$release/SHA2-256SUMS")).lines()
            val bytes = get("$release/yt-dlp")
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check("$actual  yt-dlp" in sums) { "SHA-256 mismatch for yt-dlp: $actual" }
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
            stamp.get().asFile.writeText("${LocalDate.now()}")
        } catch (e: java.io.IOException) {
            logger.warn("w: yt-dlp could not be fetched ($e); the APK gets the last known one")
        }
        if (!file.exists()) return logger.warn("w: the APK gets the old yt-dlp of the Python package")
        val version = version(file)
        val days = ChronoUnit.DAYS.between(LocalDate.parse(version.take(10).replace('.', '-')), LocalDate.now())
        if (days > 30) logger.warn("w: the packaged yt-dlp $version is $days days old") else logger.lifecycle("Packaged yt-dlp: $version")
    }

    private fun get(url: String) = URI(url).toURL().openConnection().run {
        connectTimeout = 15_000
        readTimeout = 60_000
        getInputStream().use { it.readBytes() }
    }

    /** yt-dlp is a zip archive behind a "#!" line. */
    private fun version(file: File): String {
        val bytes = file.readBytes()
        val zip = ZipInputStream(bytes.inputStream(bytes.indexOf('\n'.code.toByte()) + 1, bytes.size))
        generateSequence { zip.nextEntry }.first { it.name == "yt_dlp/version.py" }
        return Regex("__version__ = '([0-9.]+)'").find(String(zip.readBytes()))!!.groupValues[1]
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

// To update: change the version and both SHA-256 values (GitHub shows them next to each release file).
val fetchJsEngine = tasks.register<FetchJsEngine>("fetchJsEngine") {
    version.set("0.18.0")
    programs.put("arm64-v8a", "qjs-linux-aarch64" to "2c005c7171424a598d31c53c8dc4a0ae2e4958eb6fbb37908c885a307c78187c")
    programs.put("x86_64", "qjs-linux-x86_64" to "85ded23b9fabe8c1644fc40a8d2bbdd71157affcbd807359c618cc717ee24d7d")
    script.set(layout.projectDirectory.file("src/main/js-engine/run.sh"))
}

val fetchYtDlp = tasks.register<FetchYtDlp>("fetchYtDlp") {
    stamp.set(layout.buildDirectory.file("yt-dlp-day.txt"))
}

// The app ships for arm64 phones only. The PC emulator cannot run its arm64 programs, so
// `-Pemulator` turns a build into an x86_64 copy for testing there.
val abi = if (providers.gradleProperty("emulator").isPresent) "x86_64" else "arm64-v8a"

// Both come from scripts/build-release.ps1. Without them a release build stays unsigned.
val keystore = providers.environmentVariable("DOCO_KEYSTORE")
val keystorePassword = providers.environmentVariable("DOCO_KEYSTORE_PASSWORD")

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
        versionName = "1.0.0"
    }
    signingConfigs {
        if (keystorePassword.isPresent) create("release") {
            storeFile = file(keystore.get())
            storePassword = keystorePassword.get()
            keyAlias = "burockdoco"
            keyPassword = keystorePassword.get()
        }
    }
    buildTypes {
        debug {
            // Can sit next to the signed app.
            applicationIdSuffix = ".debug"
            ndk { abiFilters += abi }
        }
        release {
            ndk { abiFilters += abi }
            signingConfig = signingConfigs.findByName("release")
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
            // Kept byte for byte as checked; the second one is a shell script.
            keepDebugSymbols += setOf("**/libqjs-ng.so", "**/libqjs-run.so")
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(fetchWheels, FetchWheels::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(fetchYtDlp, FetchYtDlp::outputDir)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(fetchJsEngine, FetchJsEngine::outputDir)
    }
}

// The tables of each database version, needed to write migrations later.
room3 {
    schemaDirectory("$projectDir/schemas")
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
    implementation("androidx.room3:room3-runtime:3.0.3")
    implementation("androidx.sqlite:sqlite-framework:2.7.1")
    ksp("androidx.room3:room3-compiler:3.0.3")
    // Only native files and the yt-dlp file are used, so their Android UI dependencies stay out.
    implementation("io.github.deniscerri:ytdlnis_packages.python:3.14.10-1") { isTransitive = false }
    implementation("io.github.deniscerri:ytdlnis_packages.ffmpeg:9.0.2-1") { isTransitive = false }
    testImplementation("junit:junit:4.13.2")
    // Android's own org.json is only an empty shell in unit tests.
    testImplementation("org.json:json:20261213")
}
