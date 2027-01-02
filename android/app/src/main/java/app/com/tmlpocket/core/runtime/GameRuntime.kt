package app.com.tmlpocket.core.runtime

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.system.Os
import android.util.Log
import android.view.Display
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.R
import app.com.tmlpocket.core.config.DotnetRuntime
import app.com.tmlpocket.core.config.EngineEffectsConfig
import app.com.tmlpocket.core.config.PerfCustomConfig
import app.com.tmlpocket.core.platform.AndroidBridge
import app.com.tmlpocket.core.platform.NativeCoreClr
import app.com.tmlpocket.feature.installation.conversion.PeInterfaceArt
import app.com.tmlpocket.feature.installation.conversion.TouchDrawings
import app.com.tmlpocket.feature.installation.platform.GameInstances
import app.com.tmlpocket.feature.installation.platform.GameStorage
import app.com.tmlpocket.feature.mods.ModDevelopmentPack
import app.com.tmlpocket.feature.patches.PatchRepository
import app.com.tmlpocket.feature.renderers.CombinedRendererPluginPackageSource
import app.com.tmlpocket.feature.renderers.RendererBackend
import app.com.tmlpocket.feature.renderers.RendererLaunchEnvironment
import app.com.tmlpocket.feature.renderers.RendererPluginAssetStager
import app.com.tmlpocket.feature.renderers.RendererPluginRepository
import app.com.tmlpocket.feature.renderers.RendererSelection
import app.com.tmlpocket.feature.renderers.TurnipDriver
import app.com.tmlpocket.feature.settings.LauncherSettings
import java.io.File
import kotlin.math.roundToInt

object GameRuntime {
    const val THREAD_STACK_BYTES = 8L * 1024 * 1024
    private const val TAG = "tMLPocketCoreClr"
    private val cryptoLoadLock = Any()
    private var cryptoLibraryLoaded = false

    internal fun launch(
        context: Context,
        arguments: Array<String>,
        diagnose: Boolean = false,
        renderer: String? = null,
    ) {
        val launcherSettings = LauncherSettings(context)
        val preferences = launcherSettings.read()
        // Keep the renderer paired with the library SDL already loaded for this launch.
        if (renderer != null) preferences.put("rendererPlugin", renderer)
        val strings = launcherSettings.localizedContext(preferences)
        AndroidBridge.setStartupStatus(
            strings.getString(R.string.launch_ready),
            strings.getString(R.string.launch_prepare),
            26,
        )
        val runtime = AssetBootstrap.requireInstalledRuntime(context, preferences.optString("dotnetRuntime"))
        var lastProgress = ""
        val prepared = AssetBootstrap.prepare(context, arguments, runtime) { stage, current, total ->
            val pct = if (total > 0) (current.toLong() * 100 / total).toInt().coerceIn(0, 100) else 0
            val detail = if (stage == "assets") strings.getString(R.string.launch_pe_warm, pct)
                else strings.getString(R.string.launch_pe_read)
            if (detail != lastProgress) {
                AndroidBridge.setStartupStatus(strings.getString(R.string.launch_ready), detail, 26 + pct / 20)
                lastProgress = detail
            }
            true
        }
        val controlTextureSource = GameStorage(context).instances().initializeControlTextureSource(prepared.terrariaSource)
        preferences.put("controlTextureSource", controlTextureSource)
        setEnvironment("TML_NATIVE_WORLD_SAVE", "1")
        loadAndroidCryptoProvider(prepared.runtimeRoot, runtime)
        AndroidBridge.setStartupStatus(
            strings.getString(R.string.launch_ready),
            strings.getString(R.string.launch_prepare),
            31,
        )
        setEnvironment("DOTNET_ROOT", prepared.runtimeRoot)
        setEnvironment("HOME", prepared.userDataDirectory)
        setEnvironment("XDG_DATA_HOME", prepared.userDataDirectory)
        setEnvironment("XDG_CONFIG_HOME", prepared.userDataDirectory)
        setEnvironment("XDG_CACHE_HOME", context.cacheDir.absolutePath)
        setEnvironment("TMPDIR", context.cacheDir.absolutePath)
        // Android game launches do not require the debugger/profiler IPC endpoint.
        setEnvironment("DOTNET_EnableDiagnostics", "0")
        if (BuildConfig.DEBUG) {
            setEnvironment("DOTNET_HOST_TRACE", "1")
            setEnvironment("COREHOST_TRACE", "1")
        }
        setEnvironment("TML_ANDROID", "1")
        setEnvironment("TML_LAUNCHER_VERSION", "${BuildConfig.VERSION_NAME}:${BuildConfig.VERSION_CODE}")
        val metrics = context.resources.displayMetrics
        val landscapeHeight = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
        val verticalDpi = if (metrics.heightPixels <= metrics.widthPixels) metrics.ydpi else metrics.xdpi
        val dpi = verticalDpi.takeIf { it.isFinite() && it > 0 } ?: metrics.densityDpi.toFloat()
        setEnvironment("TML_SCREEN_HEIGHT_CM", (landscapeHeight * 2.54f / dpi).toString())
        val displayRefreshHz = runCatching {
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            val rate = display?.refreshRate ?: 0f
            if (rate.isFinite() && rate >= 30f && rate <= 240f) rate.roundToInt() else 60
        }.getOrDefault(60)
        setEnvironment("TML_DISPLAY_REFRESH_HZ", displayRefreshHz.toString())
        setEnvironment("TML_SERVER_HOST", prepared.assemblyPath)
        setEnvironment("TML_SERVER_CRYPTO", File(prepared.runtimeRoot, runtime.cryptoLibrary).absolutePath)
        val patchRepository = PatchRepository(context)
        val builtinOptions = patchRepository.builtinOptions()
        setEnvironment("TML_BUILTIN_PATCH_SETTINGS", builtinOptions.toString())
        setEnvironment("TML_LOG_PLATFORM_CONFIG", if (builtinOptions.optJSONObject("mobile-base")?.optBoolean("logPlatform", true) == false) "0" else "1")
        setEnvironment("TML_EXTERNAL_PATCH_PLAN", patchRepository.codePlan(prepared.tmlVersion))
        setEnvironment("TML_DISABLED_GAMEPLAY_SYSTEMS", patchRepository.disabledGameplaySystems().joinToString(","))
        val deviceMemInfo = ActivityManager.MemoryInfo()
        runCatching { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(deviceMemInfo) }
        val totalRamMiB = deviceMemInfo.totalMem.coerceAtLeast(0L) / (1024L * 1024L)
        val socModel = EngineEffectsConfig.currentSocName()
        setEnvironment("TML_GPU_SOC", socModel)
        val recommendedTier = EngineEffectsConfig.recommendTier(
            soc = socModel,
            gpu = EngineEffectsConfig.readCachedGpuRenderer(context),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            totalRamMiB = totalRamMiB,
            is64Bit = android.os.Process.is64Bit(),
        )
        setEnvironment("TML_PERF_RECOMMENDED_TIER", recommendedTier)
        val enabledBuiltinPatches = patchRepository.enabledBuiltinIds()
        if ("mobile-perf" in enabledBuiltinPatches) {
            EngineEffectsConfig.ensureDefaultOnLaunch(File(prepared.userDataDirectory), recommendedTier)
        }
        setEnvironment("TML_MOBILE_PATCHES", enabledBuiltinPatches.joinToString(","))
        setEnvironment("TML_GAME_FRAME_RATE_CAP", preferences.getInt("gameFrameRateCap").toString())
        setEnvironment("TML_ANDROID_GAME_ROOT", prepared.workingDirectory)
        setEnvironment("TML_MOD_DEVELOPMENT_REFS", ModDevelopmentPack(context.filesDir).references.absolutePath)
        setEnvironment("TML_TMODLOADER_ASSEMBLY", prepared.tmlAssembly)
        setEnvironment("TML_ANDROID_CONTENT", prepared.contentDirectory)
        if (prepared.textureCacheDirectory != null) setEnvironment("TML_PE_TEXTURE_CACHE", prepared.textureCacheDirectory)
        else Os.unsetenv("TML_PE_TEXTURE_CACHE")
        setEnvironment("TML_ANDROID_TERRARIA_ROOT", prepared.terrariaDirectory)
        val settingsStylePath = when (prepared.terrariaSource.name) {
            "STEAM", "GOG" -> File(prepared.userDataDirectory, "mobile-settings-style.txt").absolutePath
            else -> ""
        }
        setEnvironment("TML_DESKTOP_SETTINGS_STYLE_PATH", settingsStylePath)
        val peRoot = prepared.layoutArtDirectory.takeIf { it.isNotEmpty() }?.let(::File)
        val peArt = try {
            peRoot?.let { PeInterfaceArt.resolve(context, it) }.orEmpty()
        } catch (error: Exception) {
            // An optional, broken PE import must not break a PC session.
            if (controlTextureSource == "pe") throw error
            Log.w(TAG, "PE interface assets unavailable", error)
            emptyMap()
        }
        setEnvironment("TML_PE_UI_ART", org.json.JSONObject(peArt.mapValues { it.value.absolutePath }).toString())
        setEnvironment("TML_CONTROL_TEXTURE_SOURCE", controlTextureSource)
        setEnvironment("TML_CONTROL_TEXTURE_SOURCE_PATH", GameInstances.controlTextureSourceFile(File(prepared.userDataDirectory)).absolutePath)
        setEnvironment("TML_DRAWN_CONTROL_ART", TouchDrawings.load(context).prepareGame(context).absolutePath)
        // Prepare each optional theme independently for live in-game switching.
        fun prepareTheme(source: String) = try {
            TouchDrawings.forSource(context, source).prepareGame(context).absolutePath
        } catch (error: Exception) {
            if (controlTextureSource == source) throw error
            Log.w(TAG, "$source interface assets unavailable", error)
            ""
        }
        setEnvironment("TML_CALAMITY_CONTROL_ART", prepareTheme("calamity"))
        setEnvironment("TML_FARGO_CONTROL_ART", prepareTheme("fargo"))
        setEnvironment("TML_ANDROID_CACHE", context.cacheDir.absolutePath)
        val performanceProfile = preferences.optString("performanceProfile")
            .takeIf { it in LauncherSettings.PERFORMANCE_PROFILES }
            ?: if (preferences.optString("cpuScheduling") == "performance") "high" else "balanced"
        val effectiveNativeProfile = PerfCustomConfig.resolveEffectiveNativeProfile(preferences, performanceProfile)
        val effectiveCpuProfile = PerfCustomConfig.effectiveCpu(preferences, performanceProfile)
        val effectiveThermalProfile = PerfCustomConfig.effectiveThermal(preferences, performanceProfile)
        val effectiveGcProfile = PerfCustomConfig.effectiveGc(preferences, performanceProfile)
        val cpuScheduling = PerfCustomConfig.resolveEffectiveCpuScheduling(preferences, performanceProfile)
        val adpfEnabled = PerfCustomConfig.resolveEffectiveAdpfEnabled(
            preferences,
            performanceProfile,
            preferences.optBoolean("adpfEnabled", true),
        )
        val frameRateCap = preferences.getInt("gameFrameRateCap")
        val swappyEnabled = preferences.optBoolean("swappyEnabled", true)
        val expectedRefreshHz = resolveExpectedRefreshRateHz(
            context = context,
            frameCap = frameRateCap,
            highRefreshRate = preferences.optBoolean("highRefreshRate", true),
        )
        val effectiveSwappyEnabled = shouldEnableSwappyForCap(
            swappyRequested = swappyEnabled,
            frameCap = frameRateCap,
            expectedRefreshHz = expectedRefreshHz,
        )
        if (swappyEnabled && !effectiveSwappyEnabled && frameRateCap > 0) {
            Log.i(TAG, "Auto-bypassing Swappy for non-divisor frame cap ${frameRateCap} FPS on ${expectedRefreshHz} Hz display (using RTSS pacer)")
        }
        val extremePerf = PerfCustomConfig.isExtremePerformance(preferences, performanceProfile)
        setEnvironment("TML_PERFORMANCE_PROFILE", effectiveNativeProfile)
        // Keep CPU scheduling independent from ADPF in custom performance mode.
        setEnvironment("TML_CPU_PROFILE", effectiveCpuProfile)
        setEnvironment("TML_CPU_SCHEDULING", cpuScheduling)
        setEnvironment("TML_GAME_CORES", preferences.optString("gameCores", "profile"))
        setEnvironment("TML_STEADY_CORES", if (preferences.optBoolean("steadyCores") && !extremePerf) "1" else "0")
        setEnvironment("TML_GPU_HIGH_CLOCK", if (preferences.optBoolean("gpuHighClock") || extremePerf) "1" else "0")
        setEnvironment("TML_PERF_ADPF", if (adpfEnabled) "1" else "0")
        setEnvironment("TML_PERF_SWAPPY", if (effectiveSwappyEnabled) "1" else "0")
        setEnvironment("TML_PERF_SWAPPY_VK", "1")
        val fasterModLoading = preferences.optBoolean("modLoadFastPath", true)
        setEnvironment("TML_FAST_MOD_LOAD", "0")
        setEnvironment("TML_PERF_MOD_LOAD", if (fasterModLoading) "1" else "0")
        AndroidBridge.setPerformanceProfile(effectiveNativeProfile)
        AndroidBridge.setThermalProfile(effectiveThermalProfile)
        AndroidBridge.setAdpfEnabled(adpfEnabled)
        val managedMemoryMode = preferences.optString("managedMemoryMode", "default")
        val gcConserveMemory = when (managedMemoryMode) {
            "balanced" -> "5"
            "aggressive" -> "7"
            else -> if (effectiveGcProfile == "power-saving") "3" else "0"
        }
        setEnvironment("DOTNET_GCConserveMemory", gcConserveMemory)
        // CoreCLR parses this setting as a hexadecimal byte count before creating managed threads.
        // Keep the SDL main thread at 8 MiB (GameActivity.getMainThreadStackSize), while sizing
        // worker/pool managed threads conservatively to save virtual address space and RAM.
        val managedThreadStackBytes = if (android.os.Process.is64Bit()) 2L * 1024 * 1024 else 1L * 1024 * 1024
        setEnvironment("DOTNET_Thread_DefaultStackSize", managedThreadStackBytes.toString(16))
        // Disable DATAS heap shrinking so modded allocation bursts don't thrash GC.
        setEnvironment("DOTNET_GCDynamicAdaptationMode", "0")
        setEnvironment("DOTNET_gcServer", "0")
        setEnvironment("DOTNET_gcConcurrent", "1")
        val managedHeapLimitMiB = preferences.optInt("managedHeapLimitMiB", 0)
        configureManagedGcLimits(context, gcConserveMemory, effectiveGcProfile, managedHeapLimitMiB)
        // Recompiling a hooked method on ARMv7 can leave its Thumb entry invalid.
        val tiering = if (android.os.Process.is64Bit()) "1" else "0"
        setEnvironment("DOTNET_TieredCompilation", tiering)
        // Keep QuickJitForLoops disabled so one-shot mod-load loops and hot combat loops
        // compile straight to optimized Tier 1 (PrepareMethod ignores QuickJit anyway).
        setEnvironment("DOTNET_TC_QuickJitForLoops", "0")
        setEnvironment("DOTNET_TieredPGO", tiering)
        val hyperOs = isHyperOs()
        // TML_VULKAN_MAILBOX only affects FNA3D_PRESENTINTERVAL_IMMEDIATE fallback so runtime Swappy
        // auto-bypass on non-divisor displays still gets tear-free MAILBOX instead of blocking FIFO.
        val useVulkanMailbox = true
        val forceVulkanMailboxVsync = shouldForceVulkanMailboxVsync(
            frameRateCap = frameRateCap,
            swappyEnabled = effectiveSwappyEnabled,
            hyperOs = hyperOs,
            customVulkanDriver = false,
        )
        setEnvironment("TML_HYPEROS_VULKAN_MAILBOX", if (hyperOs) "1" else "0")
        setEnvironment("TML_VULKAN_MAILBOX", if (useVulkanMailbox) "1" else "0")
        setEnvironment("FNA3D_VULKAN_FORCE_MAILBOX_VSYNC", if (forceVulkanMailboxVsync) "1" else "0")
        if (useVulkanMailbox || forceVulkanMailboxVsync) {
            Log.i(TAG, "Vulkan MAILBOX enabled (frameRateCap=$frameRateCap, swappy=$effectiveSwappyEnabled, vsyncMailbox=$forceVulkanMailboxVsync, hyperOs=$hyperOs, model=${Build.MODEL}, SDK=${Build.VERSION.SDK_INT})")
        }
        setEnvironment("TML_RENDER_RESOLUTION_PATH", GameInstances.renderResolutionFile(File(prepared.userDataDirectory)).absolutePath)
        val renderResolution = preferences.optInt("renderResolutionPercent", 100)
            .coerceIn(LauncherSettings.MIN_RENDER_RESOLUTION_PERCENT, LauncherSettings.MAX_RENDER_RESOLUTION_PERCENT)
        val customWidth = preferences.optInt("customResolutionWidth", 0)
        val customHeight = preferences.optInt("customResolutionHeight", 0)
        val useCustomResolution =
            preferences.optBoolean("customResolutionEnabled") &&
                customWidth in LauncherSettings.MIN_CUSTOM_RESOLUTION_WIDTH..LauncherSettings.MAX_CUSTOM_RESOLUTION_WIDTH &&
                customHeight in LauncherSettings.MIN_CUSTOM_RESOLUTION_HEIGHT..LauncherSettings.MAX_CUSTOM_RESOLUTION_HEIGHT &&
                customWidth >= customHeight
        val fixed1080p = !useCustomResolution && preferences.optBoolean("fixed1080p")
        val keepAspectRatio = preferences.optBoolean("keepAspectRatio", false)
        val decoupledWorldScale = preferences.optBoolean("decoupledWorldScale", false)
        val dynamicResolutionScale = preferences.optBoolean("dynamicResolutionScale", false)
        // Only consulted while Decoupled World Scale is on: it becomes the BackBuffer percentage so
        // the UI/menu layer can render below native while the world target keeps its own size.
        val uiResolution = preferences.optInt("uiResolutionPercent", 100)
            .coerceIn(LauncherSettings.MIN_UI_RESOLUTION_PERCENT, LauncherSettings.MAX_UI_RESOLUTION_PERCENT)
        setEnvironment("TML_RENDER_RESOLUTION_PERCENT", renderResolution.toString())
        setEnvironment("TML_FIXED_2400_1080", if (fixed1080p) "1" else "0")
        setEnvironment("TML_CUSTOM_RESOLUTION_WIDTH", if (useCustomResolution) customWidth.toString() else "0")
        setEnvironment("TML_CUSTOM_RESOLUTION_HEIGHT", if (useCustomResolution) customHeight.toString() else "0")
        setEnvironment("TML_DECOUPLED_WORLD_SCALE", if (decoupledWorldScale) "1" else "0")
        setEnvironment("TML_DYNAMIC_RES_SCALE", if (dynamicResolutionScale) "1" else "0")
        setEnvironment("TML_UI_RESOLUTION_PERCENT", uiResolution.toString())
        val requestedUpscaleFilter = when (preferences.optString("worldUpscaleFilter", "smooth").lowercase()) {
            "crisp", "cas" -> preferences.optString("worldUpscaleFilter").lowercase()
            else -> "smooth"
        }
        Log.i(
            TAG,
            "Render resolution config: ${
                when {
                    useCustomResolution -> "custom(${customWidth}x${customHeight})"
                    fixed1080p -> "fixed(2400x1080)"
                    renderResolution < 100 -> "scale(${renderResolution}%)"
                    else -> "native(100%)"
                }
            }${if (keepAspectRatio && !decoupledWorldScale) " [keepAspect]" else ""}",
        )
        // The game's FNA.dll calls the SDL2 ABI provided by sdl2-compat on SDL3.
        setEnvironment("FNA_PLATFORM_BACKEND", "SDL2")
        setEnvironment("FNA3D_OPENGL_FORCE_ES3", "1")
        setEnvironment("FNA3D_FORCE_DRIVER", "OpenGL")
        setEnvironment("FNA3D_MOJOSHADER_PROFILE", "glsles3")
        // A renderer can fall back to GLES after selection. The driver checks ES3 support.
        setEnvironment("TML_RENDER_DIAGNOSTICS", if (diagnose) "1" else "0")
        val supportsAstc = applyRendererSelection(context, preferences, effectiveNativeProfile, diagnose)
        val worldUpscaleFilter = if (requestedUpscaleFilter == "cas" && !supportsAstc) "smooth" else requestedUpscaleFilter
        val backbufferCasEnabled = shouldEnableBackbufferCas(
            worldUpscaleFilter = worldUpscaleFilter,
            decoupledWorldScale = decoupledWorldScale,
            uiResolutionPercent = uiResolution,
            renderResolutionPercent = renderResolution,
            useCustomResolution = useCustomResolution,
            fixed1080p = fixed1080p,
        )
        setEnvironment("TML_WORLD_UPSCALE_FILTER", worldUpscaleFilter)
        setEnvironment("FNA3D_BACKBUFFER_SCALE_NEAREST", if (worldUpscaleFilter == "crisp") "1" else "0")
        setEnvironment("FNA3D_BACKBUFFER_CAS", if (backbufferCasEnabled) "1" else "0")
        val isVulkanDirect = preferences.optString("rendererPlugin", "native") == RendererSelection.VULKAN
        setEnvironment(
            "FNA3D_SHADER_LOW_PRECISION",
            if (supportsAstc && !isVulkanDirect && preferences.optBoolean("shaderLowPrecision", false)) "1" else "0",
        )
        val glesDiscardTargets = supportsAstc && preferences.optBoolean("glesDiscardTargets", true)
        setEnvironment("TML_GLES_DISCARD_TARGETS", if (glesDiscardTargets) "1" else "0")
        setEnvironment("TML_GLES_DISCARD_DEPTH", if (supportsAstc) "1" else "0")
        val astcResolution = resolveTextureMemorySaving(
            preferences = preferences,
            supportsAstc = supportsAstc,
            recommendedTier = recommendedTier,
            totalRamMiB = totalRamMiB,
            is64Bit = android.os.Process.is64Bit(),
        )
        val textureMemorySaving = astcResolution.enabled
        if (astcResolution.autoEnabled) {
            Log.i(TAG, "Auto-enabled ASTC texture memory saving (tier=$recommendedTier, ram=${totalRamMiB}MiB, 64bit=${android.os.Process.is64Bit()})")
        }
        setEnvironment("TML_TEXTURE_MEMORY_SAVING", if (textureMemorySaving) "1" else "0")
        setEnvironment("TML_ASTC_ORIGINALS_ON_DISK", if (textureMemorySaving && preferences.optBoolean("textureOriginalsOnDisk", true)) "1" else "0")
        if (textureMemorySaving) {
            val textureCache = File(context.cacheDir, "astc-6x6-v1")
            if (textureCache.isDirectory || textureCache.mkdirs()) {
                cleanOrphanAstcFiles(textureCache)
                setEnvironment("TML_ASTC_CACHE", textureCache.absolutePath)
            } else {
                setEnvironment("TML_ASTC_CACHE", "")
            }
        }
        // SDL3 fingers feed one gesture-aware mouse. Automatic synthesis would
        // also click under the sticks and convert a physical mouse into a finger.
        setEnvironment("SDL_TOUCH_MOUSE_EVENTS", "0")
        setEnvironment("SDL_MOUSE_TOUCH_EVENTS", "0")
        setEnvironment("SDL_AUDIODRIVER", resolveAudioDriver(preferences.optString("audioDriver", "auto"), Build.VERSION.SDK_INT))
        setEnvironment("SDL_AUDIO_DEVICE_STREAM_ROLE", "game")
        setEnvironment("TML_ANDROID_SDK_INT", Build.VERSION.SDK_INT.toString())
        setEnvironment("TML_MODLOAD_UI_SYNC", "1")
        setEnvironment("TML_MUTE_LOADING_MUSIC", if (preferences.optBoolean("loadingMuteGameMusic", true)) "1" else "0")

        check(NativeCoreClr.nativeChdir(prepared.workingDirectory) == 0) {
            "runtime: failed to change working directory to ${prepared.workingDirectory}"
        }

        Log.i(TAG, "Launching ${prepared.assemblyPath} with CoreCLR root ${prepared.runtimeRoot}")
        AndroidBridge.setStartupStatus(
            strings.getString(R.string.launch_entering),
            strings.getString(R.string.launch_waiting_frame),
            33,
        )
        val result =
            NativeCoreClr.nativeLaunch(
                prepared.assemblyPath,
                prepared.arguments,
                prepared.runtimeRoot,
            )
        if (result != 0) {
            val detail = NativeCoreClr.nativeLastError().ifBlank { strings.getString(R.string.runtime_no_diagnostic) }
            if (runtime.needsNet11(result)) {
                Log.e(TAG, "Game CoreCLR initialization failed: $detail")
                error(strings.getString(R.string.runtime_switch_game))
            }
            error(strings.getString(R.string.runtime_coreclr_failure, result, detail))
        }
    }

    internal fun resolveAudioDriver(preference: String?, sdkInt: Int): String = when (preference) {
        "openslES" -> "openslES"
        "aaudio" -> if (sdkInt >= 27) "aaudio" else "openslES"
        else -> if (sdkInt >= 27) "aaudio" else "openslES"
    }

    internal fun shouldEnableBackbufferCas(
        worldUpscaleFilter: String,
        decoupledWorldScale: Boolean,
        uiResolutionPercent: Int,
        renderResolutionPercent: Int,
        useCustomResolution: Boolean,
        fixed1080p: Boolean,
    ): Boolean {
        if (worldUpscaleFilter != "cas") return false
        return if (decoupledWorldScale) {
            uiResolutionPercent < 100
        } else {
            useCustomResolution || fixed1080p || renderResolutionPercent < 100
        }
    }

    internal fun cleanOrphanAstcFiles(cacheDir: File): Int {
        val orphans = cacheDir.listFiles { file ->
            file.isFile && (file.name.endsWith(".ta4") || file.name.endsWith(".ta8"))
        } ?: return 0
        var removed = 0
        for (file in orphans) {
            if (runCatching { file.delete() }.getOrDefault(false)) removed++
        }
        return removed
    }

    internal data class TextureMemorySavingResolution(
        val enabled: Boolean,
        val autoEnabled: Boolean,
    )

    internal fun resolveTextureMemorySaving(
        preferences: org.json.JSONObject,
        supportsAstc: Boolean,
        recommendedTier: String,
        totalRamMiB: Long,
        is64Bit: Boolean,
    ): TextureMemorySavingResolution {
        val explicit = if (preferences.has("textureMemorySaving")) {
            preferences.optBoolean("textureMemorySaving", false)
        } else {
            null
        }
        return resolveTextureMemorySaving(explicit, supportsAstc, recommendedTier, totalRamMiB, is64Bit)
    }

    internal fun resolveTextureMemorySaving(
        explicitPreference: Boolean?,
        supportsAstc: Boolean,
        recommendedTier: String,
        totalRamMiB: Long,
        is64Bit: Boolean,
    ): TextureMemorySavingResolution {
        if (!supportsAstc) return TextureMemorySavingResolution(enabled = false, autoEnabled = false)
        if (explicitPreference != null) {
            return TextureMemorySavingResolution(
                enabled = explicitPreference,
                autoEnabled = false,
            )
        }
        // Narrow auto-ASTC to <= 6 GiB (plus low-tier / 32-bit) so 8 GB phones avoid
        // synchronous mid-gameplay ASTC stalls while 3-6 GB devices stay protected.
        val auto = recommendedTier == "low" || totalRamMiB in 1L..6144L || !is64Bit
        return TextureMemorySavingResolution(enabled = auto, autoEnabled = auto)
    }

    internal fun autoManagedHeapLimitMiB(totalMemBytes: Long, availMemBytes: Long = 0L): Int {
        if (totalMemBytes <= 0L) return 0
        val mib = 1024L * 1024L
        val gib = 1024L * mib
        // Marketed 4 GB / 6 GB phones report ~3.5-3.85 GiB / ~5.4-5.85 GiB in MemTotal.
        // Size from totalMem (like v0.1.17) instead of transient availMem, which excludes cached
        // background apps that Android reclaims on demand and otherwise halves the GC heap cap.
        // Keep <= 4 GiB devices capped at 1024-1280 MiB so Android LMKD has headroom.
        val fourGbClass = 3328L * mib
        val fourGbCeiling = 4096L * mib
        val totalCapMiB = when {
            totalMemBytes > fourGbCeiling ->
                (minOf(totalMemBytes * 60L / 100L, totalMemBytes - 2L * gib, 12L * gib).coerceAtLeast(1536L * mib) / mib).toInt()
            totalMemBytes >= fourGbClass ->
                (minOf(totalMemBytes - 2304L * mib, 1280L * mib).coerceAtLeast(1024L * mib) / mib).toInt()
            else ->
                (minOf(totalMemBytes * 40L / 100L, 1024L * mib).coerceAtLeast(512L * mib) / mib).toInt()
        }
        val capped = totalCapMiB.coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxManagedHeapLimitMiB(totalMemBytes))
        return ((capped / 256) * 256).coerceAtLeast(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB)
    }

    internal fun resolveGcGen0SizeHex(
        totalMemBytes: Long,
        gcConserveMemory: String,
        performanceProfile: String,
    ): String? {
        if (totalMemBytes <= 0L) return null
        val mib = 1024L * 1024L
        val fourGbClass = 3328L * mib
        val sixGbClass = 5120L * mib
        val tenGbClass = 9216L * mib
        return when (gcConserveMemory) {
            "0" -> when (performanceProfile) {
                "ultra" -> when {
                    totalMemBytes >= tenGbClass -> "2000000"  // 32 MiB Gen0 floor on 12-16 GB devices
                    totalMemBytes >= sixGbClass -> "1400000"  // 20 MiB Gen0 floor
                    totalMemBytes >= fourGbClass -> "a00000"  // 10 MiB Gen0 floor
                    else -> "400000"
                }
                "max" -> when {
                    totalMemBytes >= tenGbClass -> "1800000"  // 24 MiB Gen0 floor on 12-16 GB devices
                    totalMemBytes >= sixGbClass -> "1000000"  // 16 MiB Gen0 floor
                    totalMemBytes >= fourGbClass -> "800000"  // 8 MiB Gen0 floor
                    else -> "400000"                          // 4 MiB Gen0 floor on < 3.3 GB devices
                }
                "high" -> when {
                    totalMemBytes >= tenGbClass -> "1400000"  // 20 MiB Gen0 floor on 12-16 GB devices
                    totalMemBytes >= sixGbClass -> "c00000"   // 12 MiB Gen0 floor
                    totalMemBytes >= fourGbClass -> "600000"  // 6 MiB Gen0 floor
                    else -> "400000"                          // 4 MiB Gen0 floor on < 3.3 GB devices
                }
                else -> when {
                    totalMemBytes >= tenGbClass -> "c00000"   // 12 MiB Gen0 floor on 12-16 GB devices
                    totalMemBytes >= sixGbClass -> "800000"   // 8 MiB Gen0 floor
                    else -> "400000"                          // 4 MiB Gen0 floor on <= 4 GB devices
                }
            }
            "7" -> when {
                totalMemBytes >= sixGbClass -> "400000"  // 4 MiB Gen0 floor on >= 6 GB devices (prevents Gen0->Gen1 promotion storm in aggressive mode)
                else -> "200000"                         // 2 MiB Gen0 floor on <= 4 GB devices
            }
            else -> when {
                totalMemBytes >= sixGbClass -> "400000"  // 4 MiB Gen0 floor (balanced / power-saving)
                else -> "200000"                         // 2 MiB Gen0 floor on <= 4 GB devices
            }
        }
    }

    internal fun safeMaxManagedHeapLimitMiB(totalMemBytes: Long): Int {
        if (totalMemBytes <= 0L) return LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB
        val totalMiB = (totalMemBytes / (1024L * 1024L)).toInt()
        return minOf(
            totalMiB - 1024,
            totalMiB * 80 / 100,
            LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB,
        ).coerceAtLeast(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB)
    }

    // Android's Linux page-cache/zram accounting makes CoreCLR read ~95% system memory pressure
    // even with gigabytes available, shrinking Gen0 to ~500 KB and forcing panic Gen2 GCs.
    private fun configureManagedGcLimits(
        context: Context,
        gcConserveMemory: String,
        gcProfile: String,
        requestedHeapLimitMiB: Int,
    ) {
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val totalMem = memInfo.totalMem
        if (totalMem <= 0L) return

        val mib = 1024L * 1024L
        val autoMiB = autoManagedHeapLimitMiB(totalMem, memInfo.availMem)
        val safeMaxMiB = safeMaxManagedHeapLimitMiB(totalMem)
        val effectiveMiB = if (requestedHeapLimitMiB > 0) {
            requestedHeapLimitMiB.coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxMiB)
        } else {
            autoMiB
        }
        val hardLimitSource = if (requestedHeapLimitMiB > 0) "custom(${effectiveMiB}MiB)" else "auto(${effectiveMiB}MiB)"
        val hardLimitBytes = effectiveMiB.toLong() * mib
        // CoreCLR does not support an explicit GC heap hard limit in a 32-bit process.
        val hardLimit = if (android.os.Process.is64Bit()) {
            val hex = hardLimitBytes.toString(16)
            setEnvironment("DOTNET_GCHeapHardLimit", hex)
            "0x$hex"
        } else "default"

        // Android's Linux page-cache/zram reporting makes CoreCLR read ~95% system memory pressure
        // even with gigabytes available, shrinking Gen0 to ~256-512 KiB and triggering 300-550 Gen0
        // GCs/sec. Always configure a mode-appropriate high-memory threshold and Gen0 floor so
        // balanced/aggressive/power-saving modes conserve memory without Gen0 thrashing.
        val highMemHex = when (gcConserveMemory) {
            "0" -> if (gcProfile == "ultra") "63" else "62" // 0x63 = 99% (ultra), 0x62 = 98%
            "7" -> "5a"  // 0x5a = 90%
            else -> "5f" // 0x5f = 95% (power-saving / balanced)
        }
        setEnvironment("DOTNET_GCHighMemPercent", highMemHex)

        val gen0 = resolveGcGen0SizeHex(totalMem, gcConserveMemory, gcProfile)
        val gen0Hex = if (gen0 != null) {
            setEnvironment("DOTNET_GCgen0size", gen0)
            gen0
        } else {
            "default"
        }
        Log.i(TAG, "CoreCLR GC limits: profile=$gcProfile conserve=$gcConserveMemory hardLimit=$hardLimit ($hardLimitSource) highMemPct=$highMemHex gen0Size=$gen0Hex")
    }

    internal fun loadAndroidCryptoProvider(runtimeRoot: String, runtime: DotnetRuntime) {
        synchronized(cryptoLoadLock) {
            if (cryptoLibraryLoaded) return

            val library = File(runtimeRoot, runtime.cryptoLibrary)
            check(library.isFile) { "Android crypto provider is missing: ${library.absolutePath}" }
            // Runtime archives extracted by older releases may still have writable libraries.
            Os.chmod(library.absolutePath, AssetBootstrap.cryptoLibraryMode)
            System.load(library.absolutePath)
            cryptoLibraryLoaded = true
            Log.i(TAG, "Loaded Android crypto provider")
        }
    }

    private fun setEnvironment(name: String, value: String) {
        check(NativeCoreClr.nativeSetEnv(name, value) == 0) { "runtime: failed to set $name" }
    }

    private fun unsetEnvironment(name: String) {
        runCatching { Os.unsetenv(name) }
    }

    private fun clearTurnipEnvironment() {
        for (name in listOf(
            "MESA_SHADER_CACHE_DIR",
            "MESA_SHADER_CACHE_DISABLE",
            "MESA_SHADER_CACHE_MAX_SIZE",
            "MESA_DISK_CACHE_SINGLE_FILE",
            "MESA_DISK_CACHE_DATABASE",
            "TU_DEBUG",
            "FD_DEV_FEATURES",
        )) {
            unsetEnvironment(name)
        }
    }

    private fun clearPluginFallbackEnvironment() {
        clearTurnipEnvironment()
        for (name in listOf(
            "DXVK_DXGI_PATH",
            "DXVK_D3D11_PATH",
            "DXVK_STATE_CACHE_PATH",
            "DXVK_CONFIG",
            "DXVK_LOG_LEVEL",
            "DXVK_LOG_PATH",
            "TML_VULKAN_GLES_FALLBACK",
            "TML_VULKAN_DRIVER_ID",
            "FNA3D_VULKAN_FORCE_MAILBOX_VSYNC",
            "TML_EGL_BLOB_CACHE_DIR",
            "SDL_GPU_DRIVER",
            "SDL_VIDEO_GL_DRIVER",
            "LD_PRELOAD",
            "FNA3D_OPENGL_DRIVER",
            "FNA3D_OPENGL_LIBRARY",
            "FNA3D_OPENGL_FORCE_CORE_PROFILE",
            "FNA3D_OPENGL_USE_MAP_BUFFER_RANGE",
            "RALCORE_NATIVEDIR",
            "LIBGL_ES",
            "LIBGL_NOERROR",
            "LIBGL_PSA_FOLDER",
            "MOBILEGL_BACKEND_TYPE",
            "MG_DIR_PATH",
        )) {
            unsetEnvironment(name)
        }
    }

    internal fun selectPreferredRefreshRate(rates: List<Float>, frameCap: Int): Float? {
        if (rates.isEmpty()) return null
        if (frameCap <= 0) return rates.maxOrNull()
        val targetHz = frameCap.toFloat()
        val exact = rates.filter { kotlin.math.abs(it - targetHz) <= 1.5f }
            .minByOrNull { kotlin.math.abs(it - targetHz) }
        val harmonic = rates.filter {
            val ratio = it / targetHz
            ratio >= 1.9f && kotlin.math.abs(ratio - ratio.roundToInt()) <= 0.05f
        }.minByOrNull { it }
        return if (frameCap == 60) {
            harmonic ?: exact ?: rates.maxOrNull()
        } else {
            exact ?: harmonic ?: rates.maxOrNull()
        }
    }

    internal fun isCleanSwappyDivisor(frameCap: Int, refreshRateHz: Float): Boolean {
        if (frameCap <= 0 || refreshRateHz < 24f || refreshRateHz > 360f) return false
        val desiredNs = (1_000_000_000L + frameCap / 2L) / frameCap.toLong()
        val refreshNs = kotlin.math.round(1_000_000_000.0 / refreshRateHz.toDouble()).toLong()
        if (refreshNs <= 0L) return false
        val mult = ((desiredNs + refreshNs / 2L) / refreshNs).coerceAtLeast(1L)
        val candidateNs = mult * refreshNs
        return kotlin.math.abs(candidateNs - desiredNs) * 20L <= desiredNs
    }

    internal fun shouldEnableSwappyForCap(
        swappyRequested: Boolean,
        frameCap: Int,
        expectedRefreshHz: Float,
    ): Boolean {
        if (!swappyRequested || frameCap <= 0) return false
        if (expectedRefreshHz < 24f || expectedRefreshHz > 360f) return true
        return isCleanSwappyDivisor(frameCap, expectedRefreshHz)
    }

    private fun resolveExpectedRefreshRateHz(
        context: Context,
        frameCap: Int,
        highRefreshRate: Boolean,
    ): Float = runCatching {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return@runCatching 0f
        if (!highRefreshRate) return@runCatching display.refreshRate
        val current = display.mode
        val sameResRates = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .map { it.refreshRate }
        selectPreferredRefreshRate(sameResRates, frameCap) ?: display.refreshRate
    }.getOrDefault(0f)

    internal fun shouldForceVulkanMailboxVsync(
        frameRateCap: Int,
        swappyEnabled: Boolean,
        hyperOs: Boolean,
        customVulkanDriver: Boolean,
    ): Boolean = frameRateCap == 0 || hyperOs || !swappyEnabled || customVulkanDriver

    private val xiaomiBrands = setOf("xiaomi", "redmi", "poco")
    private fun isXiaomi() = Build.MANUFACTURER.trim().lowercase() in xiaomiBrands ||
        Build.BRAND.trim().lowercase() in xiaomiBrands

    internal fun isHyperOs(): Boolean {
        if (!isXiaomi()) return false
        if (readSystemProperty("ro.mi.os.version.name").isNotEmpty()) return true
        if (readSystemProperty("ro.mi.os.version.code").isNotEmpty()) return true
        return Build.VERSION.INCREMENTAL.startsWith("OS", ignoreCase = true) ||
            Build.DISPLAY.contains("OS1.", ignoreCase = true) ||
            Build.DISPLAY.contains("OS2.", ignoreCase = true) ||
            Build.DISPLAY.contains("OS3.", ignoreCase = true)
    }

    private fun readSystemProperty(key: String): String = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String)?.trim().orEmpty()
    }.getOrDefault("")

    internal fun componentFailure(
        context: Context,
        runtime: DotnetRuntime,
        code: Int,
        fallback: (String) -> String,
    ): String {
        val detail = NativeCoreClr.nativeLastError()
        if (!runtime.needsNet11(code)) return fallback(detail)
        Log.e(TAG, "Component CoreCLR initialization failed: $detail")
        return LauncherSettings(context).localizedContext().getString(R.string.runtime_switch_component)
    }

    private fun configureTurnipEnvironment(context: Context, driverId: String) {
        val safeId = driverId.ifBlank { "turnip" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val shaderCache = File(File(context.cacheDir, "turnip-shader-cache"), safeId)
        if (shaderCache.isDirectory || shaderCache.mkdirs()) {
            setEnvironment("MESA_SHADER_CACHE_DIR", shaderCache.absolutePath)
            setEnvironment("MESA_DISK_CACHE_SINGLE_FILE", "1")
            setEnvironment("MESA_SHADER_CACHE_MAX_SIZE", "256M")
        }
    }

    private const val VULKAN_API_1_3 = 0x00403000

    internal data class TurnipUbwcPolicy(
        val disableUbwc: Boolean,
        val enableTpUbwcFlagHint: Boolean,
    )

    internal fun supportsSystemVulkan13(context: Context): Boolean = runCatching {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_API_1_3)
    }.getOrDefault(false)

    internal fun shouldBlockSystemDxvk(effectiveDriver: String, hasSystemVulkan13: Boolean): Boolean =
        effectiveDriver == "system" && !hasSystemVulkan13

    internal fun resolveTurnipUbwcPolicy(
        dxvk: Boolean,
        sdkInt: Int,
        socModel: String,
        gpuRenderer: String,
    ): TurnipUbwcPolicy {
        if (dxvk) return TurnipUbwcPolicy(disableUbwc = true, enableTpUbwcFlagHint = false)
        val soc = socModel.trim().uppercase()
        val isAdreno740 = soc.startsWith("SM8550") || soc.startsWith("QCS8550") || soc == "KALAMA"
        if (isAdreno740 && sdkInt >= 35) {
            return TurnipUbwcPolicy(disableUbwc = false, enableTpUbwcFlagHint = true)
        }
        // Keep UBWC enabled on Vulkan/ANGLE (including Adreno 8xx): forcing TU_DEBUG=noubwc with sysmem
        // cuts Adreno 830 world FPS by ~34% without overriding Android 16 aimapper UBWC swapchains.
        return TurnipUbwcPolicy(disableUbwc = false, enableTpUbwcFlagHint = false)
    }

    private fun enableTurnip(
        context: Context,
        preferences: org.json.JSONObject,
        selectedDriver: String,
        dxvk: Boolean,
    ): Boolean {
        configureTurnipEnvironment(context, selectedDriver)
        if (TurnipDriver.isAdrenoDevice) {
            val ubwcPolicy = resolveTurnipUbwcPolicy(
                dxvk = dxvk,
                sdkInt = Build.VERSION.SDK_INT,
                socModel = Build.SOC_MODEL.orEmpty(),
                gpuRenderer = EngineEffectsConfig.readCachedGpuRenderer(context),
            )
            val options = System.getenv("TU_DEBUG").orEmpty().split(',').filterTo(linkedSetOf()) { it.isNotBlank() }
            if (ubwcPolicy.disableUbwc) options.add("noubwc")
            if (preferences.optBoolean("turnipSysmem")) options.add("sysmem")
            if (options.isNotEmpty()) setEnvironment("TU_DEBUG", options.joinToString(","))
            if (ubwcPolicy.enableTpUbwcFlagHint) {
                // Android 15+ SM8550/Adreno 740 firmware sets TP_UBWC_FLAG_HINT=1 in SurfaceFlinger; match it without disabling UBWC.
                val devFeatures = System.getenv("FD_DEV_FEATURES").orEmpty().split(':').filterTo(linkedSetOf()) { it.isNotBlank() }
                if (devFeatures.none { it.startsWith("enable_tp_ubwc_flag_hint=") }) {
                    devFeatures.add("enable_tp_ubwc_flag_hint=1")
                }
                setEnvironment("FD_DEV_FEATURES", devFeatures.joinToString(":"))
            }
        }
        val enabled = TurnipDriver.enable(context, selectedDriver)
        if (!enabled) {
            clearTurnipEnvironment()
            TurnipDriver.lastFallbackReason?.let { reason ->
                AndroidBridge.showToast(reason, 1)
            }
        }
        return enabled
    }

    private fun applyRendererSelection(
        context: Context,
        preferences: org.json.JSONObject,
        performanceProfile: String,
        diagnose: Boolean,
    ): Boolean {
        unsetEnvironment("DXVK_CONFIG")
        val identity = preferences.optString("rendererPlugin", "native")
        setEnvironment("TML_VULKAN_DRIVER_ID", "system")
        if (identity == "native") {
            val nativeBlobDir = File(File(context.cacheDir, "egl-blob-cache"), "native")
            if (nativeBlobDir.isDirectory || nativeBlobDir.mkdirs()) {
                setEnvironment("TML_EGL_BLOB_CACHE_DIR", nativeBlobDir.absolutePath)
            }
            return true
        }
        val selectedDriver = preferences.optString("vulkanDriver", "system")
        val safeDriverId = selectedDriver.ifBlank { "system" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        // adrenotools_set_turbo uses KGSL_PROP_PWRCTRL (distinct from gpu_clock_pin's PWR_CONSTRAINT) and is Adreno-only.
        val wantTurbo = TurnipDriver.isAdrenoDevice && (
            preferences.optBoolean("gpuHighClock") ||
                PerfCustomConfig.isHighPerformance(performanceProfile)
            )
        if (identity == RendererSelection.VULKAN) {
            if (selectedDriver != "system") {
                if (enableTurnip(context, preferences, selectedDriver, dxvk = false)) {
                    setEnvironment("TML_VULKAN_DRIVER_ID", safeDriverId)
                    // SwappyVk resolves device functions from Android's system Vulkan loader.
                    // Disable SwappyVk only so a runtime fallback to GLES3 still preserves SwappyGL,
                    // and prefer triple-buffered MAILBOX presentation to avoid hard-FIFO 16.8ms->33.3ms drop cliffs.
                    setEnvironment("TML_PERF_SWAPPY_VK", "0")
                    setEnvironment("TML_VULKAN_MAILBOX", "1")
                    setEnvironment("FNA3D_VULKAN_FORCE_MAILBOX_VSYNC", "1")
                    if (wantTurbo) TurnipDriver.setGpuTurbo(true)
                    Log.i(TAG, "Vulkan driver: $selectedDriver (shaderCache=foz, gpuTurbo=$wantTurbo, SDL presentation)")
                } else Log.w(TAG, "Vulkan driver '$selectedDriver' unavailable; requesting system Vulkan")
            }
            setEnvironment("FNA3D_FORCE_DRIVER", "Vulkan")
            setEnvironment("SDL_GPU_DRIVER", "vulkan")
            setEnvironment("TML_VULKAN_GLES_FALLBACK", "1")
            setEnvironment("TML_VULKAN_DIAGNOSTICS", if (diagnose || preferences.optBoolean("vulkanDiagnostics")) "1" else "0")
            Log.i(TAG, "Requesting SDL_GPU Vulkan with driver capability checks and GLES fallback")
            return true
        }
        try {
            val repository = RendererPluginRepository(
                CombinedRendererPluginPackageSource(context),
                RendererPluginAssetStager(File(context.filesDir, "renderers")),
                android.os.Build.VERSION.SDK_INT,
                RendererPluginRepository.processAbis(),
            )
            val staged = repository.stage(identity)
            RendererLaunchEnvironment.forRenderer(staged, cacheRoot = context.cacheDir, diagnostics = diagnose).forEach { (name, value) ->
                setEnvironment(name, value)
            }
            if (staged.backend == RendererBackend.ANGLE) {
                var effectiveDriver = "system"
                if (selectedDriver != "system") {
                    if (enableTurnip(context, preferences, selectedDriver, dxvk = false)) {
                        effectiveDriver = safeDriverId
                        if (wantTurbo) TurnipDriver.setGpuTurbo(true)
                        Log.i(TAG, "ANGLE Vulkan driver: $selectedDriver (VULKAN_PTR exported, gpuTurbo=$wantTurbo)")
                    } else Log.w(TAG, "ANGLE Vulkan driver '$selectedDriver' unavailable; using system Vulkan")
                }
                setEnvironment("TML_VULKAN_DRIVER_ID", effectiveDriver)
                val blobCacheDir = File(File(context.cacheDir, "angle-blob-cache"), effectiveDriver)
                if (blobCacheDir.isDirectory || blobCacheDir.mkdirs()) {
                    setEnvironment("TML_EGL_BLOB_CACHE_DIR", blobCacheDir.absolutePath)
                }
            } else if (staged.backend == RendererBackend.DXVK) {
                var effectiveDriver = "system"
                if (selectedDriver != "system") {
                    if (enableTurnip(context, preferences, selectedDriver, dxvk = true)) {
                        effectiveDriver = safeDriverId
                        setEnvironment("TML_PERF_SWAPPY_VK", "0")
                        setEnvironment("DXVK_CONFIG", RendererLaunchEnvironment.dxvkTurnipConfig())
                        if (wantTurbo) TurnipDriver.setGpuTurbo(true)
                        Log.i(TAG, "DXVK Vulkan driver: $selectedDriver (tilerMode=false, shaderCache=foz, gpuTurbo=$wantTurbo)")
                    } else Log.w(TAG, "DXVK Vulkan driver '$selectedDriver' unavailable; requesting system Vulkan")
                }
                setEnvironment("TML_VULKAN_DRIVER_ID", effectiveDriver)
                check(!shouldBlockSystemDxvk(effectiveDriver, supportsSystemVulkan13(context))) {
                    "DXVK requires Vulkan 1.3+ (system driver is older); use OpenGL/ANGLE or Turnip on Adreno"
                }
                val dxvkCacheDir = File(File(context.cacheDir, "dxvk-state-cache"), effectiveDriver)
                if (dxvkCacheDir.isDirectory || dxvkCacheDir.mkdirs()) {
                    setEnvironment("DXVK_STATE_CACHE_PATH", dxvkCacheDir.absolutePath)
                }
                // Load in SONAME dependency order from the verified staging directory
                // after renderer environment variables and custom Vulkan loader are configured.
                for (library in staged.backend.requiredLibraries) {
                    System.load(File(staged.libraryDirectory, library).absolutePath)
                }
            }
            Log.i(TAG, "Using renderer plugin $identity from ${staged.libraryDirectory.absolutePath}")
            return staged.backend == RendererBackend.ANGLE
        } catch (failure: Throwable) {
            Log.e(TAG, "Renderer plugin $identity unavailable; using native OpenGL ES 3", failure)
            clearPluginFallbackEnvironment()
            setEnvironment("FNA3D_FORCE_DRIVER", "OpenGL")
            setEnvironment("FNA3D_OPENGL_FORCE_ES3", "1")
            setEnvironment("FNA3D_MOJOSHADER_PROFILE", "glsles3")
            setEnvironment("TML_PERF_SWAPPY_VK", "1")
            val nativeBlobDir = File(File(context.cacheDir, "egl-blob-cache"), "native")
            if (nativeBlobDir.isDirectory || nativeBlobDir.mkdirs()) {
                setEnvironment("TML_EGL_BLOB_CACHE_DIR", nativeBlobDir.absolutePath)
            }
            AndroidBridge.setStartupStatus(
                "Use system renderer",
                "Selected renderer unavailable. Using OpenGL ES 3: ${failure.message ?: "Unknown error"}",
                -1,
            )
            return true
        }
    }
}
