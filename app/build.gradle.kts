import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Downloads pinned pure-Python wheels, checks their SHA-256 and puts them in assets/wheels. */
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
            "$pypi/a0/f4/c67b0b3f1b9245e8d266f0f112c500d50e5b4e83cb6f3b71b6528104182a/requests-2.34.2-py3-none-any.whl" to
                "2a0d60c172f83ac6ab31e4554906c0f3b3588d37b5cb939b1c061f4907e278e0",
            "$pypi/2a/6c/4df62db7d535c9b55abf7dfc92f86f15234eb82f7f45ce9ffc2be9f70743/urllib3-2.8.1-py3-none-any.whl" to
                "12e17a1ecf5a4b92c85b50e43c624b039033bf0ffadb98f77cd8e53fa57b0435",
            "$pypi/6d/39/5eec3296860b94ac20bb8ed807725b88f6adfab3f343df592afd975f5f86/certifi-2026.11.20-py3-none-any.whl" to
                "7422df25243767b9877031a2248cb14d09ddac9beee846f4cef3d5c9191d488f",
            "$pypi/30/a7/caf58945e4b58d65a2e1600a58874c054186ed409c4ea39de423a0862dcb/idna-3.22-py3-none-any.whl" to
                "31a31af1332d71003834bba75d6ace36b5c68932a27e803d745d3fb0e78988e4",
            "$pypi/d2/0d/07ab8eb9b7015274353eac2add4067bde1ab1b51912bbae505392905eedd/charset_normalizer-3.5.3-py3-none-any.whl" to
                "96e268b0cbda016ac519513294fcd17032264085b600abaac58b93049477e132",
        ),
    )
}

// The app ships for arm64 phones only. The PC emulator cannot run its arm64 programs, so
// `-Pemulator` builds a local-only x86_64 copy for testing there.
val abi = if (providers.gradleProperty("emulator").isPresent) "x86_64" else "arm64-v8a"

android {
    namespace = "com.burock.doco"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        // The real app will be com.burock.doco; this trial must be able to sit next to it.
        applicationId = "com.burock.doco.deneme"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1-deneme"
        ndk { abiFilters += abi }
    }
    buildTypes {
        release {
            // Unsigned; only built to see how small the real app can get.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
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
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    testImplementation("junit:junit:4.13.2")
}
