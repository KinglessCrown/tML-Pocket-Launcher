import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val arm32 = providers.gradleProperty("arm32").isPresent
val inferTester = providers.gradleProperty("inferTester").isPresent
abstract class DotnetRuntimeAssets : Exec() {
    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty
}

val isWindowsHost = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

val prepareDotnet11Runtime by tasks.registering(DotnetRuntimeAssets::class) {
    val script = rootDir.resolve("../scripts/build/prepare-dotnet11-runtime.py")
    assetsDirectory.set(layout.buildDirectory.dir("generated/dotnet11Assets/android-arm"))
    inputs.file(script)
    commandLine(if (isWindowsHost) "python" else "python3", script, assetsDirectory.get().dir("runtime-arm32").asFile, "--rid", "android-arm")
    providers.gradleProperty("arm32RuntimePackage").orNull?.let {
        inputs.file(it)
        args("--package", file(it))
    }
}

abstract class MobileControlAssets : Sync() {
    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty
}

val verifyExternalSources by tasks.registering(Exec::class) {
    workingDir(rootDir)
    if (isWindowsHost) {
        commandLine(
            "powershell",
            "-NoProfile",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            "../scripts/checks/check-native-sources.ps1"
        )
    } else {
        commandLine("python3", "../scripts/build/prepare-launcher-linux.py", "verify-sources")
    }
}

val prepareLauncherAssets by tasks.registering(Exec::class) {
    dependsOn(verifyExternalSources)
    workingDir(rootDir)
    if (isWindowsHost) {
        commandLine(
            "powershell",
            "-NoProfile",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            "../scripts/build/prepare-launcher.ps1"
        )
        if (arm32) args("-Arm32")
    } else {
        commandLine("python3", "../scripts/build/prepare-launcher-linux.py", "prepare-launcher")
        if (arm32) args("--arm32")
    }
}

val prepareMobileControlAssets by tasks.registering(MobileControlAssets::class) {
    assetsDirectory.set(layout.buildDirectory.dir("generated/mobileControlAssets"))
    from("../../managed/MobileLauncher.Gameplay/Assets/APK-SPRITES.json") {
        into("mobile-controls")
        rename { "control-sprites.json" }
    }
    from("../../managed/MobileLauncher.Gameplay/Assets/TexturePacks/AndroidMobileControls.json") {
        into("mobile-controls")
        rename { "control-textures.json" }
    }
    from("../../managed/MobileLauncher.Gameplay/Assets/inventory-materials.json") {
        into("mobile-controls")
    }
    from("../../managed/MobileLauncher.Gameplay/Assets/asset-aliases.json") {
        into("mobile-controls")
    }
    into(assetsDirectory)
}
val preparePatchCatalog by tasks.registering(MobileControlAssets::class) {
    from("../../external/tML-Pocket-Patches") {
        include("Game/manifest.json", "Mods/*/manifest.json")
        into("patches")
    }
    for (name in listOf("Calamity", "Fargo", "Wrath")) {
        from(zipTree(file("../../plugins/BossEffects/$name.tmlpatch"))) {
            into("patches/BossEffects/$name")
        }
    }
    into(assetsDirectory)
    assetsDirectory.set(layout.buildDirectory.dir("generated/patchCatalog"))
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(preparePatchCatalog) { it.assetsDirectory }
        variant.sources.assets?.addGeneratedSourceDirectory(prepareMobileControlAssets) { it.assetsDirectory }
        if (arm32) variant.sources.assets?.addGeneratedSourceDirectory(prepareDotnet11Runtime) { it.assetsDirectory }
        // The ARMv7 native build can run independently of the ARM64-only runtime assets.
        variant.outputs.filter { output -> !arm32 && output.filters.any { it.identifier == "armeabi-v7a" } }
            .forEach { it.enabled.set(false) }
    }
}

tasks.named("preBuild") {
    dependsOn(prepareLauncherAssets)
}

android {
    namespace = "app.com.tmlpocket"
    compileSdk = 37
    compileSdkMinor = 0
    ndkVersion = "30.0.14904198 rc1"

    defaultConfig {
        applicationId = "app.com.tmlpocket"
        val antutuCompat = providers.gradleProperty("antutuCompat").isPresent
        val previewBuild = !antutuCompat && providers.gradleProperty("previewBuild").map { it != "false" }.getOrElse(true)
        val localProps = Properties().apply {
            val file = rootProject.file("local.properties")
            if (file.isFile) file.inputStream().use { load(it) }
        }
        val discordSdk = file("libs/discord_partner_sdk.aar")
        val discordAppId = (
            providers.gradleProperty("discordAppId").orNull
                ?: localProps.getProperty("discord.appId")
            )?.trim()?.toLongOrNull() ?: 0L
        val discordLargeImage = (
            providers.gradleProperty("discordLargeImage").orNull
                ?: localProps.getProperty("discord.largeImage")
            )?.trim().orEmpty().ifEmpty {
                "https://raw.githubusercontent.com/FireworkSky/tML-Pocket-Launcher/main/docs/branding/tml-pocket-launcher/current/pocket-launcher-192.png"
            }
        if (antutuCompat) applicationId = "com.antutu.ABenchMark"
        else if (previewBuild) applicationId = "app.com.tmlpocket.kindness"
        else if (inferTester) applicationId = "app.com.tmlpocket.infer"
        manifestPlaceholders["launcherLabel"] = when {
            antutuCompat -> "@string/app_name_antutu"
            previewBuild -> "@string/app_name_preview"
            inferTester -> "@string/app_name_infer"
            else -> "@string/app_name"
        }
        manifestPlaceholders["launcherIcon"] = if (previewBuild) "@mipmap/ic_launcher_preview" else "@mipmap/ic_launcher_classic"
        manifestPlaceholders["launcherRoundIcon"] = if (previewBuild) "@mipmap/ic_launcher_preview_round" else "@mipmap/ic_launcher_classic_round"
        manifestPlaceholders["previewAliasEnabled"] = previewBuild.toString()
        manifestPlaceholders["classicAliasEnabled"] = (!previewBuild).toString()
        buildConfigField("boolean", "ANTUTU_COMPAT", antutuCompat.toString())
        buildConfigField("boolean", "IS_PREVIEW", previewBuild.toString())
        buildConfigField("long", "DISCORD_APP_ID", "${if (discordSdk.isFile) discordAppId else 0L}L")
        buildConfigField(
            "String",
            "DISCORD_LARGE_IMAGE",
            "\"${discordLargeImage.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        )
        minSdk = if (arm32) 25 else 28
        targetSdk = 37
        versionCode = 1040438
        versionName = "0.2.0"

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DCMAKE_C_STANDARD=11",
                    "-DCMAKE_CXX_STANDARD=20"
                )
                arguments += "-DTML_MOBILE_TERRARIA_CONVERTER=ON"
                for (dependency in listOf("MOBILE_VGMSTREAM", "MOBILE_OGG", "MOBILE_VORBIS", "MOBILE_LZ4", "SDL2_COMPAT", "ARM_ASTCENC", "THEORAFILE", "ADRENOTOOLS")) {
                    val key = "FETCHCONTENT_SOURCE_DIR_$dependency"
                    providers.gradleProperty(key).orNull?.let { arguments += "-D$key=${file(it).absolutePath}" }
                }
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../native/CMakeLists.txt")
            val sdkDirFromProps = rootDir.resolve("local.properties").takeIf { it.isFile }?.let { propsFile ->
                Properties().apply { propsFile.inputStream().use { load(it) } }.getProperty("sdk.dir")
            } ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
            val preferredCmake = listOf("3.28.3", "3.31.6", "3.22.1").firstOrNull { candidate ->
                sdkDirFromProps != null && File(sdkDirFromProps, "cmake/$candidate").isDirectory
            } ?: "3.28.3"
            version = preferredCmake
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = arm32
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(if (arm32) "armeabi-v7a" else "arm64-v8a")
            if (!arm32 && providers.gradleProperty("buildArm32Native").isPresent) include("armeabi-v7a")
            isUniversalApk = false
        }
    }

    val releaseKeyDirectory = File(System.getProperty("user.home"), ".android/tml-pocket-release")
    val releaseCredentials = releaseKeyDirectory.resolve("signing.properties")
    val localReleaseSigning = if (releaseCredentials.isFile) {
        val credentials = Properties().apply { releaseCredentials.inputStream().use { load(it) } }
        signingConfigs.create("localRelease") {
            storeFile = releaseKeyDirectory.resolve("release.p12")
            storeType = "PKCS12"
            storePassword = requireNotNull(credentials.getProperty("storePassword"))
            keyAlias = "tml-pocket"
            keyPassword = storePassword
        }
    } else null

    buildTypes {
        debug {
            if (providers.gradleProperty("firstFrameTest").isPresent) {
                applicationIdSuffix = ".firstframe"

            }
            isDebuggable = true
            isJniDebuggable = true
            isMinifyEnabled = false
        }
        release {
            signingConfig = localReleaseSigning
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
        prefab = true
    }

    androidResources {
        localeFilters += listOf("en", "zh-rCN", "zh", "ru", "es", "pt")
        noCompress += listOf("xz")
        ignoreAssetsPatterns.add("ui") // Ignore generated assets from older WebView builds.
        ignoreAssetsPatterns.add("tmodloader-default")
        if (arm32) {
            ignoreAssetsPatterns.add("runtime")
            ignoreAssetsPatterns.add("runtime-arm64-net11")
        }
    }


    if (!arm32) sourceSets["main"].assets.directories.add("src/arm64/assets")

    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf(
                "META-INF/INDEX.LIST",
                "META-INF/DEPENDENCIES",
                "META-INF/*.version",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.txt",
                "META-INF/com/android/build/gradle/**",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "org/apache/commons/codec/**",
            )
        }
    }
}

dependencies {
    if (arm32) {
        coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    }
    implementation("androidx.fragment:fragment:1.8.5")
    implementation(libs.activity.compose)
    implementation(libs.material3)
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.documentfile:documentfile:1.0.0")
    implementation(libs.zxing.core)
    implementation(libs.games.frame.pacing)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    val discordSdk = file("libs/discord_partner_sdk.aar")
    if (discordSdk.isFile) implementation(files(discordSdk))
    testImplementation("junit:junit:4.13.2")
}
