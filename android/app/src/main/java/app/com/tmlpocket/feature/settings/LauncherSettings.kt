package app.com.tmlpocket.feature.settings

import android.content.Context
import android.content.res.Configuration
import app.com.tmlpocket.core.config.DotnetRuntime
import app.com.tmlpocket.core.config.PerfCustomConfig
import app.com.tmlpocket.feature.installation.platform.GameInstances
import app.com.tmlpocket.feature.installation.platform.GameStorage
import app.com.tmlpocket.feature.mods.ModRepository.Companion.strings
import app.com.tmlpocket.feature.patches.PatchRepository
import app.com.tmlpocket.feature.renderers.ImportedVulkanDrivers
import app.com.tmlpocket.feature.renderers.RendererSelection
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal fun resolveLauncherThemeStyle(style: String?): String = when (style) {
    "default", "tml", "liquid" -> style
    else -> "tml"
}

internal val JSONObject.launcherThemeStyle: String
    get() = resolveLauncherThemeStyle(optString("themeStyle"))

internal fun resolveLauncherThemeMode(mode: String?): String = when (mode) {
    "light", "system" -> mode
    else -> "dark" // Includes the legacy "tml" dark mode.
}

internal val JSONObject.launcherThemeMode: String
    get() = resolveLauncherThemeMode(optString("theme"))

internal val JSONObject.hideSystemMousePointer: Boolean
    get() = optBoolean("hideSystemMousePointer", true)

private val launcherLanguages = setOf("system", "zh-CN", "en", "ru", "es", "pt")

internal val JSONObject.launcherLanguage: String
    get() = optString("language").takeIf { it in launcherLanguages } ?: "system"

internal fun JSONObject.resolvedLanguage(systemLanguage: String): String {
    val selected = launcherLanguage
    val tag = if (selected == "system") systemLanguage else selected
    return when (val language = tag.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)) {
        "zh", "ru", "es", "pt" -> language
        else -> "en"
    }
}

class LauncherSettings(private val context: Context) {
    private val storage = context.getSharedPreferences("launcher-settings", Context.MODE_PRIVATE)

    fun hasAcceptedNotice(): Boolean = storage.getBoolean("first-launch-notice-accepted", false)

    fun acceptNotice(): Boolean =
        hasAcceptedNotice() || storage.edit().putBoolean("first-launch-notice-accepted", true).commit()

    fun takeInitialFileAccessPrompt(): Boolean {
        val key = "initial-file-access-prompt-handled"
        if (storage.getBoolean(key, false)) return false
        return storage.edit().putBoolean(key, true).commit()
    }

    fun read(): JSONObject =
        runCatching { JSONObject(storage.getString("preferences", "{}") ?: "{}") }
            .getOrDefault(JSONObject())
            .also { result ->
                result.put("language", result.launcherLanguage)
                result.put("themeStyle", result.launcherThemeStyle)
                result.put("theme", result.launcherThemeMode)
                if (!result.has("liquidVariant") || result.optString("liquidVariant").isBlank()) {
                    result.put("liquidVariant", "clear")
                }
                result.put("liquidLensing", true)
                result.put("liquidTint", "")
                if (!result.has("modLoadFastPath")) {
                    result.put("modLoadFastPath", true)
                }
                if (!result.has("fastModLoad")) {
                    result.put("fastModLoad", false)
                }
                result.remove("threadStackMiB")
                result.remove("renderScale")
                result.remove("decoupledWorldScale")
                result.remove("dynamicResolutionScale")
                result.remove("controlTextureSource")
                val preferences = runCatching { GameStorage(context).instances().preferences(withControlTextureSource = true) }.getOrNull()
                if (preferences != null) {
                    for (key in INSTANCE_FIELDS) if (preferences.has(key)) result.put(key, preferences.get(key))
                }
                // Clear legacy mirrored fastModLoad (skip-eager-JIT); no UI toggle exists for it.
                result.put("fastModLoad", false)
                val savedSize = runCatching {
                    readGameResolution(GameInstances.renderResolutionFile(GameStorage(context).instances().userData()))
                }.getOrNull()
                if (savedSize != null) {
                    val fixed = savedSize == (2400 to 1080)
                    result.put("fixed1080p", fixed)
                    result.put("customResolutionEnabled", !fixed)
                    result.put("customResolutionWidth", savedSize.first)
                    result.put("customResolutionHeight", savedSize.second)
                } else if (RESOLUTION_FIELDS.none(result::has)) {
                    result.put("customResolutionEnabled", true)
                    result.put("customResolutionWidth", DEFAULT_CUSTOM_RESOLUTION_WIDTH)
                    result.put("customResolutionHeight", DEFAULT_CUSTOM_RESOLUTION_HEIGHT)
                }
                if (!result.has("glesDiscardTargets")) {
                    result.put("glesDiscardTargets", true)
                }
                val savedCap = result.opt("gameFrameRateCap")
                if (savedCap !is Number || !isValidFrameRateCap(savedCap.toInt())) {
                    result.put("gameFrameRateCap", PatchRepository(context).legacyFrameRateCap())
                }
                result.put("fna3dSdl", "sdl3")
                if (result.optString("audioDriver") !in AUDIO_DRIVERS) {
                    result.put("audioDriver", "auto")
                }
                result.put("dotnetRuntime", DotnetRuntime.select(result.optString("dotnetRuntime")).major)
                if (DotnetRuntime.supported.none { it.major == result.optString("componentRuntime") }) {
                    result.put("componentRuntime", DotnetRuntime.FOLLOW_GAME)
                }
                if (!result.has("performanceProfile")) {
                    result.put("performanceProfile", legacyPerformanceProfile(result))
                }
                if (!result.has("managedMemoryMode")) {
                    result.put("managedMemoryMode", legacyManagedMemoryMode(result))
                }
            }

    fun localizedContext(preferences: JSONObject = read()): Context {
        val tag = preferences.resolvedLanguage(context.resources.configuration.locales[0].toLanguageTag())
        val language = when (tag) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "ru", "es", "pt" -> Locale.forLanguageTag(tag)
            else -> Locale.ENGLISH
        }
        val configuration = Configuration(context.resources.configuration).apply { setLocale(language) }
        return context.createConfigurationContext(configuration)
    }

    @Synchronized
    fun save(patch: JSONObject): JSONObject {
        val result = read()
        for (key in patch.keys()) {
            val value = patch.get(key)
            when (key) {
                "controlTextureSource" -> require(value in GameInstances.CONTROL_TEXTURE_SOURCES)
                "dotnetRuntime" -> require(DotnetRuntime.supported.any { it.major == value })
                "componentRuntime" -> require(value == DotnetRuntime.FOLLOW_GAME || DotnetRuntime.supported.any { it.major == value })
                "cpuScheduling" -> require(value in listOf("system", "performance"))
                "gameCores" -> require(value is String && (value in listOf("profile", "system") ||
                    (value.length <= 512 && value.split(',').all { it.toIntOrNull() in 0..1023 })))
                "steadyCores", "gpuHighClock", "turnipSysmem" -> require(value is Boolean)
                "performanceProfile" -> require(value in PERFORMANCE_PROFILES)
                PerfCustomConfig.KEY_CPU,
                PerfCustomConfig.KEY_ADPF,
                PerfCustomConfig.KEY_THERMAL,
                PerfCustomConfig.KEY_GC -> require(PerfCustomConfig.isValidPref(key, value))
                "gameFrameRateCap" -> require(value is Number && isValidFrameRateCap(value.toInt()))
                "language" -> require(value in launcherLanguages)
                "theme" -> require(value in listOf("dark", "light", "system", "tml"))
                "themeStyle" -> require(value in listOf("default", "tml", "liquid"))
                "liquidVariant" -> require(value in listOf("regular", "clear"))
                "liquidLensing" -> require(value is Boolean)
                "liquidTint" -> require(value is String && (value.isEmpty() || Regex("^#[0-9a-fA-F]{6}$").matches(value)))
                "glassFlowSpeed" -> require(value is Int && value in 0..200)
                "glassFlowFade" -> require(value is Int && value in 0..100)
                "glassFlowColor0", "glassFlowColor1", "glassFlowColor2", "glassFlowColor3" ->
                    require(value is String && (value.isEmpty() || value.matches(Regex("^#[a-fA-F0-9]{6}$"))))
                "liquidBlur" -> require(value is Int && value in 0..32)
                "liquidHighlight", "liquidTransparency", "liquidRefraction", "liquidDispersion" -> require(value is Int && value in 0..100)
                "orientation" -> require(value in listOf("landscape", "portrait"))
                "launcherFont" -> require(value in listOf("system", "sans", "serif", "mono", "cursive", "custom"))
                "loadingBarColor", "loadingBarColorEnd" -> require(value is String && (value.isEmpty() || Regex("^#[0-9a-fA-F]{6}$").matches(value)))
                "loadingOrbitStyle" -> require(value in listOf("classic", "ophanim2", "ophanim3", "off"))
                "loadingOrbitSpeed" -> require(value in listOf("slow", "normal", "fast"))
                "worldUpscaleFilter" -> require(value in listOf("smooth", "crisp", "cas"))
                "loadingOrbitIcons" -> require(value is Number && value.toInt() in 4..12)
                "loadingOrbitScale" -> require(value is Number && value.toInt() in 75..135)
                "loadingArtworkScale" -> require(value is Number && value.toInt() in 50..160)
                "loadingMusicVolume" -> require(value is Number && value.toInt() in 0..100)
                "loadingAnimationEnabled",
                "loadingRingGlow",
                "loadingShowStages",
                "loadingShowTimer",
                "loadingMuteGameMusic",
                "loadingBackgroundVideoAudio",
                "wallpaperVideoAudio",
                "motion",
                "launcherIntro",
                "glassEffects",
                "touchEnabled",
                "hideSystemMousePointer",
                "wifiOnly",
                "highRefreshRate",
                "vulkanDiagnostics",
                "glesDiscardTargets",
                "textureMemorySaving",
                "textureOriginalsOnDisk",
                "shaderLowPrecision",
                "fixed1080p",
                "customResolutionEnabled",
                "keepAspectRatio",
                "decoupledWorldScale",
                "dynamicResolutionScale",
                "adpfEnabled",
                "swappyEnabled",
                "fastModLoad",
                "backgroundModLoading",
                "modLoadFastPath",
                "discordPresence",
                "autoBackup" -> require(value is Boolean)
                "glass" -> require(value is Number && value.toInt() in 25..50)
                "touchOpacity" -> require(value is Number && value.toInt() in 20..100)
                "fna3dSdl" -> require(value == "sdl3" || value == "sdl2")
                "audioDriver" -> require(value in AUDIO_DRIVERS)
                "vulkanDriver" -> require(value == "system" || value == "turnip" || (value is String && ImportedVulkanDrivers(context).find(value) != null)) { "The selected driver is not installed" }
                "rendererPlugin" -> require(value is String && RendererSelection.isValidIdentity(value))
                "renderResolutionPercent" -> require(value is Number && value.toInt() in MIN_RENDER_RESOLUTION_PERCENT..MAX_RENDER_RESOLUTION_PERCENT)
                "uiResolutionPercent" -> require(value is Number && value.toInt() in MIN_UI_RESOLUTION_PERCENT..MAX_UI_RESOLUTION_PERCENT)
                "customResolutionWidth" -> require(value is Number && value.toInt() in MIN_CUSTOM_RESOLUTION_WIDTH..MAX_CUSTOM_RESOLUTION_WIDTH)
                "customResolutionHeight" -> require(value is Number && value.toInt() in MIN_CUSTOM_RESOLUTION_HEIGHT..MAX_CUSTOM_RESOLUTION_HEIGHT)
                "managedMemoryMode" -> require(value in listOf("default", "balanced", "aggressive"))
                "managedHeapLimitMiB" -> require(
                    value is Number && (value.toInt() == 0 || value.toInt() in MIN_MANAGED_HEAP_LIMIT_MIB..MAX_MANAGED_HEAP_LIMIT_MIB),
                )
                "background" -> require(value in listOf("none", "diy", "custom", "video"))
                "launcherIcon" -> require(value in listOf(LauncherAppIcon.CLASSIC, LauncherAppIcon.PREVIEW))
                "backgroundTint" ->
                    require(value is String && Regex("^#[0-9a-fA-F]{6}$").matches(value))
                "quickTools" ->
                    require(
                        value is JSONArray &&
                            value.length() == 4 &&
                            value.strings().toSet().size == 4 &&
                            value.strings().all {
                                it in
                                    setOf(
                                        "mods",
                                        "browse",
                                        "packs",
                                        "patches",
                                        "controls",
                                        "hoster",
                                        "storage",
                                        "tasks",
                                        "accounts",
                                        "logs",
                                        "activity",
                                    )
                            }
                    )
                "launchArguments" -> {
                    require(value is JSONArray)
                    PatchRepository.validateArguments(value.strings())
                }
                else -> error("Unsupported setting: $key")
            }
            val normalized = when (key) {
                "fna3dSdl" -> "sdl3"
                "gameFrameRateCap", "renderResolutionPercent", "uiResolutionPercent", "customResolutionWidth", "customResolutionHeight", "managedHeapLimitMiB" -> (value as Number).toInt()
                else -> value
            }
            result.put(key, normalized)
            if (key == "performanceProfile") {
                val prof = normalized as String
                result.put("cpuScheduling", PerfCustomConfig.resolveEffectiveCpuScheduling(result, prof))
            } else if (key == PerfCustomConfig.KEY_CPU && result.optString("performanceProfile") == PerfCustomConfig.PROFILE_CUSTOM) {
                result.put("cpuScheduling", PerfCustomConfig.resolveEffectiveCpuScheduling(result, PerfCustomConfig.PROFILE_CUSTOM))
            } else if (key == "cpuScheduling" && !patch.has("performanceProfile")) {
                result.put("performanceProfile", if (normalized == "performance") "high" else "balanced")
            }
        }
        val resolutionTouched = RESOLUTION_FIELDS.any(patch::has)
        if (resolutionTouched) {
            if (patch.has("customResolutionEnabled") && result.optBoolean("customResolutionEnabled")) {
                result.put("fixed1080p", false)
            } else if (patch.has("fixed1080p") && result.optBoolean("fixed1080p")) {
                result.put("customResolutionEnabled", false)
            } else if (patch.has("renderResolutionPercent") && !patch.has("customResolutionEnabled")) {
                result.put("customResolutionEnabled", false)
                if (!patch.has("fixed1080p")) result.put("fixed1080p", false)
            }
            if (result.optBoolean("customResolutionEnabled")) {
                val width = result.optInt("customResolutionWidth", 0)
                val height = result.optInt("customResolutionHeight", 0)
                require(width in MIN_CUSTOM_RESOLUTION_WIDTH..MAX_CUSTOM_RESOLUTION_WIDTH &&
                    height in MIN_CUSTOM_RESOLUTION_HEIGHT..MAX_CUSTOM_RESOLUTION_HEIGHT &&
                    width >= height) {
                    "Custom resolution must be landscape, between ${MIN_CUSTOM_RESOLUTION_WIDTH}×${MIN_CUSTOM_RESOLUTION_HEIGHT} and ${MAX_CUSTOM_RESOLUTION_WIDTH}×${MAX_CUSTOM_RESOLUTION_HEIGHT}"
                }
            }
        }
        if (patch.has("controlTextureSource")) {
            GameStorage(context).instances().saveControlTextureSource(result.getString("controlTextureSource"))
            if (patch.length() == 1) return result
        }
        if (INSTANCE_FIELDS.any { it != "controlTextureSource" && patch.has(it) }) {
            val instances = GameStorage(context).instances()
            val scoped = instances.preferences()
            if ((patch.has("textureMemorySaving") || patch.has("rendererPlugin")) && !scoped.has("managedMemoryMode")) {
                scoped.put("managedMemoryMode", result.getString("managedMemoryMode"))
            }
            for (key in INSTANCE_FIELDS) if (key != "controlTextureSource" && patch.has(key)) scoped.put(key, result.get(key))
            if (resolutionTouched) {
                scoped.put("fixed1080p", result.optBoolean("fixed1080p"))
                scoped.put("customResolutionEnabled", result.optBoolean("customResolutionEnabled"))
                if (result.has("renderResolutionPercent")) scoped.put("renderResolutionPercent", result.optInt("renderResolutionPercent", 100))
                if (result.has("customResolutionWidth")) scoped.put("customResolutionWidth", result.optInt("customResolutionWidth"))
                if (result.has("customResolutionHeight")) scoped.put("customResolutionHeight", result.optInt("customResolutionHeight"))
            }
            if (patch.has("performanceProfile") || patch.has(PerfCustomConfig.KEY_CPU)) {
                scoped.put("cpuScheduling", result.getString("cpuScheduling"))
            } else if (patch.has("cpuScheduling")) {
                scoped.put("performanceProfile", result.getString("performanceProfile"))
            }
            instances.savePreferences(scoped)
            // Only an explicit launcher resolution change supersedes the in-game choice.
            if (resolutionTouched) Files.deleteIfExists(GameInstances.renderResolutionFile(instances.userData()).toPath())
        }
        val global = runCatching { JSONObject(storage.getString("preferences", "{}") ?: "{}") }.getOrDefault(JSONObject())
        for (key in patch.keys()) if (key !in INSTANCE_FIELDS) global.put(key, result.get(key))
        if (resolutionTouched) RESOLUTION_FIELDS.forEach { global.remove(it) }
        storage.edit().putString("preferences", global.toString()).commit()
        return result
    }

    companion object {
        internal fun readGameResolution(file: File): Pair<Int, Int>? {
            if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() !in 1L..32L) return null
            val parts = file.readText().trim().split('x')
            if (parts.size != 2) return null
            val width = parts[0].toIntOrNull() ?: return null
            val height = parts[1].toIntOrNull() ?: return null
            if (width !in MIN_CUSTOM_RESOLUTION_WIDTH..MAX_CUSTOM_RESOLUTION_WIDTH ||
                height !in MIN_CUSTOM_RESOLUTION_HEIGHT..MAX_CUSTOM_RESOLUTION_HEIGHT || width < height) return null
            return width to height
        }

        internal const val DEFAULT_CUSTOM_RESOLUTION_WIDTH = 1600
        internal const val DEFAULT_CUSTOM_RESOLUTION_HEIGHT = 720
        // Decoupled World Scale renders the world into its own target, so the custom size is a world
        // size: keep the floor low enough for values like 240x160 (patch floor is 128x96).
        const val MIN_CUSTOM_RESOLUTION_WIDTH = 200
        const val MAX_CUSTOM_RESOLUTION_WIDTH = 3840
        const val MIN_CUSTOM_RESOLUTION_HEIGHT = 100
        const val MAX_CUSTOM_RESOLUTION_HEIGHT = 2160
        const val MIN_RENDER_RESOLUTION_PERCENT = 25
        const val MAX_RENDER_RESOLUTION_PERCENT = 100
        const val MIN_UI_RESOLUTION_PERCENT = 25
        const val MAX_UI_RESOLUTION_PERCENT = 100
        const val MIN_MANAGED_HEAP_LIMIT_MIB = 512
        const val MAX_MANAGED_HEAP_LIMIT_MIB = 12288
        val PERFORMANCE_PROFILES = listOf("power-saving", "balanced", "high", "max", "ultra", "custom")
        val AUDIO_DRIVERS = listOf("auto", "aaudio", "openslES")
        const val UNLIMITED_FRAME_RATE_CAP = 0
        const val MIN_FRAME_RATE_CAP = 30
        const val MAX_FRAME_RATE_CAP = 240
        val FRAME_RATE_CAP_PRESETS = listOf(30, 45, 60, 90, 120, 144, UNLIMITED_FRAME_RATE_CAP)

        fun isValidFrameRateCap(value: Int): Boolean =
            value == UNLIMITED_FRAME_RATE_CAP || value in MIN_FRAME_RATE_CAP..MAX_FRAME_RATE_CAP

        private fun legacyPerformanceProfile(preferences: JSONObject) =
            if (preferences.optString("cpuScheduling") == "performance") "high" else "balanced"

        private fun legacyManagedMemoryMode(preferences: JSONObject) =
            if (preferences.optBoolean("textureMemorySaving") &&
                preferences.optString("rendererPlugin", "native") in setOf("native", "vulkan"))
                "aggressive" else "default"

        private val RESOLUTION_FIELDS = setOf(
            "renderResolutionPercent", "fixed1080p", "customResolutionEnabled", "customResolutionWidth", "customResolutionHeight",
        )
        val INSTANCE_FIELDS = RESOLUTION_FIELDS + setOf(
            "fna3dSdl", "rendererPlugin", "vulkanDriver",
            "gameFrameRateCap", "highRefreshRate", "vulkanDiagnostics",
            "glesDiscardTargets", "textureMemorySaving", "textureOriginalsOnDisk", "worldUpscaleFilter", "keepAspectRatio", "decoupledWorldScale", "dynamicResolutionScale", "uiResolutionPercent", "shaderLowPrecision", "managedMemoryMode", "managedHeapLimitMiB",
            "gameCores", "steadyCores", "gpuHighClock", "turnipSysmem",
            "dotnetRuntime", "cpuScheduling", "performanceProfile", "perfCustomCpu", "perfCustomAdpf", "perfCustomThermal", "perfCustomGc", "adpfEnabled", "swappyEnabled", "audioDriver", "fastModLoad", "modLoadFastPath", "backgroundModLoading",
            "launchArguments", "autoBackup", "controlTextureSource",
        )
    }
}
