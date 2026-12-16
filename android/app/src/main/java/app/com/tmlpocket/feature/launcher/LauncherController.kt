package app.com.tmlpocket.feature.launcher

import android.app.ActivityManager
import android.content.Context
import app.com.tmlpocket.core.runtime.DotnetRuntime
import android.content.pm.PackageInfo
import android.content.res.Resources
import android.telephony.TelephonyManager
import app.com.tmlpocket.feature.renderers.ImportedVulkanDrivers
import app.com.tmlpocket.feature.renderers.TurnipDriver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.com.tmlpocket.core.runtime.AssetBootstrap
import app.com.tmlpocket.core.runtime.GameRuntime
import app.com.tmlpocket.feature.game.GameCrashReports
import app.com.tmlpocket.feature.files.FileBrowserAccess
import app.com.tmlpocket.feature.installation.GamePackageInstaller
import app.com.tmlpocket.feature.installation.GameInstances
import app.com.tmlpocket.feature.installation.GameStorage
import app.com.tmlpocket.feature.installation.SaveBackupRepository
import app.com.tmlpocket.feature.installation.LegacyFavoriteMigration
import app.com.tmlpocket.feature.installation.SaveKind
import app.com.tmlpocket.feature.installation.MobileTerrariaPackage
import app.com.tmlpocket.feature.installation.MobileTerrariaConverter
import app.com.tmlpocket.feature.installation.MobileControlArtPreview
import app.com.tmlpocket.feature.installation.PackageKind
import app.com.tmlpocket.feature.installation.TerrariaSource
import app.com.tmlpocket.feature.mods.ModRepository
import app.com.tmlpocket.feature.mods.ModDevelopmentPack
import app.com.tmlpocket.feature.mods.ModRepository.Companion.strings
import app.com.tmlpocket.feature.mods.WorkshopContentInstaller
import app.com.tmlpocket.feature.patches.PatchRepository
import app.com.tmlpocket.feature.releases.TmlRelease
import app.com.tmlpocket.feature.releases.readReleaseCatalog
import app.com.tmlpocket.feature.releases.TmlReleaseSource
import app.com.tmlpocket.feature.releases.TmlReleaseClient
import app.com.tmlpocket.feature.renderers.AndroidRendererPluginPackageSource
import app.com.tmlpocket.feature.renderers.CombinedRendererPluginPackageSource
import app.com.tmlpocket.feature.renderers.DownloadedRendererPluginPackageSource
import app.com.tmlpocket.feature.renderers.RemoteRendererPlugin
import app.com.tmlpocket.feature.renderers.RendererPluginAssetStager
import app.com.tmlpocket.feature.renderers.RendererPluginDownloader
import app.com.tmlpocket.feature.renderers.RendererPluginOption
import app.com.tmlpocket.feature.renderers.RendererPluginRepository
import app.com.tmlpocket.feature.renderers.RendererSelection
import app.com.tmlpocket.feature.renderers.Fna3dVersion
import app.com.tmlpocket.feature.stores.SteamGameDetailsClient
import app.com.tmlpocket.feature.stores.StoreRepository
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Serializes mutations and retains tasks without retaining an Activity/WebView. */
internal class LauncherController(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val gameStorage = GameStorage(context)
    private val modDevelopment = ModDevelopmentPack(context.filesDir)
    private val installer get() = GamePackageInstaller(gameStorage.packageRoot)
    private var activeModRepository: ModRepository? = null
    private val mods: ModRepository
        @Synchronized get() {
            val directory = gameStorage.userData()
            val key = java.util.UUID.nameUUIDFromBytes(directory.absolutePath.toByteArray(Charsets.UTF_8))
            return activeModRepository?.takeIf { it.userData == directory }
                ?: ModRepository(directory, File(context.cacheDir, "mod-index-v1/$key.json"),
                    File(context.noBackupFilesDir, "workshop-sources/$key"))
                    .also { activeModRepository = it }
        }
    private val mobileControls get() = MobileControlsSettings(gameStorage.userData())
    private val controlPacks = ControlLayoutPacks(File(context.filesDir, "control-layout-packs"), context.assets)
    private val instances get() = gameStorage.instances()
    private val backups get() = SaveBackupRepository(gameStorage.userData(), File(gameStorage.root(), "backups/${instances.activeId()}"))
    private fun currentInstallation() = installer.installation(instances.versionId())
    private var migratedTouchMod: File? = null
    private val patches = PatchRepository(context)
    @Volatile private var cachedReleaseSource: TmlReleaseSource? = null
    private fun resolveReleaseSource(): TmlReleaseSource =
        TmlReleaseSource.forCountry(
            runCatching { context.getSystemService(TelephonyManager::class.java)?.networkCountryIso }.getOrNull(),
            Resources.getSystem().configuration.locales[0].country,
        ).also { cachedReleaseSource = it }
    private val releaseSource get() = cachedReleaseSource ?: resolveReleaseSource()
    private val client get() = TmlReleaseClient(releaseSource)
    private val releases = java.util.concurrent.ConcurrentHashMap<String, TmlRelease>()
    private val stores = StoreRepository(context)
    private val steamDetails = SteamGameDetailsClient(File(context.cacheDir, "steam-details"))
    private val detailsWorker = Executors.newSingleThreadExecutor()
    private val workshopReadWorker = Executors.newFixedThreadPool(2)
    private val modUpdateWorker = Executors.newSingleThreadExecutor()
    private val filesWorker = Executors.newSingleThreadExecutor()
    private val fileBrowser = FileBrowserAccess(context)
    val settings = LauncherSettings(context)
    private val externalRendererSource = AndroidRendererPluginPackageSource(context)
    private val downloadedRendererSource = DownloadedRendererPluginPackageSource(context)
    private val rendererDownloader = RendererPluginDownloader(context)
    private val rendererDownloadWorker = Executors.newSingleThreadExecutor()
    private val rendererRepository = RendererPluginRepository(
        CombinedRendererPluginPackageSource(externalRendererSource, downloadedRendererSource),
        RendererPluginAssetStager(File(context.filesDir, "renderers")),
        android.os.Build.VERSION.SDK_INT,
        RendererPluginRepository.processAbis(),
    )
    private var cancellation = AtomicBoolean(false)
    @Volatile private var closed = false
    var observer: ((JSONObject) -> Unit)? = null
    private var operationBusy = false
    private val launchWorker = Executors.newSingleThreadExecutor()
    private val downloadGate = Any()
    private val downloadWorker = Executors.newFixedThreadPool(5)
    private val downloads = linkedMapOf<Long, ActiveDownload>() // membership owned by the main thread
    private val terrariaResourceReady get() = !closed && !operationBusy && concurrentLaunch == null && !handedOff
    private val downloadAdmissionOpen get() = terrariaResourceReady && downloads.size < 5
    private val canLaunchDuringTransfer get() = !operationBusy && downloads.isNotEmpty() && downloads.values.none { it.waitingForInstall }
    @Volatile private var concurrentLaunch: AtomicBoolean? = null
    @Volatile private var handedOff = false
    private var launchMessage = ""
    val busy get() = operationBusy || downloads.isNotEmpty() || concurrentLaunch != null || handedOff

    private var data =
        JSONObject().put("mods", JSONArray()).put("packs", JSONArray()).put("patches", JSONArray())
    private var message = "正在检查安装状态…"
    private var percent = -1
    private var error: String? = null
    private var retry: (() -> Unit)? = null
    private var method = "state"
    private var launchStage: String? = null
    private var lastProgressNanos = 0L
    private var storeState = JSONObject()
    @Volatile private var rendererOptions = emptyList<RendererPluginOption>()
    @Volatile private var externalRendererPackages = emptySet<String>()
    @Volatile private var downloadedRendererPackages = emptySet<String>()
    @Volatile private var remoteRendererCatalog: List<RemoteRendererPlugin> = rendererDownloader.cachedOrDefaultCatalog()
    private val rendererDownloadProgress = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile private var cachedPreferences: JSONObject? = null
    private val preferencesVersion = AtomicLong(0L)
    @Volatile private var cachedMemInfo: ActivityManager.MemoryInfo? = null
    @Volatile private var cachedMemInfoNanos = 0L
    @Volatile private var cachedRenderDiagnosticsArmed = false
    @Volatile private var cachedHasRenderReport = false
    @Volatile private var cachedDiagnosticsNanos = 0L
    private val deviceTotalRamMiB: Long by lazy {
        runCatching {
            val am = context.getSystemService(ActivityManager::class.java) ?: return@runCatching 0L
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.totalMem / (1024L * 1024L)
        }.getOrDefault(0L)
    }

    init {
        detailsWorker.execute {
            if (closed) return@execute
            val gpu = EngineEffectsConfig.probeGpuRenderer(context)
            if (gpu.isNotEmpty() && !closed) {
                val userData = runCatching { gameStorage.userData() }.getOrNull()
                val recommended = recommendedEngineTier(readMemoryInfo())
                val effects = userData?.let { runCatching { EngineEffectsConfig.read(it, recommended) }.getOrNull() }
                main.post {
                    if (closed) return@post
                    if (effects != null) data.put("engineEffects", effects)
                    emit()
                }
            }
            // Silent post-update launcher prep: verify/extract .NET runtime, launcher host DLLs,
            // and active renderer plugin on a background thread so the first Play tap after an
            // APK update skips cold extraction delays.
            runSilentPostUpdatePrep()
        }
    }

    private fun runSilentPostUpdatePrep() {
        if (closed) return
        runCatching {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val prefs = currentPreferences()
            val runtime = AssetBootstrap.resolveInstalledRuntime(context, prefs.optString("dotnetRuntime"))
            if (runtime != null) {
                AssetBootstrap.prepareLauncher(context, runtime)
            }
            if (closed) return
            val selectedRenderer = prefs.optString("rendererPlugin", "native")
            if (selectedRenderer.contains(':')) {
                runCatching { rendererRepository.stage(selectedRenderer) }
            }
            Log.i("tMLPocketLauncher", "Background launcher prep ready (runtime=${runtime?.major ?: "none"})")
        }.onFailure { error ->
            Log.w("tMLPocketLauncher", "Background launcher prep skipped: ${error.message}")
        }
    }

    private fun recommendedEngineTier(memInfo: ActivityManager.MemoryInfo = readMemoryInfo()): String =
        EngineEffectsConfig.recommendTier(
            soc = EngineEffectsConfig.currentSocName(),
            gpu = EngineEffectsConfig.cachedGpuRenderer,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            totalRamMiB = memInfo.totalMem.coerceAtLeast(0L) / (1024L * 1024L),
            is64Bit = android.os.Process.is64Bit(),
        )

    private fun currentPreferences(): JSONObject =
        cachedPreferences ?: settings.read().also { cachedPreferences = it }

    private fun readMemoryInfo(): ActivityManager.MemoryInfo {
        val info = ActivityManager.MemoryInfo()
        runCatching {
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        }
        return info
    }

    private val cpuIds by lazy {
        File("/sys/devices/system/cpu").list().orEmpty()
            .mapNotNull { if (it.startsWith("cpu")) it.removePrefix("cpu").toIntOrNull() else null }
            .filter { it in 0..1023 }.sorted()
    }
    private val hasKgsl by lazy {
        android.os.Process.is64Bit() && File("/dev/kgsl-3d0").exists()
    }

    private fun deviceInfoJson(memInfo: ActivityManager.MemoryInfo = readMemoryInfo()): JSONObject {
        val totalBytes = memInfo.totalMem.coerceAtLeast(0L)
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val rawModel = Build.MODEL.orEmpty().trim()
        val model = when {
            manufacturer.isEmpty() -> rawModel
            rawModel.isEmpty() -> manufacturer
            rawModel.startsWith(manufacturer, ignoreCase = true) -> rawModel
            else -> "$manufacturer $rawModel"
        }
        val soc = EngineEffectsConfig.currentSocName()
        val gpu = EngineEffectsConfig.cachedGpuRenderer
        val cpuCores = Runtime.getRuntime().availableProcessors()
        val is64Bit = android.os.Process.is64Bit()
        val totalRamMiB = totalBytes / (1024L * 1024L)
        val recommendedTier = EngineEffectsConfig.recommendTier(soc, gpu, cpuCores, totalRamMiB, is64Bit)
        return JSONObject()
            .put("model", model)
            .put("soc", soc)
            .put("gpu", gpu)
            .put("cpuCores", cpuCores)
            .put("cpuIds", JSONArray(cpuIds))
            .put("kgslAvailable", hasKgsl)
            .put("androidVersion", Build.VERSION.RELEASE.orEmpty())
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("is64Bit", is64Bit)
            .put("totalRamMiB", totalRamMiB)
            .put("availableRamMiB", memInfo.availMem / (1024L * 1024L))
            .put("autoHeapLimitMiB", GameRuntime.autoManagedHeapLimitMiB(totalBytes, memInfo.availMem))
            .put("safeMaxHeapLimitMiB", GameRuntime.safeMaxManagedHeapLimitMiB(totalBytes))
            .put("recommendedEngineTier", recommendedTier)
    }

    fun systemMemoryJson(memInfo: ActivityManager.MemoryInfo = readMemoryInfo()): JSONObject {
        val totalBytes = memInfo.totalMem.coerceAtLeast(0L)
        val mib = 1024L * 1024L
        val totalMiB = (totalBytes / mib).toInt().coerceAtLeast(1024)
        val availableMiB = (memInfo.availMem / mib).toInt().coerceIn(0, totalMiB)
        val usedMiB = (totalMiB - availableMiB).coerceAtLeast(0)
        val defaultLimitMiB = GameRuntime.autoManagedHeapLimitMiB(totalBytes, memInfo.availMem)
            .coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB)
        val maxLimitMiB = GameRuntime.safeMaxManagedHeapLimitMiB(totalBytes)
            .coerceAtLeast(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB)
        return JSONObject()
            .put("totalMiB", totalMiB)
            .put("availableMiB", availableMiB)
            .put("usedMiB", usedMiB)
            .put("defaultLimitMiB", defaultLimitMiB)
            .put("maxLimitMiB", maxLimitMiB)
    }

    fun snapshot(): JSONObject {
        val result = JSONObject()
        for (key in data.keys()) result.put(key, data.get(key))
        val preferences = currentPreferences()
        val availability = data.optJSONObject("runtimeAvailability")
        val effectiveRuntime = DotnetRuntime.forLaunch(preferences.optString("dotnetRuntime")) {
            availability?.optBoolean(it.major) == true
        }
        val runtime = availability?.optBoolean(effectiveRuntime.major) == true
        val nowNanos = System.nanoTime()
        val memInfo = cachedMemInfo?.takeIf { busy && nowNanos - cachedMemInfoNanos < 2_000_000_000L }
            ?: readMemoryInfo().also {
                cachedMemInfo = it
                cachedMemInfoNanos = nowNanos
            }
        if (!busy || nowNanos - cachedDiagnosticsNanos >= 2_000_000_000L) {
            cachedRenderDiagnosticsArmed = GameCrashReports.armed(context)
            cachedHasRenderReport = GameCrashReports.latestDiagnostics(context) != null
            cachedDiagnosticsNanos = nowNanos
        }
        return result
            .put("runtime", runtime)
            .put("gameRunning", gameRunning())
            .put("ready", data.optBoolean("ready") && runtime)
            .put("effectiveRuntime", effectiveRuntime.major)
            .put("releaseSource", releaseSource.label)
            .put("systemLocale", context.resources.configuration.locales[0].toLanguageTag())
            .put("busy", busy)
            .put("operationBusy", operationBusy)
            .put("terrariaResourceReady", terrariaResourceReady)
            .put("launchBlocked", busy && (data.optBoolean("androidNeedsInitialization") || !canLaunchDuringTransfer || concurrentLaunch != null || handedOff))
            .put("activeDownloads", JSONObject().apply { downloads.forEach { (id, task) -> put(id.toString(), task.snapshot()) } })
            .put("downloadAdmissionOpen", downloadAdmissionOpen)
            .put("launchMessage", launchMessage)
            .put("message", message)
            .put("progress", percent)
            .put("error", error ?: JSONObject.NULL)
            .put("retry", retry != null)
            .put("operation", method)
            .put("launchStage", launchStage ?: JSONObject.NULL)
            .put("storageGranted", gameStorage.granted)
            .put("preferences", preferences)
            .put("renderDiagnosticsArmed", cachedRenderDiagnosticsArmed)
            .put("hasRenderReport", cachedHasRenderReport)
            .put("dotnetRuntimes", JSONArray(DotnetRuntime.supported.map { it.major }))
            .put("renderers", rendererOptionsJson())
            .put("rendererPlugins", rendererPluginsCatalogJson(preferences))
            .put("deviceTotalRamMiB", deviceTotalRamMiB)
            .put("discordPresenceAvailable", app.com.tmlpocket.BuildConfig.DISCORD_APP_ID != 0L)
            .put("deviceInfo", deviceInfoJson(memInfo))
            .put("systemMemory", systemMemoryJson(memInfo))
            .put("protocol", 1)
    }

    fun gameHandedOff() {
        handedOff = true
    }

    fun launcherResumed() {
        handedOff = false
        cachedReleaseSource = null
        cachedDiagnosticsNanos = 0L
        emit()
        val instance = data.optString("activeInstance")
        if (closed || busy) return
        worker.execute {
            val prefsVersion = preferencesVersion.get()
            val freshPrefs = runCatching { settings.read() }.getOrNull()
            val installed = if (instance.isEmpty()) null else runCatching { mods.list() }.onFailure {
                Log.w("tMLPocketLauncher", "Could not refresh installed mods on resume", it)
            }.getOrNull()
            val freshPackages = if (instance.isEmpty()) null else runCatching { packageStatus() }.getOrNull()
            val freshEffects = runCatching {
                EngineEffectsConfig.read(gameStorage.userData(), recommendedEngineTier())
            }.getOrNull()
            main.post {
                if (closed) return@post
                val prefsUpdated = freshPrefs != null && preferencesVersion.get() == prefsVersion
                if (prefsUpdated) cachedPreferences = freshPrefs
                if (!busy && freshPackages != null && data.optString("activeInstance") == instance) {
                    data.remove("androidPackage")
                    for (key in freshPackages.keys()) data.put(key, freshPackages.get(key))
                }
                if (!busy && installed != null && data.optString("activeInstance") == instance) {
                    data.put("mods", installed)
                }
                if (!busy && freshEffects != null && data.optString("activeInstance") == instance) {
                    data.put("engineEffects", freshEffects)
                }
                if (prefsUpdated || installed != null || freshEffects != null) emit()
            }
        }
    }

    fun resumeStores() {
        if (!closed) worker.execute { if (!closed) runCatching { stores.onResume() } }
    }

    fun refreshRendererCatalog() {
        if (!closed) worker.execute {
            refreshDiscoveredRenderers()
            main.post { if (!closed) emit() }
        }
    }

    private fun refreshDiscoveredRenderers() {
        val result = runCatching { rendererRepository.discover() }
        result.onSuccess { catalog ->
            rendererOptions = catalog.options
            if (catalog.diagnostics.isNotEmpty()) {
                android.util.Log.w("tMLPocketRenderers", catalog.diagnostics.joinToString("; "))
            }
        }.onFailure { android.util.Log.e("tMLPocketRenderers", "Renderer discovery failed", it) }
        externalRendererPackages = runCatching {
            externalRendererSource.queryInstalled().map { it.packageName }.toSet()
        }.getOrDefault(externalRendererPackages)
        downloadedRendererPackages = runCatching {
            downloadedRendererSource.downloadedPackageFiles().keys
        }.getOrDefault(downloadedRendererPackages)
    }

    fun request(name: String, params: JSONObject, reply: (Result<Any>) -> Unit) {
        if (name in setOf(
                "releases",
                "workshop.query",
                "workshop.details",
                "workshop.changeHistory",
                "workshop.comments.get",
                "workshop.comments.post",
                "workshop.vote",
                "steam.cloud.list",
                "mods.configs.schema",
                "store.gog.installers",
                "store.profiles",
            )) {
            if (!closed) workshopReadWorker.execute {
                val result = runCatching {
                    when (name) {
                        "releases" -> readReleaseCatalog(params, client, releases) { closed }
                        "mods.configs.schema" -> {
                            val modId = params.getString("modId")
                            val tmodFile = mods.findModFile(modId)
                            val cfgDir = File(gameStorage.userData(), "ModConfigs")
                            if (tmodFile != null && tmodFile.isFile) {
                                stores.request(
                                    "mods.configSchema",
                                    JSONObject()
                                        .put("tmodPath", tmodFile.absolutePath)
                                        .put("modConfigsDir", cfgDir.absolutePath)
                                        .put("language", currentPreferences().optString("language")),
                                    { closed },
                                )
                            } else {
                                JSONObject().put("modName", modId).put("configs", JSONArray())
                            }
                        }
                        else -> stores.request(name.removePrefix("store."), params, { closed })
                    }
                }
                main.post { if (!closed) reply(result) }
            }
            return
        }
        if (name in setOf("files.roots", "files.list", "files.image", "files.export", "mods.icons", "mods.configs.list", "mods.configs.read", "textures.list", "import", "controls.read", "controls.packs.list", "controls.packs.preview")) {
            if (!closed)
                filesWorker.execute {
                    if (name == "import") {
                        val result = runCatching {
                            fileBrowser
                                .repository()
                                .selection(params.getString("kind"), params.getJSONArray("files"))
                        }
                        main.post {
                            if (!closed)
                                result.fold(
                                    { files ->
                                        importUris(
                                            params.getString("kind"),
                                            files.map { Uri.fromFile(it) },
                                            reply,
                                        )
                                    },
                                    { reply(Result.failure(it)) },
                                )
                        }
                    } else {
                        val result =
                            runCatching<Any> {
                                when (name) {
                                    "files.roots" -> fileBrowser.status()
                                    "files.list" -> fileBrowser.repository().list(params)
                                    "files.image" -> fileBrowser.image(params)
                                    "textures.list" -> {
                                        check(params.getString("instance") == instances.activeId()) { "实例已切换，请刷新列表" }
                                        app.com.tmlpocket.feature.mods.DownloadedTextures(gameStorage.userData()).list()
                                    }
                                    "mods.icons" -> mods.icons(params.getJSONArray("ids").strings())
                                    "mods.configs.list" -> app.com.tmlpocket.feature.mods.ModConfigRepository.list(
                                        gameStorage.userData(),
                                        params.optString("modId").takeIf { it.isNotBlank() },
                                    )
                                    "mods.configs.read" -> app.com.tmlpocket.feature.mods.ModConfigRepository.read(
                                        gameStorage.userData(),
                                        params.getString("file"),
                                    )
                                    "controls.read" -> mobileControls.read()
                                    "controls.packs.preview" -> controlPacks.preview(params.getString("id"), mobileControls)
                                    "controls.packs.list" -> controlPacks.list(mobileControls)
                                    else ->
                                        fileBrowser
                                            .repository()
                                            .export(
                                                params.getString("root"),
                                                params.optString("path"),
                                                params.getString("name"),
                                                params.getString("text"),
                                            )
                                }
                            }
                        main.post { if (!closed) reply(result) }
                    }
                }
            return
        }
        when (name) {
            "workshop.checkMods" -> {
                if (!closed) {
                    modUpdateWorker.execute {
                        val result = runCatching { stores.request(name, params) }
                        main.post { if (!closed) reply(result) }
                    }
                }
                return
            }
            "logs",
            "storage",
            "terraria.mobile.inspect",
            "controls.art",
            "store.steam.details" -> {
                if (!closed)
                    detailsWorker.execute {
                        val result = runCatching {
                            when (name) {
                                "logs" -> JSONObject().put("text", GameCrashReports.readLogs(context))
                                "storage" -> storage()
                                "controls.art" -> {
                                    val art = installer.layoutControlArt(settings.read().optString("controlTextureSource"))
                                    MobileControlArtPreview.read(context, art)
                                }
                                "terraria.mobile.inspect" -> MobileTerrariaPackage.inspect(context, installer)
                                    .put("targetTml", MobileTerrariaPackage.TARGET_TML)
                                else -> steamDetails.details(params.optBoolean("refresh"))
                            }
                        }
                        main.post { if (!closed) reply(result) }
                    }
                return
            }
            "store.status" -> {
                if (busy) {
                    reply(Result.success(JSONObject(storeState.toString())))
                    return
                }
                worker.execute {
                    val result = runCatching { stores.request("status", JSONObject()) }
                    main.post {
                        if (!closed) {
                            (result.getOrNull() as? JSONObject)?.let { storeState = it }
                            reply(result)
                        }
                    }
                }
                return
            }
            "cancel" -> {
                if (params.optString("operation") == "launch.check") {
                    concurrentLaunch?.set(true)
                    if (operationBusy && method == "launch.check") cancellation.set(true)
                    reply(Result.success(true))
                    return
                }
                if (params.has("taskId")) {
                    reply(runCatching {
                        val task = downloads[params.getLong("taskId")]
                        check(task != null && task.method == params.optString("operation")) { "下载任务已结束" }
                        task.cancel()
                        task.message = "正在取消…"
                        emit()
                        true
                    })
                    return
                }
                if (!operationBusy || (params.has("operation") && params.optString("operation") != method)) {
                    reply(Result.failure(IllegalStateException("没有可取消的操作")))
                    return
                }
                cancellation.set(true)
                message = "正在取消…"
                emit()
                reply(Result.success(true))
                return
            }
            "renderDiagnostics.arm" -> {
                reply(runCatching { GameCrashReports.arm(context, params.getBoolean("enabled")); true })
                emit()
                return
            }
            "settings.save" -> {
                reply(runCatching {
                    val patch = params.getJSONObject("preferences")
                    check(!busy || LauncherSettings.INSTANCE_FIELDS.none { patch.has(it) }) {
                        "已有任务正在执行，请等待或取消"
                    }
                    if (patch.has("rendererPlugin")) {
                        val identity = patch.getString("rendererPlugin")
                        require(RendererSelection.isAvailable(identity, rendererOptions.map { it.identity }.toSet())) {
                            "所选渲染器不可用，请刷新渲染器列表"
                        }
                    }
                    preferencesVersion.incrementAndGet()
                    try {
                        settings.save(patch).also {
                            cachedPreferences = it
                            if (patch.has("vulkanDriver")) TurnipDriver.clearCrashFallback(context, patch.getString("vulkanDriver"))
                        }
                    } finally {
                        preferencesVersion.incrementAndGet()
                    }
                })
                emit()
                return
            }
            "engineEffects.save" -> {
                reply(runCatching {
                    check(!busy) { "已有任务正在执行，请等待或取消" }
                    val recommended = recommendedEngineTier()
                    val saved = EngineEffectsConfig.save(gameStorage.userData(), params, recommended)
                    if ("mobile-perf" !in patches.enabledBuiltinIds()) {
                        patches.toggle("mobile-perf", true, null)
                    }
                    data.put("engineEffects", saved)
                    data.put("patches", patches.list())
                    saved
                })
                emit()
                return
            }
            "engineEffects.applyRecommended" -> {
                reply(runCatching {
                    check(!busy) { "已有任务正在执行，请等待或取消" }
                    val memInfo = readMemoryInfo()
                    val totalRamMiB = memInfo.totalMem.coerceAtLeast(0L) / (1024L * 1024L)
                    val availRamMiB = memInfo.availMem.coerceAtLeast(0L) / (1024L * 1024L)
                    val recommended = recommendedEngineTier(memInfo)
                    val saved = EngineEffectsConfig.save(
                        gameStorage.userData(),
                        JSONObject().put("tier", recommended),
                        recommended,
                    )
                    if ("mobile-perf" !in patches.enabledBuiltinIds()) {
                        patches.toggle("mobile-perf", true, null)
                    }
                    val prefPatch = JSONObject()
                        .put("performanceProfile", if (recommended == "flagship") "high" else "balanced")
                        .put("adpfEnabled", true)
                        .put("swappyEnabled", true)
                        .put("modLoadFastPath", true)
                    if (recommended == "low" || totalRamMiB in 1L..8192L || availRamMiB in 1L..3499L) {
                        prefPatch.put("textureMemorySaving", true)
                    }
                    if (recommended == "low" || recommended == "mid") {
                        prefPatch.put("gameFrameRateCap", 60)
                    }
                    preferencesVersion.incrementAndGet()
                    try {
                        settings.save(prefPatch).also { cachedPreferences = it }
                    } finally {
                        preferencesVersion.incrementAndGet()
                    }
                    data.put("engineEffects", saved)
                    data.put("patches", patches.list())
                    saved
                })
                emit()
                return
            }
            "settings.exportPreset" -> {
                reply(runCatching {
                    val prefs = currentPreferences()
                    val recommended = recommendedEngineTier()
                    val effects = EngineEffectsConfig.read(gameStorage.userData(), recommended)
                    val mobilePerfOn = "mobile-perf" in patches.enabledBuiltinIds()
                    val exported = SettingsTransfer.exportPreset(prefs, effects, mobilePerfOn)
                    JSONObject()
                        .put("json", exported.json)
                        .put("fileName", exported.fileName)
                        .put("tier", exported.tier)
                })
                return
            }
            "settings.importPreset" -> {
                reply(runCatching {
                    check(!busy) { "已有任务正在执行，请等待或取消" }
                    check(!gameRunning()) { "游戏正在运行，请返回并关闭游戏后修改安装或模组" }
                    val rawJson = params.getString("json")
                    val memInfo = readMemoryInfo()
                    val totalBytes = memInfo.totalMem.coerceAtLeast(0L)
                    val recommended = recommendedEngineTier(memInfo)
                    val supportedRuntimes = DotnetRuntime.supported.map { it.major }.toSet()
                    val installedRuntimes = DotnetRuntime.supported.filter { rt ->
                        when (rt) {
                            DotnetRuntime.NET10 -> AssetBootstrap.net10Installed(context)
                            DotnetRuntime.NET11_ARM64 -> AssetBootstrap.net11Installed(context)
                            else -> AssetBootstrap.isRuntimeAvailable(context, rt)
                        }
                    }.map { it.major }.toSet()
                    val downloadableRuntimes = DotnetRuntime.supported.filter { it.downloadable }.map { it.major }.toSet()
                    val capabilities = SettingsTransfer.DeviceCapabilities(
                        is64Bit = android.os.Process.is64Bit(),
                        safeMaxHeapLimitMiB = GameRuntime.safeMaxManagedHeapLimitMiB(totalBytes),
                        availableCpuIds = cpuIds.toSet(),
                        kgslAvailable = hasKgsl,
                        availableRenderers = rendererOptions.map { it.identity }.toSet(),
                        customVulkanSupported = TurnipDriver.compatible,
                        installedVulkanDrivers = ImportedVulkanDrivers(context).list().map { it.id }.toSet(),
                        supportedDotnetRuntimes = supportedRuntimes,
                        installedDotnetRuntimes = installedRuntimes,
                        downloadableDotnetRuntimes = downloadableRuntimes,
                        recommendedEngineTier = recommended,
                    )
                    val plan = SettingsTransfer.parseImport(rawJson, capabilities)
                    if (plan.preferencesPatch.length() > 0) {
                        preferencesVersion.incrementAndGet()
                        try {
                            settings.save(plan.preferencesPatch).also {
                                cachedPreferences = it
                                if (plan.preferencesPatch.has("vulkanDriver")) {
                                    TurnipDriver.clearCrashFallback(context, plan.preferencesPatch.getString("vulkanDriver"))
                                }
                            }
                        } finally {
                            preferencesVersion.incrementAndGet()
                        }
                    }
                    if (plan.engineEffectsPatch != null) {
                        val savedEffects = EngineEffectsConfig.save(gameStorage.userData(), plan.engineEffectsPatch, recommended)
                        data.put("engineEffects", savedEffects)
                    }
                    val wantMobilePerf = plan.mobilePerfEnabled
                    if (wantMobilePerf != null) {
                        val currentlyEnabled = "mobile-perf" in patches.enabledBuiltinIds()
                        if (currentlyEnabled != wantMobilePerf) {
                            patches.toggle("mobile-perf", wantMobilePerf, null)
                            data.put("patches", patches.list())
                        }
                    }
                    val pendingRenderer = plan.pendingRendererPlugin.orEmpty()
                    val pendingRendererPackage = if (":" in pendingRenderer) pendingRenderer.substringBefore(":") else ""
                    val pendingRendererId = if (":" in pendingRenderer) pendingRenderer.substringAfter(":") else pendingRenderer
                    JSONObject()
                        .put("tier", plan.tier)
                        .put("cpuUsageApplied", plan.cpuUsageApplied)
                        .put("pendingRendererPlugin", pendingRenderer)
                        .put("pendingRendererPackage", pendingRendererPackage)
                        .put("pendingRendererId", pendingRendererId)
                        .put("pendingDotnetRuntime", plan.pendingDotnetRuntime.orEmpty())
                        .put("pendingComponentRuntime", plan.pendingComponentRuntime.orEmpty())
                        .put("missingDotnetRuntimes", JSONArray(plan.missingDotnetRuntimes))
                        .put("notes", JSONArray(plan.notes))
                })
                emit()
                return
            }
            "turnip.delete" -> {
                reply(runCatching {
                    check(!busy) { "已有任务正在执行，请等待或取消" }
                    val key = params.getString("key")
                    TurnipDriver.clearCrashFallback(context, key)
                    val deleted = ImportedVulkanDrivers(context).delete(key)
                    if (deleted && currentPreferences().optString("vulkanDriver") == key) {
                        preferencesVersion.incrementAndGet()
                        try {
                            settings.save(JSONObject().put("vulkanDriver", "system")).also { cachedPreferences = it }
                        } finally {
                            preferencesVersion.incrementAndGet()
                        }
                    }
                    data.put("customVulkanDrivers", JSONArray(ImportedVulkanDrivers(context).list().map { driver ->
                        JSONObject().put("id", driver.id).put("name", driver.name)
                    }))
                    deleted
                })
                emit()
                return
            }
            "renderers.catalog" -> {
                val force = params.optBoolean("force", false)
                if (!closed) {
                    rendererDownloadWorker.execute {
                        val result = runCatching {
                            val fetched = rendererDownloader.fetchCatalog(forceRefresh = force) { closed }
                            remoteRendererCatalog = fetched
                            refreshDiscoveredRenderers()
                            fetched.size
                        }
                        main.post {
                            if (!closed) {
                                emit()
                                reply(result)
                            }
                        }
                    }
                }
                return
            }
            "renderers.download" -> {
                val targetId = params.optString("id").trim()
                val targetPackage = params.optString("packageName").trim()
                val selectIdentity = params.optString("selectIdentity").trim()
                val downloadAll = params.optBoolean("all", false)
                if (!closed) {
                    rendererDownloadWorker.execute {
                        val result = runCatching {
                            var catalog = rendererDownloader.fetchCatalog(forceRefresh = false) { closed }
                            remoteRendererCatalog = catalog
                            val installedIds = rendererOptions.map { it.rendererId.lowercase() }.toSet()
                            fun findPlugin(list: List<RemoteRendererPlugin>): RemoteRendererPlugin? =
                                list.firstOrNull {
                                    (targetId.isNotEmpty() && it.id.equals(targetId, ignoreCase = true)) ||
                                        (targetPackage.isNotEmpty() && it.packageName.equals(targetPackage, ignoreCase = true))
                                }
                            var queue = if (downloadAll) {
                                catalog.filter { it.id.lowercase() !in installedIds }
                            } else {
                                listOfNotNull(findPlugin(catalog))
                            }
                            if (!downloadAll && queue.isEmpty()) {
                                catalog = rendererDownloader.fetchCatalog(forceRefresh = true) { closed }
                                remoteRendererCatalog = catalog
                                queue = listOfNotNull(findPlugin(catalog))
                            }
                            check(queue.isNotEmpty()) { if (downloadAll) "所有渲染器插件均已下载" else "未找到对应的渲染器插件" }
                            val installed = mutableListOf<String>()
                            var selectedIdentity = ""
                            for (plugin in queue) {
                                if (closed) throw InterruptedIOException("已取消")
                                rendererDownloadProgress[plugin.id] = 0
                                main.post { if (!closed) emit() }
                                var lastEmitMs = 0L
                                try {
                                    val option = rendererDownloader.downloadAndVerify(
                                        plugin = plugin,
                                        repository = rendererRepository,
                                        cancelled = { closed },
                                    ) { pct ->
                                        rendererDownloadProgress[plugin.id] = pct
                                        val now = SystemClock.elapsedRealtime()
                                        if (pct == 100 || now - lastEmitMs >= 150L) {
                                            lastEmitMs = now
                                            main.post { if (!closed) emit() }
                                        }
                                    }
                                    installed += option.displayName
                                    refreshDiscoveredRenderers()
                                    if (selectIdentity.isNotEmpty()) {
                                        val matched = rendererOptions.firstOrNull { it.identity.equals(selectIdentity, ignoreCase = true) }
                                            ?: rendererOptions.firstOrNull { it.identity.equals(option.identity, ignoreCase = true) }
                                            ?: rendererOptions.firstOrNull {
                                                it.rendererId.equals(plugin.id, ignoreCase = true) ||
                                                    it.packageName.equals(plugin.packageName, ignoreCase = true)
                                            }
                                        if (matched != null) {
                                            preferencesVersion.incrementAndGet()
                                            try {
                                                settings.save(JSONObject().put("rendererPlugin", matched.identity))
                                                    .also { cachedPreferences = it }
                                                selectedIdentity = matched.identity
                                            } finally {
                                                preferencesVersion.incrementAndGet()
                                            }
                                        }
                                    }
                                } finally {
                                    rendererDownloadProgress.remove(plugin.id)
                                    main.post { if (!closed) emit() }
                                }
                            }
                            JSONObject()
                                .put("installed", JSONArray(installed))
                                .put("selectedIdentity", selectedIdentity)
                        }
                        main.post {
                            if (!closed) {
                                emit()
                                reply(result)
                            }
                        }
                    }
                }
                return
            }
            "renderers.delete" -> {
                val packageName = params.optString("packageName").trim()
                if (!closed) {
                    rendererDownloadWorker.execute {
                        val result = runCatching {
                            check(packageName.isNotBlank()) { "插件包名为空" }
                            val deleted = downloadedRendererSource.deletePackage(packageName)
                            refreshDiscoveredRenderers()
                            val updated = rendererOptions
                            val selected = currentPreferences().optString("rendererPlugin", "native")
                            if (selected.startsWith("$packageName:") && updated.none { it.identity == selected }) {
                                preferencesVersion.incrementAndGet()
                                try {
                                    settings.save(JSONObject().put("rendererPlugin", "native"))
                                        .also { cachedPreferences = it }
                                } finally {
                                    preferencesVersion.incrementAndGet()
                                }
                            }
                            deleted
                        }
                        main.post {
                            if (!closed) {
                                emit()
                                reply(result)
                            }
                        }
                    }
                }
                return
            }
            "retry" -> {
                val action = retry
                if (action == null) reply(Result.failure(IllegalStateException("没有可重试的任务")))
                else {
                    action()
                    reply(Result.success(true))
                }
                return
            }
        }
        if (name in setOf("download", "store.steam.download", "store.gog.download", "workshop.download")) {
            startDownload(name, params, reply)
            return
        }
        if (busy && name == "launch.check" && !gameRunning()) {
            val token = AtomicBoolean(false)
            val canStart = synchronized(downloadGate) {
                if (data.optBoolean("androidNeedsInitialization") || !canLaunchDuringTransfer || concurrentLaunch != null || handedOff) false
                else {
                    concurrentLaunch = token
                    true
                }
            }
            if (canStart) {
                launchWorker.execute {
                    val result = runCatching { checkLaunch(params) { token.get() || closed } }
                    main.post {
                        try {
                            if (!closed) reply(if (token.get()) Result.failure(IllegalStateException("启动已取消")) else result)
                        } finally {
                            concurrentLaunch = null
                            launchStage = null
                            if (!closed) emit()
                        }
                    }
                }
                return
            }
        }
        if (busy && !(name in setOf("terraria.mobile.use", "terraria.mobile.convert") && terrariaResourceReady)) {
            if (name == "state" || name == "refresh") reply(Result.success(snapshot()))
            else reply(Result.failure(IllegalStateException("已有任务正在执行，请等待或取消")))
            return
        }
        if (
            name in
                setOf(
                    "versions.select",
                    "versions.uninstall",
                    "instances.create",
                    "instances.select",
                    "instances.rename",
                    "instances.archive",
                    "instances.delete",
                    "saves.manage",
                    "backups.create",
                    "backups.list",
                    "backups.restore",
                    "backups.import",
                    "backups.export",
                    "backups.exportCurrent",
                    "backups.delete",
                    "mods.delete",
                    "textures.manage",
                    "patches.configure",
                    "patches.toggle",
                    "patches.delete",
                    "runtime.download10",
                    "runtime.download11",
                    "controls.save",
                    "controls.packs.save",
                    "controls.packs.apply",
                    "storage.enable",
                    "launch.check",
                    "terraria.mobile.use",
                    "terraria.mobile.convert",
                    "terraria.select",
                    "terraria.uninstall",
                ) && gameRunning()
        ) {
            reply(Result.failure(IllegalStateException("游戏正在运行，请返回并关闭游戏后修改安装或模组")))
            return
        }
        execute(name, { request(name, params, {}) }, reply) { cancelled ->
            when (name) {
                "runtime.download10" -> {
                    checkDownloadNetwork()
                    val hadAnyRuntime = AssetBootstrap.anyRuntimeAvailable(context)
                    AssetBootstrap.downloadNet10(context, cancelled, ::progress)
                    if (params.optBoolean("selectAfterInstall", !hadAnyRuntime)) {
                        saveSelectedDotnetRuntime("10")
                    }
                    true
                }
                "runtime.download11" -> {
                    checkDownloadNetwork()
                    val hadAnyRuntime = AssetBootstrap.anyRuntimeAvailable(context)
                    AssetBootstrap.downloadNet11(context, cancelled, ::progress)
                    if (params.optBoolean("selectAfterInstall", !hadAnyRuntime)) {
                        saveSelectedDotnetRuntime("11")
                    }
                    true
                }
                "modDevelopment.download" -> {
                    checkDownloadNetwork()
                    modDevelopment.install(context.cacheDir, cancelled, ::progress)
                    true
                }
                "instances.create" -> {
                    val preferences = settings.read()
                    val scoped = JSONObject()
                    for (key in LauncherSettings.INSTANCE_FIELDS) if (preferences.has(key)) scoped.put(key, preferences.get(key))
                    val version = instances.versionId()
                        ?: installer.installedVersions().firstOrNull { it.active && it.available }?.id
                    instances.create(params.getString("name"), version, scoped)
                }
                "instances.select" -> { instances.select(params.getString("id")); true }
                "instances.rename" -> { instances.rename(params.getString("id"), params.getString("name")); true }
                "instances.archive" -> { instances.archive(params.getString("id"), params.getBoolean("archived")); true }
                "instances.delete" -> { instances.delete(params.getString("id")); true }
                "backups.list" -> backups.list()
                "saves.manage" -> {
                    check(instances.activeId() == params.getString("instance")) { "当前实例已更改，请刷新后重试。" }
                    val game = installer.compilerRoot(instances.versionId()) ?: error("请先安装 tModLoader。")
                    val dataRoot = gameStorage.userData()
                    val player = params.getBoolean("player")
                    val args = JSONObject(params.toString()).put("game", game.absolutePath).put("root", dataRoot.absolutePath)
                    val legacy = context.getSharedPreferences(if (player) "favorite_players" else "favorite_worlds", Context.MODE_PRIVATE)
                    val oldStars = if (params.getString("action") == "list") legacy.all.filterValues { it == true }.keys else emptySet()
                    args.remove("legacyStars")
                    if (oldStars.isNotEmpty()) args.put("legacyStars", JSONArray(oldStars))
                    args.put("language", settings.localizedContext().resources.configuration.locales[0].language)
                    if (args.has("artStage")) {
                        val art = File(args.getString("artStage")).canonicalFile
                        require(art.parentFile == context.cacheDir.canonicalFile && art.name.startsWith("save-art-") && art.isDirectory)
                        args.put("artStage", art.absolutePath)
                    }
                    val isMap = !player && args.getString("action") == "details"
                    if (args.getString("action") == "import" || isMap) {
                        val stage = File(args.getString("stage")).canonicalFile
                        require(stage.parentFile == context.cacheDir.canonicalFile && stage.name.startsWith(if (isMap) "save-map-" else "save-import-") && stage.isDirectory)
                    }
                    backups.withSaveAccess { root ->
                        runCatching {
                            val processes = context.getSystemService(android.app.ActivityManager::class.java)?.runningAppProcesses
                            check(processes != null && processes.none {
                                it.processName == "${context.packageName}:game" || it.processName == "${context.packageName}:server"
                            } && !handedOff && concurrentLaunch == null) { "请先关闭游戏和服务器，再管理存档。" }
                            check(root.toFile().canonicalFile == dataRoot.canonicalFile && instances.activeId() == params.getString("instance"))
                            val result = stores.request("saves.manage", args) as JSONObject
                            result.optJSONArray("migratedStars")?.let { keys ->
                                val edit = legacy.edit()
                                for (i in 0 until keys.length()) edit.remove(keys.getString(i))
                                edit.apply()
                            }
                            if (result.has("groups")) result.put("horizontal", mobileControls.snapshot().optString("HotbarOrientation") in listOf("Horizontal", "1"))
                            result.put("artRoot", currentInstallation()?.contentRoot?.absolutePath)
                            result
                        }
                    }.getOrThrow()
                }
                "backups.create" -> backups.create(cancelled)
                "backups.delete" -> { backups.delete(params.getString("id")); true }
                "backups.restore" -> backups.restore(params.getString("id"), cancelled)
                "backups.import" -> {
                    val selected = fileBrowser.repository().selection("backup-import", params.getJSONArray("files"))
                    val count = backups.importSelection(selected, cancelled)
                    JSONObject().put("files", count)
                }
                "backups.exportCurrent" -> {
                    val directory = fileBrowser.repository().exportDirectory(params.getString("root"), params.getString("path"))
                    val saved = backups.exportToDirectory(directory, cancelled)
                    JSONObject().put("name", saved.name).put("path", saved.absolutePath)
                }
                "backups.export" -> {
                    val destination = fileBrowser.repository().resolve(params.getString("root"), params.getString("path"), true)
                    val filename = params.getString("name")
                    require(filename.length in 1..128 && filename.endsWith(".zip", true) &&
                        filename.none { it.code < 32 || it in "\\/:*?\"<>|" } && !filename.startsWith('.') && !filename.endsWith(' ')) { "请输入有效的 ZIP 文件名" }
                    val target = File(destination, filename)
                    val source = backups.archive(params.getString("id"))
                    java.nio.file.Files.newOutputStream(target.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW).use { output ->
                        try {
                            source.inputStream().use { input ->
                                val buffer = ByteArray(128 * 1024)
                                while (true) {
                                    check(!cancelled()) { "导出已取消" }
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                }
                            }
                        } catch (failure: Throwable) { target.delete(); throw failure }
                    }
                    true
                }
                "controls.save" -> mobileControls.save(params)
                "controls.packs.save" -> controlPacks.save(params, mobileControls)
                "controls.packs.apply" -> controlPacks.apply(params.getString("id"), mobileControls)
                "controls.packs.import" -> {
                    val source = fileBrowser.repository().selection("control-layout", JSONArray().put(params)).single()
                    source.inputStream().use { controlPacks.import(it, mobileControls, source.name) }
                }
                "controls.packs.export" -> {
                    val folder = fileBrowser.repository().resolve(params.getString("root"), params.optString("path"), true)
                    val source = controlPacks.forExport(params.getString("id"), mobileControls)
                    val name = ControlLayoutArchive.filename(params.getString("name"))
                    val target = File(folder, name)
                    require(target.createNewFile()) { "同名文件已存在，请更换名称" }
                    try {
                        source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                    } catch (failure: Throwable) {
                        target.delete()
                        throw failure
                    }
                    JSONObject().put("completed", true).put("path", target.absolutePath)
                }
                "controls.packs.delete" -> controlPacks.delete(params.getString("id"), mobileControls)
                "store.status",
                "store.steam.login",
                "store.steam.guard",
                "store.steam.reconnect",
                "store.steam.probe",
                "store.steam.verify",
                "store.steam.logout",
                "store.gog.auth",
                "store.gog.login",
                "store.gog.logout" ->
                    stores.request(name.removePrefix("store."), params, cancelled, ::progress)
                "state", "refresh" -> null
                "versions.select" -> {
                    val id = params.getString("id")
                    require(installer.installedVersions().any { it.id == id && it.available }) { "所选版本不可用" }
                    if (instances.activeId() == GameInstances.DEFAULT) installer.selectVersion(id)
                    else instances.setVersion(id)
                    true
                }
                "versions.uninstall" -> {
                    val selected = instances.versionId()
                    installer.uninstallVersion(params.getString("id"), cancelled, ::progress)
                    if (selected == params.getString("id")) {
                        instances.setVersion(installer.installedVersions().firstOrNull { it.active && it.available }?.id
                            ?: installer.installedVersions().firstOrNull { it.available }?.id)
                    }
                    true
                }
                "mods.enable" -> {
                    try {
                        mods.setEnabled(
                            params.getJSONArray("ids").strings().toSet(),
                            params.getBoolean("enabled"),
                        )
                        true
                    } catch (missing: ModRepository.MissingDependencies) {
                        JSONObject().put("missingDependencies", JSONObject(missing.versions))
                    }
                }
                "textures.manage" -> {
                    check(params.getString("instance") == instances.activeId()) { "实例已切换，请刷新列表" }
                    app.com.tmlpocket.feature.mods.DownloadedTextures(gameStorage.userData()).manage(
                        params.getString("file"), params.getBoolean("archived"), params.getString("action"),
                    )
                }
                "mods.delete" -> {
                    mods.delete(params.getString("id"))
                    true
                }
                "mods.configs.save" -> {
                    check(!gameRunning()) { "游戏正在运行，请先关闭游戏再保存模组配置" }
                    app.com.tmlpocket.feature.mods.ModConfigRepository.save(
                        gameStorage.userData(),
                        params.getString("file"),
                        params.getString("content"),
                    )
                }
                "mods.configs.reset" -> {
                    check(!gameRunning()) { "游戏正在运行，请先关闭游戏再重置模组配置" }
                    app.com.tmlpocket.feature.mods.ModConfigRepository.reset(
                        gameStorage.userData(),
                        params.getString("file"),
                    )
                }
                "steam.cloud.import" -> {
                    check(!gameRunning()) { "游戏正在运行，请先关闭游戏再导入 Steam 云存档" }
                    importSteamCloudFiles(params.getJSONArray("files"), cancelled)
                }
                "packs.save" -> {
                    val name = params.getString("name")
                    val ids = params.optJSONArray("mods")
                    if (ids == null) mods.savePack(name)
                    else mods.savePack(name, (0 until ids.length()).map { ids.getString(it) })
                }
                "packs.apply" -> {
                    mods.applyPack(params.getString("name"))
                    true
                }
                "packs.delete" -> {
                    mods.deletePack(params.getString("name"))
                    true
                }
                "packs.export" -> mods.packs()
                "patches.configure" -> {
                    check(params.getString("instance") == instances.activeId()) { "Instance has changed" }
                    val id = params.getString("id")
                    val revision = params.optString("revision")
                    if (params.has("arguments")) patches.configureArguments(id, revision, params.getJSONArray("arguments"))
                    else patches.configure(id, revision, params.getJSONObject("values"))
                    true
                }
                "patches.toggle" -> {
                    if (params.getBoolean("enabled") && params.getString("id").startsWith("code:") && !modDevelopment.installed) {
                        val feature = patches.code.list().single { it.getString("id") == params.getString("id") }
                        require(feature.getString("revision") == params.optString("revision")) { "Review the imported patch before enabling it" }
                        if (feature.getJSONArray("sources").length() > 0) {
                            checkDownloadNetwork()
                            modDevelopment.install(context.cacheDir, cancelled, ::progress)
                        }
                    }
                    patches.toggle(
                        params.getString("id"),
                        params.getBoolean("enabled"),
                        installer.packageStatus(PackageKind.TMODLOADER, instances.versionId()),
                        params.optString("revision"),
                    )
                    true
                }
                "patches.delete" -> {
                    patches.delete(params.getString("id"))
                    true
                }
                "storage.enable" -> {
                    progress("正在准备共享游戏目录…", -1)
                    gameStorage.enableShared(cancelled)
                    gameStorage.preparePackages(cancelled, ::progress)
                    storage()
                }
                "cache.clear" -> {
                    // Only launcher-owned temporary files; never WebView data, saves or mods.
                    context.cacheDir
                        .listFiles()
                        ?.filter {
                            it.isFile &&
                                (it.name.startsWith("package-") ||
                                    it.name.startsWith("tml-") ||
                                    it.name.startsWith("workshop-"))
                        }
                        ?.forEach { check(it.delete()) { "无法清理 ${it.name}" } }
                    releaseCacheFiles().forEach { check(it.delete()) { "无法清理 ${it.name}" } }
                    storage()
                }
                "logs" -> JSONObject().put("text", GameCrashReports.readLogs(context))
                "terraria.select" -> {
                    installer.selectTerraria(TerrariaSource.fromId(params.getString("source")))
                    true
                }
                "terraria.uninstall" -> {
                    val source = TerrariaSource.fromId(params.getString("source"))
                    installer.uninstallTerraria(source, cancelled, ::progress)
                    if (source == TerrariaSource.ANDROID) MobileTerrariaConverter.clearTextureCache(context)
                    true
                }
                "terraria.mobile.use", "terraria.mobile.convert" -> {
                    val packageName = params.optString("packageName").takeIf { it.isNotBlank() }
                    val info = MobileTerrariaPackage.requireInstalled(context, packageName)
                    installer.selectMobilePackage(info.packageName)
                    true
                }
                "launch.check" -> checkLaunch(params, cancelled)
                else -> error("未知启动器操作：$name")
            }
        }
    }

    private data class StagedDownload(val path: File, val install: () -> Any)
    private val downloadInstallLock = java.util.concurrent.locks.ReentrantLock(true)

    private fun startDownload(name: String, params: JSONObject, reply: (Result<Any>) -> Unit) {
        val accepted = runCatching {
            check(downloadAdmissionOpen) { "已有任务正在执行，请等待或取消" }
            val id = params.getLong("taskId")
            val contentKey = when (name) {
                "workshop.download" -> "${params.getInt("appId")}:${params.optString("id", params.optString("expectedMod"))}"
                "store.steam.download" -> "steam"
                else -> params.getString("id")
            }
            check(id > 0 && id !in downloads && downloads.values.none { it.method == name && it.contentKey == contentKey }) {
                "下载任务已存在"
            }
            if (name != "workshop.download") check(!gameRunning()) { "游戏正在运行，请返回并关闭游戏后修改安装或模组" }
            ActiveDownload(id, name, contentKey)
        }
        val task = accepted.getOrElse { reply(Result.failure(it)); return }
        downloads[task.id] = task
        method = "downloads"
        error = null
        retry = null
        emit()
        downloadWorker.execute {
            val cancelled = { task.cancelled || closed || Thread.currentThread().isInterrupted }
            val report = { text: String, value: Int -> downloadProgress(task, text, value) }
            val result = runCatching {
                checkDownloadNetwork()
                val staged = stageDownload(task.method, params, cancelled, report)
                try {
                    // Close launch admission before inspecting the game process or touching live files.
                    synchronized(downloadGate) { task.waitingForInstall = true }
                    val waitingForGame = concurrentLaunch != null || handedOff || gameRunning()
                    report(if (waitingForGame) "下载已完成，退出游戏后自动安装" else "下载已完成，等待安装…", 100)
                    while (concurrentLaunch != null || handedOff || gameRunning()) {
                        if (cancelled()) throw InterruptedIOException("已取消")
                        Thread.sleep(300)
                    }
                    while (!downloadInstallLock.tryLock(100, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        if (cancelled()) throw InterruptedIOException("已取消")
                    }
                    try {
                        task.beginInstall()
                        report(if (name == "workshop.download") "正在安装工坊内容…" else "正在安装发行包…", -1)
                        if (!gameStorage.sharedEnabled && gameStorage.granted) gameStorage.enableShared(cancelled)
                        gameStorage.preparePackages(cancelled, report)
                        val installed = staged.install()
                        // Post under the install lock so an older scan cannot overwrite a newer one.
                        val (updated, prefsUpdate) = readState()
                        main.post {
                            if (!closed) {
                                data = updated
                                if (preferencesVersion.get() == prefsUpdate.first) cachedPreferences = prefsUpdate.second
                            }
                        }
                        installed
                    } finally {
                        downloadInstallLock.unlock()
                    }
                } finally {
                    if (name != "workshop.download") staged.path.deleteRecursively()
                }
            }
            main.post {
                if (!closed) {
                    downloads.remove(task.id)
                    emit()
                    val failure = result.exceptionOrNull()
                    reply(when {
                        task.cancelled -> Result.failure(InterruptedIOException("操作已取消"))
                        failure != null -> Result.failure(IllegalStateException(failure.message ?: "下载失败，请重试", failure))
                        else -> result
                    })
                }
            }
        }
    }

    private fun downloadProgress(task: ActiveDownload, text: String, value: Int) {
        val now = System.nanoTime()
        if (value in 0..99 && value != 90 && now - task.lastProgressNanos < 100_000_000) return
        task.lastProgressNanos = now
        main.post {
            if (!closed && downloads[task.id] === task && !task.cancelled) {
                task.message = translateProgress(text)
                task.progress = value
                emit()
            }
        }
    }

    private fun stageDownload(name: String, params: JSONObject, cancelled: () -> Boolean,
                              progress: (String, Int) -> Unit): StagedDownload {
        if (name == "download") {
            val key = params.getString("id")
            val source = if (key.startsWith("gitee-")) TmlReleaseSource.GITEE else TmlReleaseSource.GITHUB
            val id = key.removePrefix("gitee-").toLong()
            require(id > 0 && source.key(id) == key) { "无效的发行版标识" }
            val downloadClient = TmlReleaseClient(source)
            val downloadRoot = File(context.filesDir, "downloads")
            java.nio.file.Files.createDirectories(downloadRoot.toPath())
            val record = File(downloadRoot, "release-$key.json")
            val release = (releases[key] ?: if (!record.isFile) downloadClient.release(id, cancelled) else null)?.also {
                ModRepository.write(record, JSONObject()
                    .put("tag", it.tag).put("name", it.name).put("preview", it.preview)
                    .put("url", it.downloadUrl).put("size", it.size)
                    .put("digest", it.digest ?: JSONObject.NULL).toString())
            } ?: run {
                check(record.isFile && record.length() in 1..65536) { "请重新读取官方版本列表" }
                val saved = JSONObject(record.readText())
                TmlRelease(id, saved.getString("tag"), saved.getString("name"),
                    saved.getBoolean("preview"), saved.getString("url"), saved.getLong("size"),
                    if (saved.isNull("digest")) null else saved.getString("digest"))
            }
            val archive = downloadRelease(downloadClient, release, cancelled, progress)
            return StagedDownload(archive) {
                installer.importPackage(PackageKind.TMODLOADER, archive, release.tag, cancelled, progress)
                record.delete()
                true
            }
        }
        if (name != "workshop.download") {
            val steam = name == "store.steam.download"
            val args = if (steam) JSONObject().put("installedContent",
                if (gameStorage.packageRoot.isDirectory) installer.desktopContentForSteamDownload()?.absolutePath else null) else params
            val archive = stores.downloadedArchive(stores.request(name.removePrefix("store."), args, cancelled, progress))
            return StagedDownload(archive) {
                installer.importPackage(PackageKind.TERRARIA, archive, cancelled = cancelled, progress = progress,
                    source = if (steam) TerrariaSource.STEAM else TerrariaSource.GOG, verifiedSteamDownload = steam)
                true
            }
        }
        val result = stores.request(name, params, cancelled, progress) as JSONObject
        val expected = File(context.filesDir, "downloads/workshop-${params.getLong("taskId")}")
        val directory = File(result.getString("directory")).canonicalFile
        require(directory == expected.canonicalFile) { "工坊暂存下载路径无效" }
        return StagedDownload(directory) {
            val file = File(result.getString("file")).canonicalFile
            require(file == File(directory, "payload/content.bin") && file.isFile) { "工坊暂存下载路径无效" }
            val matchesItem = if (params.has("id")) result.getString("id") == params.getString("id")
                else params.getInt("appId") == 1281930 && params.optString("expectedMod").isNotBlank()
            require(result.getInt("appId") == params.getInt("appId") && matchesItem) { "下载的工坊项目与请求不一致" }
            val modId = WorkshopContentInstaller(gameStorage.userData(), mods).install(
                result.getInt("appId"), result.getString("id"), params.optString("title", result.optString("fileName")), file,
                instances.versionId()?.let { id -> installer.installedVersions().find { it.id == id }?.version }
                    ?: installer.packageStatus(PackageKind.TMODLOADER),
                params.optString("expectedMod").ifEmpty { null }, params.optString("expectedVersion").ifEmpty { null },
                params.optString("minimumVersion").ifEmpty { null }, params.optJSONObject("localRevision"),
            )
            directory.deleteRecursively()
            JSONObject().put("modId", modId ?: JSONObject.NULL).put("downloadedBytes", result.optLong("downloadedBytes", -1))
        }
    }

    private fun checkLaunch(params: JSONObject, cancelled: () -> Boolean): JSONObject {
        val instance = instances.activeId()
        require(!params.has("instance") || params.getString("instance") == instance) { "当前游戏实例已更改，请重新打开布局编辑器" }
        launchProgress("resources", "正在检查游戏资源…")
        AssetBootstrap.requireInstalledRuntime(context, settings.read().optString("dotnetRuntime"))
        backups.recover()
        val saves = LegacyFavoriteMigration(context, gameStorage)
        for (kind in SaveKind.values()) {
            try { saves.migrateFavorites(gameStorage.userData(), kind) }
            catch (e: Exception) { Log.w("tMLPocketLauncher", "Deferred favorite migration for $kind", e) }
        }
        val available = packageStatus()
        if (available.isNull("terraria")) {
            if (installer.terrariaSource() == TerrariaSource.ANDROID) return JSONObject().put("missingTerrariaPe", true)
            error("请检查当前实例选择的 Terraria 资源与 tModLoader 版本")
        }
        if (available.optBoolean("androidNeedsInitialization")) {
            check(!available.isNull("tml")) { "请检查当前实例选择的 Terraria 资源与 tModLoader 版本" }
            launchProgress("resources", "正在准备 Android 版资源…")
            prepareMobileTerraria(cancelled, MobileTerrariaPackage.requireInstalled(context, available.getString("androidPackage")))
        }
        var installed =
            currentInstallation() ?: error("请检查当前实例选择的 Terraria 资源与 tModLoader 版本")
        if (installed.terrariaSource == TerrariaSource.ANDROID) {
            launchProgress("resources", "正在检查手机版触控资源…")
            try {
                val info = MobileTerrariaPackage.requireInstalled(context, installer.mobileTerrariaPackageName())
                val fingerprint = MobileTerrariaPackage.fingerprint(info)
                // Old full-XNB imports remain usable until the installed Android game changes.
                val sourceUpdated = installed.mobileApk?.substringBeforeLast(':')?.let {
                    it != fingerprint.substringBeforeLast(':')
                } == true
                if (sourceUpdated || MobileTerrariaConverter.needsProfileRefresh(context, installed.terrariaRoot, fingerprint) ||
                    MobileTerrariaPackage.completeControlArt(context, installed.terrariaRoot) == null) {
                    prepareMobileTerraria(cancelled, info)
                    installed = currentInstallation() ?: error("请检查当前实例选择的 Terraria 资源与 tModLoader 版本")
                }
                MobileTerrariaPackage.requireLaunchArt(
                    settings.localizedContext(), installed, installer
                )
            } catch (_: MobileTerrariaPackage.NotInstalled) {
                return JSONObject().put("missingTerrariaPe", true)
            }
        }
        if (installed.requiresSteamVerification) {
            launchProgress("ownership", "正在通过 Steam 验证 Terraria 所有权…")
            check(stores.request("steam.verify", JSONObject(), cancelled) == true) {
                "Steam 未能确认 Terraria 所有权，请登录拥有游戏的账户后重试"
            }
            installed.legacySteamTransaction?.let(installer::rememberLegacySteamVerification)
        }
        check(!cancelled()) { "启动已取消" }
        launchProgress("controls", "正在准备触控布局与启动参数…")
        controlPacks.prepareBundled(mobileControls)
        val preferences = settings.read()
        val renderer = preferences.optString("rendererPlugin", "native")
        val engine = Fna3dVersion.forLaunch(preferences.optString("fna3dVersion"), renderer, rendererOptions)
        val args =
            preferences.optJSONArray("launchArguments")?.strings().orEmpty() +
                patches.arguments(installed.version) { mods.list() }
        PatchRepository.validateArguments(args)
        check(!cancelled()) { "启动已取消" }
        val pack = params.optString("packId")
        val active = mobileControls.snapshot().optString(MobileControlsSettings.ACTIVE_PACK)
        if (pack.isNotEmpty() && active != pack) {
            require(params.optBoolean("applyPack")) { "当前布局包已更改，请重新打开布局编辑器" }
            controlPacks.apply(pack, mobileControls)
        }
        launchProgress("handoff", "正在进入游戏…")
        return JSONObject().put("arguments", JSONArray(args)).put("version", installed.version)
            .put("rendererPlugin", renderer).put("fna3dVersion", engine.id)
            .put("backgroundModLoading", preferences.optBoolean("backgroundModLoading"))
            .put("instance", instance).put("packId", pack.ifEmpty { active })
            .put("modsDir", File(gameStorage.userData(), "Mods").absolutePath)
    }

    fun controlPackShare(id: String, reply: (Result<Uri>) -> Unit) {
        if (!closed) filesWorker.execute {
            val result = runCatching {
                val file = controlPacks.forExport(id, mobileControls)
                val name = java.util.zip.ZipFile(file).use(ControlLayoutArchive::manifest).name
                val filename = ControlLayoutArchive.filename(name)
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.controlpacks", file, filename)
            }
            main.post { if (!closed) reply(result) }
        }
    }

    fun importUris(kind: String, uris: List<Uri>, reply: (Result<Any>) -> Unit) {
        val terrariaImport = kind in setOf("terraria", "terraria-steam", "terraria-gog")
        if (busy && !(terrariaImport && terrariaResourceReady)) {
            reply(Result.failure(IllegalStateException("已有任务正在执行")))
            return
        }
        if (kind != "pack" && gameRunning()) {
            reply(Result.failure(IllegalStateException("游戏正在运行，请关闭游戏后导入")))
            return
        }
        execute("import", { importUris(kind, uris, {}) }, reply) { cancelled ->
            require(
                uris.size in 1..100 &&
                    kind in
                        setOf(
                            "terraria",
                            "terraria-steam",
                            "terraria-gog",
                            "vulkan-driver",
                            "tml",
                            "mod",
                            "texture",
                            "patch",
                            "pack",
                        )
            ) {
                "不支持的导入类型"
            }
            val importedMods = linkedSetOf<String>()
            uris.forEachIndexed { index, uri ->
                progress("正在读取文件 ${index + 1} / ${uris.size}…", -1)
                val file = if (kind == "mod") mods.createImportTemp()
                    else File.createTempFile("package-", ".import", context.cacheDir)
                try {
                    val limit =
                        when (kind) {
                            "mod", "texture" -> 1024L * 1024 * 1024
                            "vulkan-driver" -> ImportedVulkanDrivers.MAX_BYTES
                            "patch" -> 16L * 1024 * 1024
                            "pack" -> 1024L * 1024
                            else -> 8L * 1024 * 1024 * 1024
                        }
                    if (uri.scheme == "file") {
                        val sourceFile = File(requireNotNull(uri.path))
                        val rootSelection = fileBrowser.repository()
                        val valid = rootSelection.roots()
                        check(
                            (0 until valid.length()).any { index ->
                                val root = valid.getJSONObject(index)
                                val base = File(root.getString("path")).canonicalFile
                                val path = sourceFile.canonicalFile.toPath()
                                path.startsWith(base.toPath()) &&
                                    runCatching {
                                            rootSelection.resolve(
                                                root.getString("id"),
                                                base
                                                    .toPath()
                                                    .relativize(path)
                                                    .toString()
                                                    .replace('\\', '/'),
                                            )
                                        }
                                        .isSuccess
                            }
                        ) {
                            "所选文件不可访问，请重新选择"
                        }
                    }
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var copied = 0L
                            while (true) {
                                if (cancelled()) throw InterruptedIOException("已取消")
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                require(copied <= limit) { "文件超过导入上限" }
                                output.write(buffer, 0, count)
                            }
                        }
                    } ?: error("无法读取所选文件")
                    when (kind) {
                        "terraria",
                        "terraria-steam",
                        "tml" ->
                            installer.importPackage(
                                if (kind == "tml") PackageKind.TMODLOADER else PackageKind.TERRARIA,
                                file,
                                cancelled = cancelled,
                                progress = ::progress,
                            )
                        "terraria-gog" -> {
                            val archive = stores.importGog(file, cancelled, ::progress)
                            try {
                                installer.importPackage(
                                    PackageKind.TERRARIA,
                                    archive,
                                    cancelled = cancelled,
                                    progress = ::progress,
                                    source = TerrariaSource.GOG,
                                )
                            } finally {
                                archive.delete()
                            }
                        }
                        "texture" -> app.com.tmlpocket.feature.mods.DownloadedTextures(gameStorage.userData()).importZip(file)
                        "vulkan-driver" -> {
                            val imported = ImportedVulkanDrivers(context).install(file, cancelled)
                            TurnipDriver.clearCrashFallback(context, imported.id)
                            preferencesVersion.incrementAndGet()
                            try {
                                settings.save(JSONObject().put("vulkanDriver", imported.id)).also { cachedPreferences = it }
                            } finally {
                                preferencesVersion.incrementAndGet()
                            }
                        }
                        "mod" -> mods.importFile(file)
                        "patch" -> {
                            val filename = if (uri.scheme == "file") File(requireNotNull(uri.path)).name else
                                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                    if (it.moveToFirst()) it.getString(0) else null
                                }
                            patches.importFile(file, filename.orEmpty())
                        }
                        "pack" -> {
                            val displayName =
                                (if (uri.scheme == "file") File(requireNotNull(uri.path)).name
                                    else
                                        context.contentResolver
                                            .query(
                                                uri,
                                                arrayOf(
                                                    android.provider.OpenableColumns
                                                        .DISPLAY_NAME
                                                ),
                                                null,
                                                null,
                                                null,
                                            )
                                            ?.use {
                                                if (it.moveToFirst()) it.getString(0) else null
                                            })
                                    ?.substringBeforeLast('.')
                                    ?.take(80) ?: "导入的模组包"
                            importedMods.addAll(mods.importPack(file, displayName).getJSONArray("mods").strings())
                        }
                    }
                } finally {
                    file.delete()
                }
            }
            if (kind == "pack") JSONArray(importedMods) else true
        }
    }

    fun close() {
        observer = null
        closed = true
        cancellation.set(true)
        // Let active sockets observe closed and send their targeted cancellation.
        downloadWorker.shutdown()
        launchWorker.shutdownNow()
        worker.shutdownNow()
        workshopReadWorker.shutdownNow()
        detailsWorker.shutdownNow()
        modUpdateWorker.shutdownNow()
        filesWorker.shutdownNow()
        rendererDownloadWorker.shutdownNow()
    }

    private fun execute(
        name: String,
        again: () -> Unit,
        reply: (Result<Any>) -> Unit,
        action: (cancelled: () -> Boolean) -> Any?,
    ) {
        if (closed) return
        val startedAt = SystemClock.elapsedRealtime()
        Log.i("tMLPocketLauncher", "Operation started: $name")
        operationBusy = true
        method = name
        launchStage = if (name == "launch.check") "resources" else null
        message = "正在处理…"
        percent = -1
        error = null
        retry = null
        lastProgressNanos = 0
        val token = AtomicBoolean(false)
        cancellation = token
        emit()
        var refreshModsOnly = name == "mods.enable" && data.has("activeInstance")
        runWithInstallLock {
            var result = runCatching {
                val cancelled = { token.get() || Thread.currentThread().isInterrupted }
                if (cancelled()) throw InterruptedIOException("操作已取消")
                if (!gameRunning() && !gameStorage.sharedEnabled && gameStorage.granted && name != "storage.enable") {
                    progress("正在准备共享游戏目录…", -1)
                    refreshModsOnly = false
                    gameStorage.enableShared(cancelled)
                }
                if (!refreshModsOnly && !gameRunning() && name != "storage.enable") gameStorage.preparePackages(cancelled, ::progress)
                action(cancelled)
            }
            val refreshed = runCatching {
                when {
                    name == "saves.manage" || concurrentLaunch != null || handedOff -> null
                    refreshModsOnly -> JSONObject().put("mods", mods.list()) to null
                    else -> readState()
                }
            }
            if (refreshed.isFailure && result.isSuccess)
                result = Result.failure(refreshed.exceptionOrNull()!!)
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val operationFailure = result.exceptionOrNull()
            when {
                token.get() -> Log.i("tMLPocketLauncher", "Operation cancelled: $name (${elapsed}ms)")
                operationFailure != null -> {
                    // Exception messages can contain account responses or credentials.
                    // Keep the type and call sites without logging request/response data.
                    val frames = operationFailure.stackTrace.take(12).joinToString("\n    at ")
                    Log.e("tMLPocketLauncher", "Operation failed: $name (${elapsed}ms), ${operationFailure.javaClass.name}\n    at $frames")
                }
                else -> Log.i("tMLPocketLauncher", "Operation completed: $name (${elapsed}ms)")
            }
            main.post {
                if (closed) return@post
                refreshed.getOrNull()?.let { (updated, prefsUpdate) ->
                    if (refreshModsOnly) data.put("mods", updated.getJSONArray("mods"))
                    else data = updated
                    if (prefsUpdate != null && preferencesVersion.get() == prefsUpdate.first) {
                        cachedPreferences = prefsUpdate.second
                    }
                }
                operationBusy = false
                val failure = result.exceptionOrNull()
                error =
                    when {
                        failure != null ->
                            failure.message?.takeIf { it.isNotBlank() }
                                ?: "操作失败（${failure.javaClass.simpleName}）"
                        token.get() && name != "download" -> "操作已取消"
                        else -> null
                    }
                retry =
                    if (
                        error != null &&
                            name != "launch.check" && name != "saves.manage" &&
                            !name.startsWith("store.")
                    )
                        again
                    else null
                message = error ?: "操作完成"
                percent = if (error == null) 100 else -1
                emit()
                reply(
                    if (error == null) Result.success(result.getOrNull() ?: snapshot())
                    else Result.failure(IllegalStateException(error, failure))
                )
            }
        }
    }

    // Keep asset writes, the following scan, and posting its result in the same commit order.
    private fun runWithInstallLock(action: () -> Unit) {
        worker.execute { downloadInstallLock.withLock(action) }
    }

    private fun checkDownloadNetwork() {
        if (settings.read().optBoolean("wifiOnly")) {
            val network = context.getSystemService(android.net.ConnectivityManager::class.java)
            require(network != null && !network.isActiveNetworkMetered) { "已启用仅在 Wi-Fi 下下载，请连接不计费网络或关闭此选项" }
        }
    }

    private fun downloadRelease(client: TmlReleaseClient, release: TmlRelease, cancelled: () -> Boolean,
                                progress: (String, Int) -> Unit): File {
        fun fetch(provider: TmlReleaseClient, item: TmlRelease): File {
            progress("正在从 ${provider.source.label} 下载 ${item.tag}…", 0)
            return provider.download(item, File(context.filesDir, "downloads"), cancelled) { done, total ->
                progress("正在下载 ${item.tag} · ${done / 1048576} MB",
                    if (total > 0) (done * 100 / total).toInt() else -1)
            }
        }
        val asset = java.net.URI(release.downloadUrl)
        require(asset.scheme == "https" && asset.host.equals(java.net.URI(client.source.defaultRelease().downloadUrl).host, ignoreCase = true)) {
            "发行包地址与所选下载源不一致，请刷新版本列表"
        }
        return fetch(client, release)
    }

    private fun saveSelectedDotnetRuntime(major: String) {
        preferencesVersion.incrementAndGet()
        try {
            settings.save(JSONObject().put("dotnetRuntime", major)).also { cachedPreferences = it }
        } finally {
            preferencesVersion.incrementAndGet()
        }
    }

    private fun packageStatus() =
        installer.launcherStatus(instances.versionId(), MobileTerrariaPackage.installedPackages(context))

    private fun readState(): Pair<JSONObject, Pair<Long, JSONObject>> {
        val userData = gameStorage.userData()
        if (!gameRunning()) {
            if (gameStorage.sharedEnabled) instances.ensureModsDirectory(instances.activeId())
            backups.recover()
        }
        if (!gameRunning() && migratedTouchMod != userData) {
            AssetBootstrap.migrateTouchMod(userData)
            migratedTouchMod = userData
        }
        val packages = packageStatus()
        val prefsVersion = preferencesVersion.get()
        val preferences = settings.read()
        val optionalNet10 = DotnetRuntime.NET10 in DotnetRuntime.supported
        val optionalNet11 = DotnetRuntime.NET11_ARM64 in DotnetRuntime.supported
        val net10Installed = optionalNet10 && AssetBootstrap.net10Installed(context)
        val net11Installed = optionalNet11 && AssetBootstrap.net11Installed(context)
        val launcherInstalled = runCatching { context.assets.open("launcher/manifest.json").close() }.isSuccess
        val runtimeAvailability = JSONObject()
        for (runtime in DotnetRuntime.supported) {
            val installed = when (runtime) {
                DotnetRuntime.NET10 -> net10Installed
                DotnetRuntime.NET11_ARM64 -> net11Installed
                else -> AssetBootstrap.isRuntimeAvailable(context, runtime)
            }
            runtimeAvailability.put(runtime.major, launcherInstalled && installed)
        }
        val anyRuntimeInstalled = DotnetRuntime.supported.any { runtimeAvailability.optBoolean(it.major) }
        val state = packages
            .put("net10DownloadSupported", optionalNet10)
            .put("net10Installed", net10Installed)
            .put("net11DownloadSupported", optionalNet11)
            .put("net11Installed", net11Installed)
            .put("anyRuntimeInstalled", anyRuntimeInstalled)
            .put("modDevelopmentInstalled", modDevelopment.installed)
            .put("customVulkanSupported", TurnipDriver.compatible)
            .put("customVulkanDrivers", JSONArray(ImportedVulkanDrivers(context).list().map { driver ->
                JSONObject().put("id", driver.id).put("name", driver.name)
            }))
            .put("instances", instances.list())
            .put("activeInstance", instances.activeId())
            .put("runtimeAvailability", runtimeAvailability)
            .put("mods", mods.list())
            .put("packs", mods.packs())
            .put("patches", patches.list())
            .put("engineEffects", EngineEffectsConfig.read(userData, recommendedEngineTier()))
            .put("appVersion", app.com.tmlpocket.BuildConfig.VERSION_NAME)
            .put("discordPresenceAvailable", app.com.tmlpocket.BuildConfig.DISCORD_APP_ID != 0L)
        return state to (prefsVersion to preferences)
    }

    private fun prepareMobileTerraria(cancelled: () -> Boolean, info: PackageInfo) {
        val target = MobileTerrariaPackage.TARGET_TML
        val fingerprint = MobileTerrariaPackage.fingerprint(info)
        if (!installer.mobileTerrariaIsCurrent(context, fingerprint, target)) {
            installer.installMobileTerraria(
                info.versionName.orEmpty().ifBlank { info.longVersionCode.toString() },
                fingerprint,
                target,
                info.packageName,
                cancelled,
                ::progress,
            ) { destination ->
                MobileTerrariaConverter.convertInstalled(context, destination, info.packageName) { stage, current, total ->
                    if (cancelled()) return@convertInstalled false
                    val (label, value) = when (stage) {
                        "extract" -> "正在提取 Terraria PE 资源…" to 0
                        "assets" -> "正在准备字体和音效（$current/$total）…" to (5 + current * 55 / total)
                        "music" -> "正在准备音乐（$current/$total）…" to (60 + current * 29 / total)
                        else -> "正在校验 Android 版资源…" to 90
                    }
                    progress(label, value)
                    true
                }
                check(MobileTerrariaPackage.fingerprint(MobileTerrariaPackage.requireInstalled(context, info.packageName)) == fingerprint) {
                    "准备期间 Android 版已更新，请重试"
                }
            }
        }
        check(!cancelled()) { "资源准备已取消" }
        installer.selectTerraria(TerrariaSource.ANDROID)
    }

    private fun releaseCacheFiles(): List<File> =
        File(context.filesDir, "downloads").listFiles().orEmpty().filter {
            it.isFile && (it.name.startsWith("tml-") || it.name.startsWith("release-"))
        }

    private fun storage(): JSONObject {
        val root = if (gameStorage.sharedEnabled) gameStorage.sharedRoot else context.filesDir
        val userData = runCatching { gameStorage.userData() }.getOrDefault(File(root, "userdata"))
        return JSONObject()
            .put("games", File(gameStorage.packageRoot, "games").absolutePath)
            .put("userdata", userData.absolutePath)
            .put("mods", File(userData, "Mods").absolutePath)
            .put("cache", context.cacheDir.absolutePath)
            .put("availableBytes", root.usableSpace)
            .put("shared", gameStorage.sharedEnabled)
            .put("storageGranted", gameStorage.granted)
            .put("sharedExists", gameStorage.sharedExists)
            .put("sharedRoot", gameStorage.sharedRoot.absolutePath)
            .put(
                "cacheBytes",
                (context.cacheDir
                    .listFiles()
                    ?.filter {
                        it.isFile &&
                            (it.name.startsWith("package-") ||
                                it.name.startsWith("tml-") ||
                                it.name.startsWith("workshop-"))
                    }
                    ?.sumOf { it.length() } ?: 0L) + releaseCacheFiles().sumOf { it.length() },
            )
    }

    private fun launchProgress(stage: String, text: String) {
        Log.i("tMLPocketLauncher", "Game launch stage: $stage")
        main.post {
            if (!closed) {
                launchStage = stage
                launchMessage = text
                if (method == "launch.check") {
                    message = text
                    percent = -1
                }
                emit()
            }
        }
    }

    private fun progress(text: String, value: Int) {
        val now = System.nanoTime()
        val finalWorkshopBytes = value == 90 && text.startsWith("正在下载工坊内容 · ")
        if (value != 100 && !finalWorkshopBytes && now - lastProgressNanos < 100_000_000) return
        lastProgressNanos = now
        val translated = translateProgress(text)
        main.post {
            if (!closed) {
                message = translated
                if (method == "launch.check") launchMessage = translated
                percent = value
                emit()
            }
        }
    }

    private fun translateProgress(text: String) = when {
        text == "Extracting package" -> "正在解压发行包…"
        text.startsWith("Extracting ") -> "正在解压：${text.removePrefix("Extracting ")}"
        text == "Validating package" -> "正在校验发行包…"
        text == "Installing package" -> "正在安装发行包…"
        text == "Package installed" -> "发行包已安装。"
        else -> text
    }

    private fun emit() {
        observer?.invoke(snapshot())
    }

    private fun rendererOptionsJson(): JSONArray {
        val result = JSONArray()
            .put(JSONObject().put("identity", "native").put("packageName", "").put("packageVersion", "").put("rendererId", "native").put("displayName", "系统原生 OpenGL ES 3").put("description", "").put("backend", "native"))
            .put(JSONObject().put("identity", RendererSelection.VULKAN).put("packageName", "").put("packageVersion", "").put("rendererId", RendererSelection.VULKAN).put("displayName", "SDL GPU · Vulkan").put("description", "SDL2-compat + SDL3 GPU").put("backend", "vulkan"))
        rendererOptions.forEach { option ->
            result.put(JSONObject()
                .put("identity", option.identity)
                .put("packageName", option.packageName)
                .put("packageVersion", option.packageVersionName ?: "")
                .put("rendererId", option.rendererId)
                .put("displayName", option.displayName)
                .put("description", option.description)
                .put("backend", option.backend.id))
        }
        return result
    }

    private fun rendererPluginsCatalogJson(preferences: JSONObject): JSONArray {
        val selectedIdentity = preferences.optString("rendererPlugin", "native")
        val externalPkgs = externalRendererPackages
        val downloadedPkgs = downloadedRendererPackages
        val discoveredById = rendererOptions.associateBy { it.rendererId.lowercase() }
        val result = JSONArray()
        remoteRendererCatalog.forEach { plugin ->
            val discovered = discoveredById[plugin.id.lowercase()]
            val pkg = discovered?.packageName ?: plugin.packageName
            val identity = discovered?.identity ?: "$pkg:${plugin.id}"
            val progressVal = rendererDownloadProgress[plugin.id]
            result.put(
                JSONObject()
                    .put("id", plugin.id)
                    .put("name", plugin.name)
                    .put("packageName", pkg)
                    .put("identity", identity)
                    .put("tag", plugin.tag)
                    .put("sizeBytes", plugin.sizeBytes)
                    .put("note", plugin.note)
                    .put("installed", discovered != null)
                    .put("downloaded", pkg in downloadedPkgs)
                    .put("externalInstalled", pkg in externalPkgs)
                    .put("active", discovered != null && selectedIdentity == discovered.identity)
                    .put("downloading", progressVal != null)
                    .put("progress", progressVal ?: -1),
            )
        }
        return result
    }

    private fun importSteamCloudFiles(files: JSONArray, cancelled: () -> Boolean): JSONObject {
        val userData = gameStorage.userData()
        // Re-evaluate on each import, including after a change of mobile network.
        val mainland = app.com.tmlpocket.feature.releases.isMainlandChina(
            runCatching { context.getSystemService(TelephonyManager::class.java)?.networkCountryIso }.getOrNull(),
            Resources.getSystem().configuration.locales[0].country,
        )
        val stagingRoot = File(context.cacheDir, "steam-cloud-import").apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val backupRoot = File(userData, "CloudBackups/$stamp")
        var imported = 0
        var backedUp = 0
        val errors = JSONArray()
        for (i in 0 until files.length()) {
            if (cancelled()) throw java.io.InterruptedIOException("已取消")
            val entry = files.optJSONObject(i) ?: continue
            val appId = entry.optInt("appId")
            val filename = entry.optString("filename")
            val kind = entry.optString("kind")
            val leaf = File(filename.replace('\\', '/')).name
            val lower = leaf.lowercase(java.util.Locale.ROOT)
            val validExt = lower.endsWith(".wld") || lower.endsWith(".twld") || lower.endsWith(".plr") || lower.endsWith(".tplr")
            if (leaf.isBlank() || leaf == "." || leaf == ".." || !validExt) {
                errors.put("跳过无效文件名：$filename")
                continue
            }
            val subDir = if (kind == "world" || lower.endsWith(".wld") || lower.endsWith(".twld")) "Worlds" else "Players"
            val staged = File(stagingRoot, "${System.nanoTime()}-$leaf")
            try {
                progress("正在导入云存档 (${i + 1}/${files.length()})：$leaf", ((i * 100) / files.length().coerceAtLeast(1)))
                stores.request(
                    "steam.cloud.download",
                    JSONObject()
                        .put("appId", appId)
                        .put("filename", filename)
                        .put("destination", staged.absolutePath)
                        .put("preferCloudProxy", mainland)
                        .put("sha", entry.optString("sha"))
                        .put("url", entry.optString("url")),
                    cancelled,
                )
                val destDir = File(userData, subDir).apply { mkdirs() }
                val dest = File(destDir, leaf)
                if (dest.isFile) {
                    val backupDir = File(backupRoot, subDir).apply { mkdirs() }
                    dest.copyTo(File(backupDir, leaf), overwrite = true)
                    backedUp++
                }
                val tmpDest = File(destDir, ".cloud-${System.nanoTime()}-$leaf.tmp")
                try {
                    staged.copyTo(tmpDest, overwrite = true)
                    if (!tmpDest.renameTo(dest)) {
                        java.nio.file.Files.move(
                            tmpDest.toPath(),
                            dest.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        )
                    }
                } finally {
                    if (tmpDest.exists()) tmpDest.delete()
                }
                imported++
            } catch (err: Throwable) {
                errors.put("$leaf: ${err.message ?: "导入失败"}")
            } finally {
                if (staged.exists()) staged.delete()
            }
        }
        return JSONObject()
            .put("imported", imported)
            .put("backedUp", backedUp)
            .put("backupDir", if (backedUp > 0) backupRoot.absolutePath else "")
            .put("errors", errors)
    }

    private fun gameRunning(): Boolean =
        (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
            .runningAppProcesses
            ?.any { it.processName == context.packageName + ":game" } == true
}
