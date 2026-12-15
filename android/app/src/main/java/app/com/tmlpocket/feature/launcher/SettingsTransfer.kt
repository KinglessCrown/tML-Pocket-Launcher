package app.com.tmlpocket.feature.launcher

import app.com.tmlpocket.feature.patches.PatchRepository
import app.com.tmlpocket.feature.renderers.Fna3dVersion
import app.com.tmlpocket.feature.renderers.RendererSelection
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned JSON import/export for Performance, Game Rendering, and Game Effects presets.
 *
 * Built-in effect tiers (low / mid / high / flagship) never export or modify CPU usage settings
 * (performanceProfile, cpuScheduling, gameCores, steadyCores, adpfEnabled, gpuHighClock).
 * Only custom presets export and restore CPU usage settings alongside custom PerfConfig overrides.
 */
internal object SettingsTransfer {
    const val SCHEMA = "tml-pocket-settings-v1"
    const val VERSION = 1
    const val MAX_IMPORT_BYTES = 512 * 1024

    val CPU_USAGE_FIELDS = setOf(
        "performanceProfile",
        "cpuScheduling",
        "gameCores",
        "steadyCores",
        "adpfEnabled",
        "gpuHighClock",
    )

    private val NON_CPU_PERFORMANCE_FIELDS = listOf(
        "managedMemoryMode",
        "managedHeapLimitMiB",
        "swappyEnabled",
        "modLoadFastPath",
        "backgroundModLoading",
        "launchArguments",
    )

    private val RENDERING_FIELDS = listOf(
        "renderResolutionPercent",
        "fixed1080p",
        "customResolutionEnabled",
        "customResolutionWidth",
        "customResolutionHeight",
        "worldUpscaleFilter",
        "gameFrameRateCap",
        "highRefreshRate",
        "rendererPlugin",
        "fna3dVersion",
        "vulkanDriver",
        "turnipSysmem",
        "vulkanDiagnostics",
        "textureMemorySaving",
        "textureOriginalsOnDisk",
        "shaderLowPrecision",
        "glesDiscardTargets",
    )

    private val FRAME_RATE_CAPS = setOf(60, 120, 0)
    private val UPSCALE_FILTERS = setOf("smooth", "crisp", "cas")
    private val MEMORY_MODES = setOf("default", "balanced", "aggressive")

    data class DeviceCapabilities(
        val is64Bit: Boolean,
        val safeMaxHeapLimitMiB: Int,
        val availableCpuIds: Set<Int>,
        val kgslAvailable: Boolean,
        val availableRenderers: Set<String>,
        val customVulkanSupported: Boolean,
        val installedVulkanDrivers: Set<String>,
        val recommendedEngineTier: String,
    )

    data class ExportResult(
        val json: String,
        val fileName: String,
        val tier: String,
    )

    data class ImportPlan(
        val preferencesPatch: JSONObject,
        val engineEffectsPatch: JSONObject?,
        val mobilePerfEnabled: Boolean?,
        val tier: String,
        val cpuUsageApplied: Boolean,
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
        for (key in NON_CPU_PERFORMANCE_FIELDS) {
            if (preferences.has(key)) performance.put(key, cloneValue(preferences.get(key)))
        }
        if (isCustom) {
            for (key in CPU_USAGE_FIELDS) {
                if (preferences.has(key)) performance.put(key, cloneValue(preferences.get(key)))
            }
        }

        val rendering = JSONObject()
        for (key in RENDERING_FIELDS) {
            if (preferences.has(key)) rendering.put(key, cloneValue(preferences.get(key)))
        }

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
        require(rawJson.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "配置文件过大" }
        val root = runCatching { JSONObject(rawJson.trim()) }
            .getOrElse { throw IllegalArgumentException("配置文件格式无效") }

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
                notes = emptyList(),
            )
        }

        val schema = root.optString("schema")
        if (schema.isNotEmpty() && schema != SCHEMA) {
            throw IllegalArgumentException("不支持的配置文件格式")
        }

        val perfIn = root.optJSONObject("performance")
        val renderIn = root.optJSONObject("rendering")
        val effectsIn = root.optJSONObject("engineEffects")
        require(perfIn != null || renderIn != null || effectsIn != null) { "配置文件中未包含可导入的设置项" }

        val notes = mutableListOf<String>()
        val prefPatch = JSONObject()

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
                effectsPatch = extractPerfConfig(cfg)
            }
        }

        var cpuUsageApplied = false
        if (perfIn != null) {
            applyNonCpuPerformance(perfIn, prefPatch, device, notes)
            if (isCustom) {
                cpuUsageApplied = applyCustomCpuUsage(perfIn, prefPatch, device, notes)
            }
        }

        if (renderIn != null) {
            applyRendering(renderIn, prefPatch, device, notes)
        }

        require(prefPatch.length() > 0 || effectsPatch != null || mobilePerfEnabled != null) {
            "配置文件中未包含可导入的设置项"
        }

        return ImportPlan(
            preferencesPatch = prefPatch,
            engineEffectsPatch = effectsPatch,
            mobilePerfEnabled = mobilePerfEnabled,
            tier = effectsTier,
            cpuUsageApplied = cpuUsageApplied,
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
        val baseKeys = listOf(
            "GcSustainedLowLatency",
            "OffscreenDustCulling",
            "OffscreenGoreCulling",
            "MaxActiveDustBudget",
            "LightingUpdateBudget",
            "RenderTargetCadence",
            "TileBatching",
            "HotLoopPooling",
            "SimdLightBlur",
            "BigLittleParallelTuning",
            "AssetLookupCache",
            "OffscreenVisualDrawCulling",
            "LowEndCullMargins",
            "ThermalAutoStepDown",
            "ThermalStepDownMode",
        )
        for (key in baseKeys) {
            if (source.has(key)) out.put(key, source.get(key))
        }
        for ((key, _) in EngineEffectsConfig.EXTENDED_BOOL_DEFAULTS) {
            if (source.has(key) && source.opt(key) is Boolean) {
                out.put(key, source.optBoolean(key))
            }
        }
        return out
    }

    private fun applyNonCpuPerformance(
        perfIn: JSONObject,
        prefPatch: JSONObject,
        device: DeviceCapabilities,
        notes: MutableList<String>,
    ) {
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

        for (key in listOf("swappyEnabled", "modLoadFastPath", "backgroundModLoading")) {
            if (perfIn.has(key) && perfIn.opt(key) is Boolean) {
                prefPatch.put(key, perfIn.optBoolean(key))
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
    }

    private fun applyCustomCpuUsage(
        perfIn: JSONObject,
        prefPatch: JSONObject,
        device: DeviceCapabilities,
        notes: MutableList<String>,
    ): Boolean {
        var applied = false
        val profile = perfIn.optString("performanceProfile")
        if (profile in LauncherSettings.PERFORMANCE_PROFILES) {
            prefPatch.put("performanceProfile", profile)
            applied = true
        } else {
            val sched = perfIn.optString("cpuScheduling")
            if (sched == "system" || sched == "performance") {
                prefPatch.put("cpuScheduling", sched)
                applied = true
            }
        }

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

        for (key in listOf("steadyCores", "adpfEnabled")) {
            if (perfIn.has(key) && perfIn.opt(key) is Boolean) {
                prefPatch.put(key, perfIn.optBoolean(key))
                applied = true
            }
        }

        if (perfIn.has("gpuHighClock") && perfIn.opt("gpuHighClock") is Boolean) {
            val wantsHighClock = perfIn.optBoolean("gpuHighClock")
            if (!wantsHighClock || device.kgslAvailable) {
                prefPatch.put("gpuHighClock", wantsHighClock)
                applied = true
            } else {
                notes.add("kgsl-unavailable")
            }
        }

        return applied
    }

    private fun applyRendering(
        renderIn: JSONObject,
        prefPatch: JSONObject,
        device: DeviceCapabilities,
        notes: MutableList<String>,
    ) {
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

        val filter = renderIn.optString("worldUpscaleFilter")
        if (filter in UPSCALE_FILTERS) prefPatch.put("worldUpscaleFilter", filter)

        if (renderIn.has("gameFrameRateCap") && renderIn.opt("gameFrameRateCap") is Number) {
            val cap = (renderIn.opt("gameFrameRateCap") as Number).toInt()
            if (cap in FRAME_RATE_CAPS) prefPatch.put("gameFrameRateCap", cap)
        }

        val engine = Fna3dVersion.find(renderIn.optString("fna3dVersion"))
        if (engine != null) prefPatch.put("fna3dVersion", engine.id)

        if (renderIn.has("rendererPlugin") && renderIn.opt("rendererPlugin") is String) {
            val plugin = renderIn.optString("rendererPlugin")
            if (RendererSelection.isValidIdentity(plugin) &&
                RendererSelection.isAvailable(plugin, device.availableRenderers)
            ) {
                prefPatch.put("rendererPlugin", plugin)
            } else {
                prefPatch.put("rendererPlugin", "native")
                notes.add("renderer-fallback")
            }
        }

        if (renderIn.has("vulkanDriver") && renderIn.opt("vulkanDriver") is String) {
            val drv = renderIn.optString("vulkanDriver")
            when {
                drv == "system" -> prefPatch.put("vulkanDriver", "system")
                drv == "turnip" && device.customVulkanSupported -> prefPatch.put("vulkanDriver", "turnip")
                device.customVulkanSupported && drv in device.installedVulkanDrivers -> prefPatch.put("vulkanDriver", drv)
                else -> {
                    prefPatch.put("vulkanDriver", if (device.customVulkanSupported) "turnip" else "system")
                    notes.add("vulkan-driver-fallback")
                }
            }
        }

        for (key in listOf(
            "highRefreshRate",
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
    }

    private fun cloneValue(value: Any): Any = when (value) {
        is JSONObject -> JSONObject(value.toString())
        is JSONArray -> JSONArray(value.toString())
        else -> value
    }
}
