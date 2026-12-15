package app.com.tmlpocket.feature.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTransferTest {
    private val sampleDevice = SettingsTransfer.DeviceCapabilities(
        is64Bit = true,
        safeMaxHeapLimitMiB = 6144,
        availableCpuIds = setOf(0, 1, 2, 3, 4, 5, 6, 7),
        kgslAvailable = true,
        availableRenderers = setOf("native", "vulkan"),
        customVulkanSupported = true,
        installedVulkanDrivers = setOf("turnip-custom-1"),
        recommendedEngineTier = "mid",
    )

    private fun samplePreferences(): JSONObject = JSONObject()
        .put("performanceProfile", "max")
        .put("cpuScheduling", "performance")
        .put("gameCores", "4,5,6,7")
        .put("steadyCores", true)
        .put("adpfEnabled", false)
        .put("gpuHighClock", true)
        .put("managedMemoryMode", "balanced")
        .put("managedHeapLimitMiB", 4096)
        .put("swappyEnabled", false)
        .put("modLoadFastPath", true)
        .put("backgroundModLoading", false)
        .put("customResolutionEnabled", true)
        .put("customResolutionWidth", 1600)
        .put("customResolutionHeight", 720)
        .put("worldUpscaleFilter", "cas")
        .put("gameFrameRateCap", 60)
        .put("highRefreshRate", true)
        .put("rendererPlugin", "vulkan")
        .put("fna3dVersion", "current")
        .put("vulkanDriver", "turnip")
        .put("textureMemorySaving", true)
        .put("shaderLowPrecision", true)
        .put("glesDiscardTargets", true)

    @Test
    fun builtInTiersDoNotExportOrApplyCpuUsageSettings() {
        for (tier in listOf("low", "mid", "high", "flagship")) {
            val effects = EngineEffectsConfig.preset(tier).put("tier", tier)
            val exported = SettingsTransfer.exportPreset(samplePreferences(), effects, mobilePerfEnabled = true)
            assertEquals(tier, exported.tier)

            val json = JSONObject(exported.json)
            val perf = json.getJSONObject("performance")
            for (cpuKey in SettingsTransfer.CPU_USAGE_FIELDS) {
                assertFalse("Tier $tier should not export $cpuKey", perf.has(cpuKey))
            }

            // Even if someone manually adds CPU fields into a low/mid/high preset, import must ignore them.
            perf.put("performanceProfile", "max")
            perf.put("cpuScheduling", "performance")
            perf.put("gameCores", "6,7")
            perf.put("steadyCores", true)
            perf.put("adpfEnabled", false)
            perf.put("gpuHighClock", true)

            val plan = SettingsTransfer.parseImport(json.toString(), sampleDevice)
            assertEquals(tier, plan.tier)
            assertFalse("Tier $tier must not apply CPU usage", plan.cpuUsageApplied)
            for (cpuKey in SettingsTransfer.CPU_USAGE_FIELDS) {
                assertFalse("Tier $tier must not write $cpuKey", plan.preferencesPatch.has(cpuKey))
            }
            assertEquals(tier, plan.engineEffectsPatch?.optString("tier"))
            assertEquals("vulkan", plan.preferencesPatch.optString("rendererPlugin"))
            assertEquals(1600, plan.preferencesPatch.optInt("customResolutionWidth"))
        }
    }

    @Test
    fun customTierExportsAndAppliesCpuUsageAndCustomPerfConfig() {
        val customEffects = EngineEffectsConfig.preset("mid")
            .put("MaxActiveDustBudget", 950)
            .put("RenderTargetCadence", 4)
            .put("LazyTextures", false)
        val exported = SettingsTransfer.exportPreset(samplePreferences(), customEffects, mobilePerfEnabled = true)
        assertEquals("custom", exported.tier)

        val plan = SettingsTransfer.parseImport(exported.json, sampleDevice)
        assertEquals("custom", plan.tier)
        assertTrue(plan.cpuUsageApplied)
        assertEquals("max", plan.preferencesPatch.optString("performanceProfile"))
        assertEquals("4,5,6,7", plan.preferencesPatch.optString("gameCores"))
        assertEquals(true, plan.preferencesPatch.optBoolean("steadyCores"))
        assertEquals(false, plan.preferencesPatch.optBoolean("adpfEnabled"))
        assertEquals(true, plan.preferencesPatch.optBoolean("gpuHighClock"))
        assertNotNull(plan.engineEffectsPatch)
        assertEquals(950, plan.engineEffectsPatch?.optInt("MaxActiveDustBudget"))
        assertEquals(4, plan.engineEffectsPatch?.optInt("RenderTargetCadence"))
        assertEquals(false, plan.engineEffectsPatch?.optBoolean("LazyTextures"))
    }

    @Test
    fun crossDeviceImportSanitizesUnsupportedCoresHeapAndDrivers() {
        val customEffects = EngineEffectsConfig.preset("low").put("MaxActiveDustBudget", 777)
        val prefs = samplePreferences()
            .put("rendererPlugin", "dev.tml.renderer.gl4es:gl4es")
            .put("vulkanDriver", "missing-driver-id")
            .put("managedHeapLimitMiB", 10240)
            .put("gameCores", "6,7,8,9")
        val exported = SettingsTransfer.exportPreset(prefs, customEffects, mobilePerfEnabled = true)

        val constrainedDevice = sampleDevice.copy(
            safeMaxHeapLimitMiB = 4096,
            availableCpuIds = setOf(0, 1, 2, 3),
            kgslAvailable = false,
            availableRenderers = setOf("native"),
            customVulkanSupported = false,
            installedVulkanDrivers = emptySet(),
        )
        val plan = SettingsTransfer.parseImport(exported.json, constrainedDevice)
        assertEquals("native", plan.preferencesPatch.optString("rendererPlugin"))
        assertEquals("system", plan.preferencesPatch.optString("vulkanDriver"))
        assertEquals(4096, plan.preferencesPatch.optInt("managedHeapLimitMiB"))
        assertEquals("profile", plan.preferencesPatch.optString("gameCores"))
        assertFalse(plan.preferencesPatch.has("gpuHighClock"))
        assertTrue(plan.notes.isNotEmpty())
    }

    @Test
    fun rawPerfConfigJsonImportDetectsTierWithoutTouchingCpu() {
        val rawHigh = EngineEffectsConfig.preset("high").toString()
        val plan = SettingsTransfer.parseImport(rawHigh, sampleDevice)
        assertEquals("high", plan.tier)
        assertFalse(plan.cpuUsageApplied)
        assertEquals(0, plan.preferencesPatch.length())
        assertEquals("high", plan.engineEffectsPatch?.optString("tier"))
    }
}
