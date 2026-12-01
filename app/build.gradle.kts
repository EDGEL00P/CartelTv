plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
    id("carteltv.source-rules")
}

import java.security.MessageDigest

// The decoder AARs are built outside Maven; fail the build if they drift from the recorded hashes.
abstract class VerifyLocalLibsTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libsDirectory: DirectoryProperty

    @TaskAction
    fun verify() {
        val dir = libsDirectory.get().asFile
        val recorded = dir.resolve("checksums.sha256").readLines().filter { it.isNotBlank() }.associate {
            val (hash, name) = it.split(Regex("\\s+"), limit = 2)
            name to hash
        }
        val mismatches = recorded.mapNotNull { (name, expected) ->
            val file = dir.resolve(name)
            val actual = if (file.exists()) {
                MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            } else "missing"
            if (actual != expected) "$name: expected $expected, found $actual" else null
        }
        check(mismatches.isEmpty()) {
            "Local libs differ from app/libs/checksums.sha256 (update it when rebuilding the AARs):\n" + mismatches.joinToString("\n")
        }
    }
}

val verifyLocalLibs = tasks.register<VerifyLocalLibsTask>("verifyLocalLibs") {
    libsDirectory.set(layout.projectDirectory.dir("libs"))
}
val verifyLocalDovi = tasks.register<VerifyLocalLibsTask>("verifyLocalDovi") {
    libsDirectory.set(rootProject.layout.projectDirectory.dir("third_party/libdovi"))
}
tasks.named("preBuild") { dependsOn(verifyLocalLibs, verifyLocalDovi) }

// The mapping task parses every class with a bundled ASM that rejects Java 25 bytecode (class file major 69)
// from a dependency. It only adds Compose group-key names to the R8 mapping for stack-trace deobfuscation.
composeCompiler {
    includeComposeMappingFile = false
}

// Local speed-up: -Pcarteltv.abi=arm64-v8a builds one ABI, only when every requested task is a debug one.
val allAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
val debugOnly = gradle.startParameter.taskNames.let { args ->
    // Options are not task names.
    val tasks = args.filter { !it.startsWith("-") }
    tasks.isNotEmpty() && tasks.all { it.contains("Debug") || it.endsWith("installGranted") }
}
val buildAbis = providers.gradleProperty("carteltv.abi").orNull?.takeIf { debugOnly }?.let { listOf(it) } ?: allAbis

// One source for the manifest version and for the per-ABI versionCode offsets stamped below.
val appVersionName = "0.8.2-blend" // x-release-please-version
// Derived so release-please's versionName bump also raises versionCode; the updater only offers higher codes.
val appVersionCode = appVersionName.substringBefore('-').split('.').map { it.toInt() }
    .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

android {
    namespace = "com.carteltv.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = libs.versions.ndk.get()
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "com.carteltv.tv"
        minSdk = 30
        targetSdk = 36
        versionName = appVersionName
        versionCode = appVersionCode
        // Universal coverage: arm64 (Shield/modern boxes), armeabi-v7a (Fire TV sticks and
        // 32-bit generic boxes), x86/x86_64 (emulators and x86 TVs). The decoder AARs already
        // ship all four ABIs; splits below emit per-arch APKs plus one universal APK.
        ndk { abiFilters += buildAbis }
        externalNativeBuild {
            cmake {
                arguments += "-DDOVI_ENABLE_LIBDOVI=ON"
            }
        }
    }

    // Per-ABI APKs plus a universal APK that installs on any TV, stick or box.
    // The universal APK keeps the plain versionCode; per-ABI APKs get bumped codes so
    // an ABI-matched install always wins where more than one APK is offered.
    splits {
        abi {
            isEnable = true
            reset()
            include(*buildAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    // Native tier: dovi_bridge (DV P7→P8.1 RPU rewrite, links third_party/libdovi).
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

    // The logo pack is read in place through openFd, which needs it stored uncompressed.
    androidResources {
        noCompress += "pack"
    }

    val releaseKeystore = System.getenv("ANDROID_KEYSTORE_FILE")
    if (releaseKeystore != null) {
        signingConfigs.create("release") {
            storeFile = file(releaseKeystore)
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            externalNativeBuild { cmake { arguments += "-DDOVI_REQUIRE_ARM64_LIBDOVI=ON" } }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        jvmToolchain(21)
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }
    buildFeatures { compose = true; buildConfig = true }

    // No app credentials are injected into BuildConfig. Secrets stay out of the APK;
    // optional OAuth/Trakt/Simkl app IDs are entered at runtime in app-private storage.
}

androidComponents {
    onVariants { variant ->
        // Stamp every artifact with the brand and ABI: CartelTV-debug.apk,
        // CartelTV-release-universal.apk, CartelTV-release-armeabi-v7a.apk, ...
        variant.outputs.forEach { output ->
            val abi = output.filters.firstOrNull()?.identifier
            // A per-ABI APK has to outrank the universal one of the same release: with equal codes an
            // installer offering both cannot prefer the ABI-matched build, and a cross-install is refused.
            if (abi != null) output.versionCode.set(appVersionCode + 1 + allAbis.indexOf(abi))
            output.outputFileName.set(
                if (abi != null) "CartelTV-${variant.name}-$abi.apk"
                else "CartelTV-${variant.name}.apk"
            )
        }
    }
}

tasks.register<Exec>("installGranted") {
    group = "install"
    description = "Builds the debug APK, installs it and grants every permission (see scripts/install-granted.ps1)."
    dependsOn("assembleDebug")
    workingDir = rootProject.projectDir
    commandLine("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "scripts/install-granted.ps1")
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(platform(libs.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.bundles.coil)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.datastore.preferences)
    "baselineProfile"(project(":baselineprofile"))

    // Playback engine: stock Media3 (Apache-2.0) plus CartelTV's own renderers and extractors.
    // The FFmpeg audio and dav1d AV1 decoder modules are local AARs built from Media3 sources.
    // Includes media3-session: publishes the player as a system session (launcher card, remotes, assistants).
    implementation(libs.bundles.media3)
    compileOnly(libs.checker.qual)

    implementation(files(
        "libs/lib-decoder-av1-release.aar",
        "libs/lib-decoder-ffmpeg-release.aar",
    ))

    // 3D storm view (Filament). Pinned; SceneView 4.72 needs AGP 9.4+, JVM target 21, compileSdk 37.
    implementation(libs.sceneview)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    // SMB recording targets (com.hierynomus classes). Pinned; sole new dependency of the pass.
    implementation(libs.smbj)
    // ADB protocol client for the Cleaner's loopback shell (force-stop, cache trim, file delete). Pinned.
    implementation(libs.dadb)

    debugImplementation(libs.compose.ui.tooling)
}
