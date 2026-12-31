import java.security.MessageDigest

plugins {
    id("opencode.android.application")
}

// The languages the app is translated into (docs/translating.md).
val appLanguages = listOf(
    "en", "am", "ar", "az", "b+pa+Arab", "bg", "bn", "bs", "ca", "cs", "da", "de", "dv", "dz", "el",
    "es", "et", "fa", "fi", "fo", "fr", "hi", "hr", "hu", "hy", "in", "is", "it", "iw", "ja", "ka",
    "km", "ko", "lo", "lt", "lv", "mk", "mn", "ms", "my", "nb", "ne", "nl", "pl", "pt-rBR", "ro",
    "ru", "si", "sk", "sl", "sq", "sr", "sv", "tg", "th", "tk", "tr", "uk", "ur", "uz", "vi",
    "zh-rCN", "zh-rTW",
)

val desktopAssets = layout.buildDirectory.dir("generated/desktopAssets").get().asFile
val nativeDir = rootProject.layout.projectDirectory.dir(".native")
val requiredNativeFiles = listOf(
    nativeDir.file("apk/lib/arm64-v8a/libopencode_desktop.so").asFile,
    nativeDir.file("apk/assets/tools.tgz").asFile,
    nativeDir.dir("rune/crates/rune/android/src/main/java").asFile,
)
val compressDesktop = tasks.register<Exec>("compressDesktop") {
    val library = nativeDir.file("apk/lib/arm64-v8a/libopencode_desktop.so").asFile
    val output = desktopAssets
    val required = requiredNativeFiles
    inputs.file(library)
    outputs.dir(output)
    doFirst {
        val missing = required.filterNot { it.exists() }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "缺少原生构建产物: ${missing.joinToString { it.path }}。请先在根目录运行 ./build.sh（Linux）或 .\\build.cmd（Windows）。"
            )
        }
    }
    commandLine("zstd", "-19", "-f", library, "-o", output.resolve("desktop.so.zst"))
    doLast {
        val digest = MessageDigest.getInstance("SHA-256")
        library.forEachBlock { buffer, size -> digest.update(buffer, 0, size) }
        output.resolve("desktop.sha256").writeBytes(digest.digest())
    }
}

android {
    namespace = "ai.opencode.app"
    defaultConfig {
        applicationId = "io.github.xc3qaq.opencodefold"
        versionCode = providers.environmentVariable("OC_VERSION_CODE").orNull?.toIntOrNull()
            ?: providers.gradleProperty("foldcodeVersionCode").orNull?.toIntOrNull() ?: 2031
        versionName = providers.environmentVariable("OC_VERSION_NAME").orNull ?: "1.0.0-alpha"
        ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file(".android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // R8 is what makes Compose fast in release: it strips the debug-only paths, inlines
            // and devirtualises the runtime. Libraries ship their own keep rules;
            // proguard-rules.pro holds workarounds.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isProfileable = true
        }
    }
    buildFeatures {
        aidl = true
        buildConfig = true
    }
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += "**/libopencode_desktop.so"
    }
    sourceSets.getByName("test").kotlin.directories.add(rootProject.file("android/src/test/kotlin").path)
    sourceSets.getByName("main").apply {
        manifest.srcFile(rootProject.file("android/src/main/AndroidManifest.xml"))
        kotlin.directories.add(rootProject.file("android/src/main/kotlin").path)
        kotlin.directories.add(rootProject.file(".native/rune/crates/rune/android/src/main/java").path)
        aidl.directories.add(rootProject.file("android/src/main/aidl").path)
        res.directories.add(rootProject.file("android/src/main/res").path)
        assets.directories.add(rootProject.file(".native/apk/assets").path)
        assets.directories.add(desktopAssets.path)
        jniLibs.directories.add(rootProject.file(".native/apk/lib").path)
    }
    androidResources {
        noCompress += "zst"
        // Library (Material, AndroidX) translations are kept only for the app's own languages, so
        // their labels, e.g. a sheet's "Drag handle", never read in a language the app isn't in.
        localeFilters += appLanguages
        // Android's per-app language setting lists the languages that have a values-xx folder.
        generateLocaleConfig = true
    }
}

tasks.named("preBuild") { dependsOn(compressDesktop) }

dependencies {
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation("com.github.luben:zstd-jni:1.6.0-3@aar")
    implementation(project(":core"))
    implementation(project(":server"))
    implementation(project(":feature:session"))
    implementation(project(":feature:transcript"))
    implementation(project(":feature:composer"))
    implementation(project(":feature:drawer"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:voice"))
    implementation(project(":feature:media"))
    implementation(project(":feature:system"))
    implementation(project(":devtools"))
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime)
    debugImplementation(libs.compose.ui.tooling)
    // TestIsolationGuard, WireFixture and the network block (see AGENTS.md "Tests").
    testImplementation(testFixtures(project(":server")))
    // AppWideWorkTests: real window stores, whose sends need Android's main looper.
    testImplementation(libs.robolectric)
    constraints {
        implementation(libs.androidx.fragment) {
            because("Firebase Messaging's Play services pull in fragment 1.1.0, which Google Play flags as outdated")
        }
        implementation(libs.androidx.navigationevent) {
            because("1.1.x throws when a popup closes during a predictive back gesture")
        }
    }
}
