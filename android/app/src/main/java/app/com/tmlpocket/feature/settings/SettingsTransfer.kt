package app.com.tmlpocket.feature.settings

import app.com.tmlpocket.core.config.DotnetRuntime
import app.com.tmlpocket.core.config.EngineEffectsConfig
import app.com.tmlpocket.core.config.PerfCustomConfig
import app.com.tmlpocket.feature.patches.PatchRepository
import app.com.tmlpocket.feature.renderers.RendererSelection
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned JSON import/export for Performance, Game Rendering, Advanced, and Game Effects presets.
 *
 * Built-in effect tiers (low / mid / high / flagship / ultra) never export or modify CPU core usage
 * settings (gameCores, steadyCores). Only custom presets export and apply CPU core settings
 * alongside custom PerfConfig.json overrides.
 *
 * Missing downloadable renderer plugins (e.g. ANGLE, DXVK, GL4ES, MobileGlues, MobileGL) and
 * missing .NET runtimes (10 / 11) are deferred as pending selections until auto-download succeeds
 * so cancelled or offline imports never leave the launcher pointing at an uninstalled component.
 */
internal object SettingsTransfer {
    const val SCHEMA = "tml-pocket-settings-v1"
    const val VERSION = 2
    const val MAX_IMPORT_BYTES = 512 * 1024

    /** CPU core usage fields: strictly custom-tier only. */
    val CPU_USAGE_FIELDS = setOf(
        "gameCores",
        "steadyCores",
    )

    private val customProfiles = listOf(
        PerfCustomConfig.KEY_CPU, PerfCustomConfig.KEY_ADPF, PerfCustomConfig.KEY_THERMAL, PerfCustomConfig.KEY_GC,
    )
    private val UPSCALE_FILTERS = setOf("smooth", "crisp", "cas")
    private val MEMORY_MODES = setOf("default", "balanced", "aggressive")

    private val PERF_CONFIG_BOOL_KEYS = listOf(
        "GcSustainedLowLatency",
        "OffscreenDustCulling",
        "OffscreenGoreCulling",
        "TileBatching",
        "HotLoopPooling",
        "SimdLightBlur",
        "BigLittleParallelTuning",
        "AssetLookupCache",
        "OffscreenVisualDrawCulling",
        "LowEndCullMargins",
        "ThermalAutoStepDown",
    )

    private val PERF_CONFIG_INT_KEYS = listOf(
        "MaxActiveDustBudget",
        "LightingUpdateBudget",
        "RenderTargetCadence",
    )

    data class DeviceCapabilities(
        val is64Bit: Boolean,
        val safeMaxHeapLimitMiB: Int,
        val availableCpuIds: Set<Int>,
        val kgslAvailable: Boolean,
        val availableRenderers: Set<String>,
        val customVulkanSupported: Boolean,
        val installedVulkanDrivers: Set<String>,
        val supportedDotnetRuntimes: Set<String>,
        val installedDotnetRuntimes: Set<String>,
        val downloadableDotnetRuntimes: Set<String>,
        val recommendedEngineTier: String,
        val bundledTurnipSupported: Boolean = customVulkanSupported,
    )

    data class ExportResult(
        val json: String,
        val fileName: String,
        val tier: String,
    )

    class PendingExport {
        var json: String? = null

        // Keep large presets out of the Activity's saved state. A restored picker
        // can regenerate the preset from preferences if the snapshot is missing.
        fun forSavedState(): String? = json?.takeIf { it.length <= 8192 }

        inline fun consume(regenerate: () -> String): String {
            val snapshot = json
            json = null
            return snapshot ?: regenerate()
        }
    }

    data class ImportPlan(
        val preferencesPatch: JSONObject,
        val engineEffectsPatch: JSONObject?,
        val mobilePerfEnabled: Boolean?,
        val tier: String,
        val cpuUsageApplied: Boolean,
        val pendingRendererPlugin: String?,
        val pendingDotnetRuntime: String?,
        val pendingComponentRuntime: String?,
        val missingDotnetRuntimes: List<String>,
        val notes: List<String>,
    )

    fun exportPreset(
        preferences: JSONObject,
        engineEffects: JSONObject,
        mobilePerfEnabled: Boolean,
    ): ExportResult {
        val tier = resolveTier(engineEffects)
        val isCustom = tier == "custom"

        val performance = JSONObject()
            .put("performanceProfile", preferences.optString("performanceProfile", "balanced"))
            .put("managedMemoryMode", preferences.optString("managedMemoryMode", "default"))
            .put("managedHeapLimitMiB", preferences.optInt("managedHeapLimitMiB", 0))
            .put("adpfEnabled", preferences.optBoolean("adpfEnabled", true))
            .put("swappyEnabled", preferences.optBoolean("swappyEnabled", true))
            .put("audioDriver", preferences.optString("audioDriver", "auto").takeIf { it in LauncherSettings.AUDIO_DRIVERS } ?: "auto")
            .put("modLoadFastPath", preferences.optBoolean("modLoadFastPath", true))
            .put("backgroundModLoading", preferences.optBoolean("backgroundModLoading", false))
            .put("gpuHighClock", preferences.optBoolean("gpuHighClock", false))
            .put(
                "launchArguments",
                preferences.optJSONArray("launchArguments")?.let { JSONArray(it.toString()) } ?: JSONArray(),
            )
        if (performance.optString("performanceProfile") == PerfCustomConfig.PROFILE_CUSTOM) {
            for (key in customProfiles) {
                val value = preferences.opt(key)
                if (PerfCustomConfig.isValidPref(key, value)) performance.put(key, value)
            }
        }
        if (preferences.has("dotnetRuntime")) {
            performance.put("dotnetRuntime", preferences.optString("dotnetRuntime"))
        }
        if (preferences.has("componentRuntime")) {
            performance.put("componentRuntime", preferences.optString("componentRuntime"))
        }
        if (isCustom) {
            performance.put("gameCores", preferences.optString("gameCores", "profile"))
            performance.put("steadyCores", preferences.optBoolean("steadyCores", false))
        }

        val customRes = preferences.optBoolean("customResolutionEnabled", false)
        val fixed1080 = !customRes && preferences.optBoolean("fixed1080p", false)
        val rendering = JSONObject()
            .put("customResolutionEnabled", customRes)
            .put("fixed1080p", fixed1080)
            .put("renderResolutionPercent", preferences.optInt("renderResolutionPercent", 100))
            .put(
                "customResolutionWidth",
                preferences.optInt("customResolutionWidth", LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH),
            )
            .put(
                "customResolutionHeight",
                preferences.optInt("customResolutionHeight", LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT),
            )
            .put("keepAspectRatio", preferences.optBoolean("keepAspectRatio", false))
            .put("worldUpscaleFilter", preferences.optString("worldUpscaleFilter", "smooth"))
            .put("decoupledWorldScale", preferences.optBoolean("decoupledWorldScale", false))
            .put("dynamicResolutionScale", preferences.optBoolean("dynamicResolutionScale", false))
            .put("uiResolutionPercent", preferences.optInt("uiResolutionPercent", 100))
            .put("gameFrameRateCap", preferences.optInt("gameFrameRateCap", 60))
            .put("highRefreshRate", preferences.optBoolean("highRefreshRate", true))
            .put("rendererPlugin", preferences.optString("rendererPlugin", "native"))
            .put("vulkanDriver", preferences.optString("vulkanDriver", "system"))
            .put("turnipSysmem", preferences.optBoolean("turnipSysmem", false))
            .put("vulkanDiagnostics", preferences.optBoolean("vulkanDiagnostics", false))
            .put("textureMemorySaving", preferences.optBoolean("textureMemorySaving", false))
            .put("textureOriginalsOnDisk", preferences.optBoolean("textureOriginalsOnDisk", true))
            .put("shaderLowPrecision", preferences.optBoolean("shaderLowPrecision", false))
            .put("glesDiscardTargets", preferences.optBoolean("glesDiscardTargets", true))

        val effectsOut = JSONObject()
            .put("enabled", mobilePerfEnabled)
            .put("tier", tier)
        if (isCustom) {
            effectsOut.put("config", extractPerfConfig(engineEffects))
        }

        val root = JSONObject()
            .put("schema", SCHEMA)
            .put("version", VERSION)
            .put("tier", tier)
            .put("performance", performance)
            .put("rendering", rendering)
            .put("engineEffects", effectsOut)

        val safeTier = if (tier in EngineEffectsConfig.TIERS || tier == "custom") tier else "custom"
        return ExportResult(
            json = root.toString(2) + "\n",
            fileName = "tml-settings-$safeTier.json",
            tier = safeTier,
        )
    }

    fun parseImport(rawJson: String, device: DeviceCapabilities): ImportPlan {
        require(rawJson.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "Settings file is too large." }
        val cleaned = rawJson.removePrefix("\uFEFF").trim()
        val root = runCatching { JSONObject(cleaned) }
            .getOrElse { throw IllegalArgumentException("Invalid settings JSON file.") }

        // Allow direct import of a raw PerfConfig.json without touching CPU or rendering preferences.
        if (!root.has("schema") && !root.has("performance") && !root.has("rendering") && isRawPerfConfig(root)) {
            val detected = EngineEffectsConfig.detectTier(root)
            val effectsPatch = if (detected in EngineEffectsConfig.TIERS) {
                JSONObject().put("tier", detected)
            } else {
                extractPerfConfig(root)
            }
            return ImportPlan(
                preferencesPatch = JSONObject(),
                engineEffectsPatch = effectsPatch,
                mobilePerfEnabled = true,
                tier = detected,
                cpuUsageApplied = false,
                pendingRendererPlugin = null,
                pendingDotnetRuntime = null,
                pendingComponentRuntime = null,
                missingDotnetRuntimes = emptyList(),
                notes = emptyList(),
            )
        }

        val schema = root.optString("schema")
        if (schema.isNotEmpty() && schema != SCHEMA) {
            throw IllegalArgumentException("Unsupported settings file format.")
        }

        val perfIn = root.optJSONObject("performance")
        val renderIn = root.optJSONObject("rendering")
        val effectsIn = root.optJSONObject("engineEffects")
        require(perfIn != null || renderIn != null || effectsIn != null) { "No importable settings found in this file." }

        val notes = mutableListOf<String>()
        val prefPatch = JSONObject()
        val missingRuntimes = linkedSetOf<String>()
        var pendingDotnet: String? = null
        var pendingComponent: String? = null

        val effectsTier = determineImportTier(root, effectsIn)
        val isCustom = effectsTier == "custom"

        var effectsPatch: JSONObject? = null
        var mobilePerfEnabled: Boolean? = null
        if (effectsIn != null) {
            if (effectsIn.has("enabled") && effectsIn.opt("enabled") is Boolean) {
                mobilePerfEnabled = effectsIn.optBoolean("enabled")
            }
            if (effectsTier in EngineEffectsConfig.TIERS) {
                effectsPatch = JSONObject().put("tier", effectsTier)
            } else {
                val cfg = effectsIn.optJSONObject("config") ?: effectsIn
                val extracted = extractPerfConfig(cfg)
                if (extracted.length() > 0) effectsPatch = extracted
            }
        }

        var cpuUsageApplied = false
        if (perfIn != null) {
            val (pDotnet, pComp) = applyPerformance(perfIn, prefPatch, device, missingRuntimes, notes)
            pendingDotnet = pDotnet
            pendingComponent = pComp
            if (isCustom) {
                cpuUsageApplied = applyCustomCpuUsage(perfIn, prefPatch, device, notes)
            }
        }

        val pendingRenderer = if (renderIn != null) {
            applyRendering(renderIn, prefPatch, device, notes)
        } else {
            null
        }

        require(
            prefPatch.length() > 0 ||
                effectsPatch != null ||
                mobilePerfEnabled != null ||
                pendingRenderer != null ||
                missingRuntimes.isNotEmpty(),
        ) {
            "No importable settings found in this file."
        }

        return ImportPlan(
            preferencesPatch = prefPatch,
            engineEffectsPatch = effectsPatch,
            mobilePerfEnabled = mobilePerfEnabled,
            tier = effectsTier,
            cpuUsageApplied = cpuUsageApplied,
            pendingRendererPlugin = pendingRenderer,
            pendingDotnetRuntime = pendingDotnet,
            pendingComponentRuntime = pendingComponent,
            missingDotnetRuntimes = missingRuntimes.toList(),
            notes = notes,
        )
    }

    private fun resolveTier(engineEffects: JSONObject): String {
        val detected = EngineEffectsConfig.detectTier(engineEffects)
        if (detected in EngineEffectsConfig.TIERS) return detected
        val declared = engineEffects.optString("tier").trim().lowercase(Locale.ROOT)
        return if (declared in EngineEffectsConfig.TIERS) declared else "custom"
    }

    private fun determineImportTier(root: JSONObject, effectsIn: JSONObject?): String {
        val declared = (effectsIn?.optString("tier").orEmpty().ifBlank { root.optString("tier") })
            .trim()
            .lowercase(Locale.ROOT)
        if (declared in EngineEffectsConfig.TIERS) return declared
        if (declared == "custom") return "custom"
        val cfg = effectsIn?.optJSONObject("config") ?: effectsIn
        return if (cfg != null && isRawPerfConfig(cfg)) EngineEffectsConfig.detectTier(cfg) else "custom"
    }

    private fun isRawPerfConfig(obj: JSONObject): Boolean =
        obj.has("MaxActiveDustBudget") ||
            obj.has("LightingUpdateBudget") ||
            obj.has("RenderTargetCadence") ||
            obj.has("TileBatching") ||
            obj.has("ThermalStepDownMode")

    private fun extractPerfConfig(source: JSONObject): JSONObject {
        val out = JSONObject()
        for (key in PERF_CONFIG_BOOL_KEYS) {
            if (source.has(key) && source.opt(key) is Boolean) {
                out.put(key, source.optBoolean(key))
            }
        }
        for (key in PERF_CONFIG_INT_KEYS) {
            if (source.has(key) && source.opt(key) is Number) {
                out.put(key, (source.opt(key) as Number).toInt())
            }
        }
        if (source.has("ThermalStepDownMode")) {
            val raw = source.opt("ThermalStepDownMode")
            if (raw is String || raw is Boolean) {
                out.put("ThermalStepDownMode", EngineEffectsConfig.normalizeThermalMode(raw, "on"))
            }
        }
        for ((key, _) in EngineEffectsConfig.EXTENDED_BOOL_DEFAULTS) {
            if (source.has(key) && source.opt(key) is Boolean) {
                out.put(key, source.optBoolean(key))
            }
        }
        return out
    }

    private fun applyPerformance(
        perfIn: JSONObject,
        prefPatch: JSONObject,
        device: DeviceCapabilities,
        missingRuntimes: MutableSet<String>,
        notes: MutableList<String>,
    ): Pair<String?, String?> {
        var pendingDotnet: String? = null
        var pendingComponent: String? = null

        val profile = perfIn.optString("performanceProfile")
        if (profile in LauncherSettings.PERFORMANCE_PROFILES) {
            prefPatch.put("performanceProfile", profile)
            if (profile == PerfCustomConfig.PROFILE_CUSTOM) {
                for (key in customProfiles) {
                    val value = perfIn.opt(key)
                    if (PerfCustomConfig.isValidPref(key, value)) prefPatch.put(key, value)
                }
            }
        } else {
            val sched = perfIn.optString("cpuScheduling")
            if (sched == "system" || sched == "performance") {
                prefPatch.put("performanceProfile", if (sched == "performance") "high" else "balanced")
            }
        }

        if (perfIn.has("dotnetRuntime") && perfIn.opt("dotnetRuntime") is String) {
            val major = perfIn.optString("dotnetRuntime").trim()
            if (major in device.supportedDotnetRuntimes) {
                if (major in device.installedDotnetRuntimes) {
                    prefPatch.put("dotnetRuntime", major)
                } else if (major in device.downloadableDotnetRuntimes) {
                    missingRuntimes.add(major)
                    pendingDotnet = major
                } else {
                    notes.add("dotnet-unavailable")
                }
            } else if (major.isNotEmpty()) {
                notes.add("dotnet-unsupported")
            }
        }

        if (perfIn.has("componentRuntime") && perfIn.opt("componentRuntime") is String) {
            val comp = perfIn.optString("componentRuntime").trim()
            when {
                comp == DotnetRuntime.FOLLOW_GAME -> prefPatch.put("componentRuntime", comp)
                comp in device.supportedDotnetRuntimes -> {
                    if (comp in device.installedDotnetRuntimes) {
                        prefPatch.put("componentRuntime", comp)
                    } else if (comp in device.downloadableDotnetRuntimes) {
                        missingRuntimes.add(comp)
                        pendingComponent = comp
                    } else {
                        notes.add("component-runtime-unavailable")
                    }
                }
                comp.isNotEmpty() -> notes.add("component-runtime-unsupported")
            }
        }

        val memMode = perfIn.optString("managedMemoryMode")
        if (memMode in MEMORY_MODES) prefPatch.put("managedMemoryMode", memMode)

        if (perfIn.has("managedHeapLimitMiB") && perfIn.opt("managedHeapLimitMiB") is Number) {
            val rawHeap = (perfIn.opt("managedHeapLimitMiB") as Number).toInt()
            if (!device.is64Bit) {
                if (rawHeap > 0) notes.add("heap-32bit")
            } else if (rawHeap == 0) {
                prefPatch.put("managedHeapLimitMiB", 0)
            } else {
                val maxSafe = device.safeMaxHeapLimitMiB
                    .coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB)
                val clamped = rawHeap.coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, maxSafe)
                if (clamped != rawHeap) notes.add("heap-clamped")
                prefPatch.put("managedHeapLimitMiB", clamped)
            }
        }

        for (key in listOf("adpfEnabled", "swappyEnabled", "modLoadFastPath", "backgroundModLoading")) {
            if (perfIn.has(key) && perfIn.opt(key) is Boolean) {
                prefPatch.put(key, perfIn.optBoolean(key))
            }
        }
        val audioDrv = perfIn.optString("audioDriver").takeIf { it in LauncherSettings.AUDIO_DRIVERS }
        if (audioDrv != null) {
            prefPatch.put("audioDriver", audioDrv)
        }

        if (perfIn.has("gpuHighClock") && perfIn.opt("gpuHighClock") is Boolean) {
            val wantsHighClock = perfIn.optBoolean("gpuHighClock")
            if (!wantsHighClock || device.kgslAvailable) {
                prefPatch.put("gpuHighClock", wantsHighClock)
            } else {
                notes.add("kgsl-unavailable")
            }
        }

        val args = perfIn.optJSONArray("launchArguments")
        if (args != null) {
            val list = (0 until args.length()).mapNotNull { i -> args.opt(i) as? String }
            if (runCatching { PatchRepository.validateArguments(list) }.isSuccess) {
                prefPatch.put("launchArguments", JSONArray(list))
            } else {
                notes.add("launch-args-skipped")
            }
        }

        return pendingDotnet to pendingComponent
    }

    private fun applyCustomCpuUsage(
        perfIn: JSONObject,
        prefPatch: JSONObject,
        device: DeviceCapabilities,
        notes: MutableList<String>,
    ): Boolean {
        var applied = false

        if (perfIn.has("gameCores") && perfIn.opt("gameCores") is String) {
            val rawCores = perfIn.optString("gameCores").trim()
            if (rawCores == "profile" || rawCores == "system") {
                prefPatch.put("gameCores", rawCores)
                applied = true
            } else if (rawCores.isNotEmpty() && rawCores.length <= 512) {
                val parsed = rawCores.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..1023 }.distinct().sorted()
                val validForDevice = if (device.availableCpuIds.isEmpty()) {
                    parsed
                } else {
                    parsed.filter { it in device.availableCpuIds }
                }
                if (validForDevice.isNotEmpty() && validForDevice.size == parsed.size) {
                    prefPatch.put("gameCores", validForDevice.joinToString(","))
                } else {
                    prefPatch.put("gameCores", "profile")
                    notes.add("cpu-cores-fallback")
                }
                applied = true
            }
        }

        if (perfIn.has("steadyCores") && perfIn.opt("steadyCores") is Boolean) {
            prefPatch.put("steadyCores", perfIn.optBoolean("steadyCores"))
            applied = true
        }

        return applied
    }

    private fun applyRendering(
        renderIn: JSONObject,
        prefPatch: JSONObject,
        device: DeviceCapabilities,
        notes: MutableList<String>,
    ): String? {
        val customEn = renderIn.optBoolean("customResolutionEnabled", false)
        val fixed1080 = renderIn.optBoolean("fixed1080p", false)
        val hasRes = renderIn.has("customResolutionEnabled") ||
            renderIn.has("fixed1080p") ||
            renderIn.has("renderResolutionPercent") ||
            renderIn.has("customResolutionWidth") ||
            renderIn.has("customResolutionHeight")

        if (hasRes) {
            if (customEn) {
                val w = renderIn.optInt("customResolutionWidth", LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH)
                val h = renderIn.optInt("customResolutionHeight", LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT)
                if (w in LauncherSettings.MIN_CUSTOM_RESOLUTION_WIDTH..LauncherSettings.MAX_CUSTOM_RESOLUTION_WIDTH &&
                    h in LauncherSettings.MIN_CUSTOM_RESOLUTION_HEIGHT..LauncherSettings.MAX_CUSTOM_RESOLUTION_HEIGHT &&
                    w >= h
                ) {
                    prefPatch.put("customResolutionEnabled", true)
                    prefPatch.put("fixed1080p", false)
                    prefPatch.put("customResolutionWidth", w)
                    prefPatch.put("customResolutionHeight", h)
                } else {
                    notes.add("resolution-invalid")
                }
            } else if (fixed1080) {
                prefPatch.put("fixed1080p", true)
                prefPatch.put("customResolutionEnabled", false)
            } else if (renderIn.has("renderResolutionPercent") && renderIn.opt("renderResolutionPercent") is Number) {
                val pct = (renderIn.opt("renderResolutionPercent") as Number).toInt()
                    .coerceIn(LauncherSettings.MIN_RENDER_RESOLUTION_PERCENT, LauncherSettings.MAX_RENDER_RESOLUTION_PERCENT)
                prefPatch.put("fixed1080p", false)
                prefPatch.put("customResolutionEnabled", false)
                prefPatch.put("renderResolutionPercent", pct)
            }
        }

        (renderIn.opt("uiResolutionPercent") as? Number)?.let { value ->
            prefPatch.put("uiResolutionPercent", value.toInt().coerceIn(
                LauncherSettings.MIN_UI_RESOLUTION_PERCENT, LauncherSettings.MAX_UI_RESOLUTION_PERCENT,
            ))
        }
        val filter = renderIn.optString("worldUpscaleFilter")
        if (filter in UPSCALE_FILTERS) prefPatch.put("worldUpscaleFilter", filter)

        if (renderIn.has("gameFrameRateCap") && renderIn.opt("gameFrameRateCap") is Number) {
            val cap = (renderIn.opt("gameFrameRateCap") as Number).toInt()
            if (LauncherSettings.isValidFrameRateCap(cap)) prefPatch.put("gameFrameRateCap", cap)
        }

        var pendingRenderer: String? = null
        if (renderIn.has("rendererPlugin") && renderIn.opt("rendererPlugin") is String) {
            val plugin = renderIn.optString("rendererPlugin").trim()
            if (RendererSelection.isValidIdentity(plugin)) {
                if (RendererSelection.isAvailable(plugin, device.availableRenderers)) {
                    prefPatch.put("rendererPlugin", plugin)
                } else {
                    pendingRenderer = plugin
                }
            } else if (plugin.isNotEmpty()) {
                prefPatch.put("rendererPlugin", "native")
                notes.add("renderer-fallback")
            }
        }

        if (renderIn.has("vulkanDriver") && renderIn.opt("vulkanDriver") is String) {
            val drv = renderIn.optString("vulkanDriver")
            val allowTurnip = device.customVulkanSupported && device.bundledTurnipSupported
            when {
                drv == "system" -> prefPatch.put("vulkanDriver", "system")
                drv == "turnip" && allowTurnip -> prefPatch.put("vulkanDriver", "turnip")
                device.customVulkanSupported && drv in device.installedVulkanDrivers -> prefPatch.put("vulkanDriver", drv)
                else -> {
                    prefPatch.put("vulkanDriver", if (allowTurnip) "turnip" else "system")
                    notes.add("vulkan-driver-fallback")
                }
            }
        }

        for (key in listOf(
            "keepAspectRatio",
            "highRefreshRate",
            "decoupledWorldScale",
            "dynamicResolutionScale",
            "turnipSysmem",
            "vulkanDiagnostics",
            "textureMemorySaving",
            "textureOriginalsOnDisk",
            "shaderLowPrecision",
            "glesDiscardTargets",
        )) {
            if (renderIn.has(key) && renderIn.opt(key) is Boolean) {
                prefPatch.put(key, renderIn.optBoolean(key))
            }
        }

        return pendingRenderer
    }
}
