package app.com.tmlpocket.feature.launcher.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.R
import app.com.tmlpocket.feature.releases.LauncherRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reactive async state holder for all Phase 3 Rust OpenGL ES 3.0 screens:
 * `settings`, `storage`, `about`, `controls`, `logs`, `activity`, and `news`.
 */
internal class RustSettingsState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val uploadThumb: (thumbId: Long, w: Int, h: Int, rgba: ByteArray) -> Unit,
) {
    private val appContext = context.applicationContext
    private val controlsPrefs = appContext.getSharedPreferences("controls-preview", Context.MODE_PRIVATE)
    private val newsPrefs = appContext.getSharedPreferences("launcher-news", Context.MODE_PRIVATE)

    // ---- Settings Workspace local state ----
    var settingsQuery by mutableStateOf("")
    var perfDetailsExpanded by mutableStateOf(false)
    var engineEffectsExpanded by mutableStateOf(false)
    var engineEffectsCustomOpen by mutableStateOf(false)
    var liquidControlsExpanded by mutableStateOf(false)
    var advancedSettingsExpanded by mutableStateOf(false)
    var storagePathsExpanded by mutableStateOf(false)
    var patchesExpanded by mutableStateOf(false)
    var childProcessStatus by mutableStateOf("unknown")
    var liveTotalRamMiB by mutableIntStateOf(0)
    var liveAvailRamMiB by mutableIntStateOf(0)
    var controlsProfile by mutableStateOf<JSONObject?>(null)
    var controlsSaving by mutableStateOf(false)
    var storageInfo by mutableStateOf(JSONObject())
    var wallpaperVideoBusy by mutableStateOf(false)
    var loadingArtworkBusy by mutableStateOf(false)
    private var loadedControlsInstance = ""
    private var loadedStorageKey = ""
    private var rendererCatalogRequested = false

    // ---- Control Pack Library state ----
    var controlListing by mutableStateOf<JSONObject?>(null)
    var controlSelectedId by mutableStateOf("")
    var controlPreview by mutableStateOf<JSONObject?>(null)
    var controlError by mutableStateOf("")
    var controlBusy by mutableStateOf(false)
    var controlLoading by mutableStateOf(false)
    var controlShowBg by mutableStateOf(controlsPrefs.getBoolean("background", false))
    var controlBgThumbId by mutableLongStateOf(0L)
    private var loadedControlPackInstance = ""
    private var bgThumbUploaded = false
    private var listingJob: Job? = null
    private var previewJob: Job? = null
    private var artworkJob: Job? = null
    private var artworkKey = ""
    var controlThumbs by mutableStateOf<Map<Int, Long>>(emptyMap())
        private set

    private fun clearArtwork() {
        artworkJob?.cancel()
        artworkKey = ""
        controlThumbs = emptyMap()
    }

    fun refreshControlArtwork(ui: LauncherUi) {
        val preview = controlPreview ?: return
        val key = controlArtKey(ui)
        if (artworkKey == key) return
        clearArtwork()
        artworkKey = key
        artworkJob = scope.launch {
            try {
                val textures = ui.request("controls.art") as JSONObject
                val images = withContext(Dispatchers.Default) { renderControlThumbnails(preview, textures, key) }
                if (!isActive || key != controlArtKey(ui) || controlPreview !== preview) return@launch
                for (image in images.values) uploadThumb(image.id, image.width, image.height, image.rgba)
                controlThumbs = images.mapValues { it.value.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                artworkKey = ""
                controlError = e.localizedMessage.orEmpty()
            }
        }
    }

    private fun controlArtKey(ui: LauncherUi) = listOf(
        ui.state.optString("activeInstance"), controlSelectedId, ui.preferences.optString("controlTextureSource", "drawn"),
        ui.state.optString("packageRevision"), ui.state.optJSONArray("installedTerraria").objects().any { it.optBoolean("hasPeTextures") },
    ).joinToString(":")

    // ---- Diagnostic Logs state ----
    var logsRawText by mutableStateOf("")
    var logsLoading by mutableStateOf(false)
    var logsFilter by mutableIntStateOf(0) // 0=all, 1=error, 2=warn, 3=info
    private var logsLoadedOnce = false

    // ---- Activity state ----
    var activityFilter by mutableIntStateOf(0) // 0=all, 1=config, 2=task, 3=tip

    // ---- News state ----
    var newsEntries by mutableStateOf<List<JSONObject>?>(null)
    var newsFailed by mutableStateOf(false)
    var newsLoading by mutableStateOf(false)
    private var newsLoadedLocale = ""

    data class LauncherUpdateInfo(
        val tag: String,
        val title: String,
        val notes: String,
        val htmlUrl: String,
        val apkUrl: String,
        val apkName: String,
        val apkSize: Long,
    )

    // ---- In-app Launcher Self-Updater state ----
    var pendingUpdate by mutableStateOf<LauncherUpdateInfo?>(null)
    var updateDownloadActive by mutableStateOf(false)
    var updateDownloadProgress by mutableIntStateOf(-1)
    var updateDownloadStatus by mutableStateOf("")
    var updateDownloadDetail by mutableStateOf("")
    var pendingInstallApk by mutableStateOf<File?>(null)
    private var updateDownloadJob: Job? = null
    private var startupUpdateChecked = false

    // ---- Transient Compose Overlays (Phase 3 specialized dialogs/pickers) ----
    var appearanceSheet by mutableStateOf<String?>(null)
    var overlayRendererPlugins by mutableStateOf(false)
    var overlayCustomResolution by mutableStateOf(false)
    var overlaySpritesheetBg by mutableStateOf<Boolean?>(null)
    var overlayTintDialog by mutableStateOf(false)
    var overlayFlowSettings by mutableStateOf(false)
    var overlayControlNew by mutableStateOf(false)
    var overlayControlFileMode by mutableStateOf<String?>(null) // "import" | "export"
    var overlayNotice by mutableStateOf(false)

    val hasComposeOverlay: Boolean
        get() = appearanceSheet != null || overlayRendererPlugins ||
            overlayCustomResolution ||
            overlaySpritesheetBg != null ||
            overlayTintDialog ||
            overlayFlowSettings ||
            overlayControlNew ||
            overlayControlFileMode != null ||
            overlayNotice

    var thumbRevision by mutableIntStateOf(0)

    fun resetThumbCache() {
        clearArtwork()
        bgThumbUploaded = false
        controlBgThumbId = 0L
    }

    fun toggleControlBg() {
        controlShowBg = !controlShowBg
        controlsPrefs.edit().putBoolean("background", controlShowBg).apply()
        if (controlShowBg) ensureControlWorldBgThumb()
    }

    fun onPageVisible(page: String, ui: LauncherUi) {
        val instance = ui.state.optString("activeInstance")
        when (page) {
            "settings" -> {
                when (ui.settingSection) {
                    "性能与运行", "游戏渲染" -> {
                        refreshLiveMemory()
                        refreshChildProcessLimit(ui)
                        if (!rendererCatalogRequested) {
                            rendererCatalogRequested = true
                            scope.launch { runCatching { ui.request("renderers.catalog", params("force" to false)) } }
                        }
                    }
                    "控制", "触控与输入", "游戏补丁" -> {
                        if (loadedControlsInstance != instance || controlsProfile == null) {
                            loadInputProfile(ui)
                        }
                    }
                    "存储" -> {
                        val skey = "$instance:${ui.state.optBoolean("storageGranted")}"
                        if (loadedStorageKey != skey) loadStorageInfo(ui)
                    }
                }
            }
            "storage" -> {
                val skey = "$instance:${ui.state.optBoolean("storageGranted")}"
                if (loadedStorageKey != skey) loadStorageInfo(ui)
            }
            "controls" -> {
                if (controlShowBg) ensureControlWorldBgThumb()
                if (loadedControlPackInstance != instance || controlListing == null) {
                    loadControlPacks(ui)
                } else {
                    refreshControlArtwork(ui)
                }
            }
            "logs" -> {
                if (!logsLoadedOnce && !logsLoading) loadLogs(ui)
            }
            "news" -> {
                val locale = if (ui.language == "zh") "zh-CN" else "en"
                if (newsLoadedLocale != locale && !newsLoading) loadNews(ui, force = false)
            }
        }
    }

    fun refreshLiveMemory() {
        scope.launch {
            val sample = withContext(Dispatchers.IO) {
                runCatching {
                    val am = appContext.getSystemService(ActivityManager::class.java) ?: return@runCatching null
                    val info = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(info)
                    val mib = 1024L * 1024L
                    val total = (info.totalMem / mib).toInt()
                    if (total > 0) total to (info.availMem / mib).toInt().coerceIn(0, total) else null
                }.getOrNull()
            }
            if (sample != null) {
                liveTotalRamMiB = sample.first
                liveAvailRamMiB = sample.second
            }
        }
    }

    fun refreshChildProcessLimit(ui: LauncherUi) {
        scope.launch {
            childProcessStatus = runCatching { ui.request("system.childProcessLimit").toString() }.getOrDefault("unknown")
        }
    }

    fun loadInputProfile(ui: LauncherUi) {
        val instance = ui.state.optString("activeInstance")
        loadedControlsInstance = instance
        scope.launch {
            try {
                controlsProfile = ui.request("controls.read") as JSONObject
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun toggleInputSetting(ui: LauncherUi, field: String, value: Boolean) {
        if (controlsSaving) return
        controlsSaving = true
        scope.launch {
            try {
                controlsProfile = ui.request("controls.save", params("category" to "controls", "settings" to params(field to value))) as JSONObject
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.notify(e.localizedMessage ?: "Android 操作失败")
            } finally {
                controlsSaving = false
            }
        }
    }

    fun loadStorageInfo(ui: LauncherUi) {
        val instance = ui.state.optString("activeInstance")
        loadedStorageKey = "$instance:${ui.state.optBoolean("storageGranted")}"
        scope.launch {
            try {
                storageInfo = ui.request("storage") as JSONObject
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun enableSharedStorage(ui: LauncherUi) {
        scope.launch {
            ui.libraryCall {
                storageInfo = ui.request("storage.enable") as JSONObject
            }
        }
    }

    fun clearCache(ui: LauncherUi) {
        scope.launch {
            ui.libraryCall {
                storageInfo = ui.request("cache.clear") as JSONObject
                ui.notify("缓存已清理")
            }
        }
    }

    fun loadControlPacks(ui: LauncherUi) {
        val instance = ui.state.optString("activeInstance")
        listingJob?.cancel()
        if (loadedControlPackInstance != instance) {
            previewJob?.cancel()
            clearArtwork()
            controlListing = null
            controlPreview = null
            controlSelectedId = ""
        }
        loadedControlPackInstance = instance
        controlLoading = true
        controlError = ""
        listingJob = scope.launch {
            try {
                val res = ui.request("controls.packs.list") as JSONObject
                if (!isActive || instance != ui.state.optString("activeInstance")) return@launch
                applyControlListing(res, ui)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                controlError = e.localizedMessage.orEmpty()
            } finally {
                if (isActive) controlLoading = false
            }
        }
    }

    fun selectControlPack(ui: LauncherUi, id: String) {
        if (id == controlSelectedId && controlPreview != null) return
        controlSelectedId = id
        loadControlPreview(ui, id)
    }

    fun runControlPackAction(ui: LauncherUi, action: String, args: JSONObject) {
        if (controlBusy || ui.state.optBoolean("busy")) return
        controlBusy = true
        scope.launch {
            try {
                val res = ui.request("controls.packs.$action", args) as JSONObject
                if (res.has("packs")) applyControlListing(res, ui)
                when (action) {
                    "apply" -> ui.notify("布局已应用，下次启动游戏时生效。")
                    "export" -> ui.notify("布局包已导出")
                    "copy" -> ui.notify("布局包文件已复制")
                }
                loadControlPacks(ui)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.notify(e.localizedMessage ?: "操作失败，请刷新后重试。")
            } finally {
                controlBusy = false
            }
        }
    }

    private fun applyControlListing(res: JSONObject, ui: LauncherUi) {
        val ids = res.optJSONArray("packs").objects().map { it.optString("id") }
        val nextSel = listOf(res.optString("selectedId"), controlSelectedId, res.optString("activeId"))
            .firstOrNull { it in ids } ?: ids.firstOrNull().orEmpty()
        controlListing = res
        controlSelectedId = nextSel
        loadControlPreview(ui, nextSel)
    }

    private fun loadControlPreview(ui: LauncherUi, id: String) {
        previewJob?.cancel()
        clearArtwork()
        controlPreview = null
        if (id.isBlank()) return
        previewJob = scope.launch {
            try {
                val preview = ui.request("controls.packs.preview", params("id" to id)) as JSONObject
                if (!isActive || id != controlSelectedId) return@launch
                controlPreview = preview
                refreshControlArtwork(ui)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                controlError = e.localizedMessage.orEmpty()
            }
        }
    }

    private fun ensureControlWorldBgThumb() {
        if (bgThumbUploaded) return
        bgThumbUploaded = true
        scope.launch {
            val payload = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                    val bmp = BitmapFactory.decodeResource(appContext.resources, R.drawable.controls_world_preview, opts) ?: return@runCatching null
                    val maxW = 512
                    val scaled = if (bmp.width > maxW) {
                        val h = (bmp.height * maxW / bmp.width.coerceAtLeast(1)).coerceAtLeast(1)
                        Bitmap.createScaledBitmap(bmp, maxW, h, true).also { if (it !== bmp) bmp.recycle() }
                    } else bmp
                    val rgba = RustUiBridge.bitmapToStraightRgba(scaled, pureWhiteAlpha = false)
                    val w = scaled.width
                    val h = scaled.height
                    scaled.recycle()
                    Triple(w, h, rgba)
                }.getOrNull()
            }
            if (payload != null) {
                val tid = RustLibraryState.thumbHash("controls:world_preview")
                uploadThumb(tid, payload.first, payload.second, payload.third)
                controlBgThumbId = tid
                thumbRevision++
            }
        }
    }

    fun loadLogs(ui: LauncherUi) {
        if (logsLoading) return
        logsLoading = true
        logsLoadedOnce = true
        scope.launch {
            try {
                logsRawText = (ui.request("logs") as JSONObject).optString("text")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logsRawText = e.localizedMessage.orEmpty()
            } finally {
                logsLoading = false
            }
        }
    }

    fun loadNews(ui: LauncherUi, force: Boolean) {
        val locale = if (ui.language == "zh") "zh-CN" else "en"
        if (!force && newsLoading) return
        newsLoadedLocale = locale
        newsLoading = true
        scope.launch {
            val cached = withContext(Dispatchers.IO) {
                newsPrefs.getString(locale, null)?.let { runCatching { parseNewsJson(it) }.getOrNull() }
            }
            if (cached != null && newsEntries == null) newsEntries = cached
            try {
                val fresh = withContext(Dispatchers.IO) {
                    val body = fetchNewsJson(locale)
                    parseNewsJson(body).also { newsPrefs.edit().putString(locale, body).apply() }
                }
                newsEntries = fresh
                newsFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                newsFailed = true
            } finally {
                newsLoading = false
            }
        }
    }

    fun checkLauncherUpdateOnStartup(ui: LauncherUi) {
        if (startupUpdateChecked) return
        val current = ui.state.libraryString("appVersion").ifBlank { BuildConfig.VERSION_NAME }
        if (current.isEmpty()) return
        startupUpdateChecked = true
        checkLauncherUpdate(ui, silent = true)
    }

    fun checkLauncherUpdate(ui: LauncherUi, silent: Boolean = false) {
        val current = ui.state.libraryString("appVersion").ifBlank { BuildConfig.VERSION_NAME }
        if (current.isEmpty()) return
        scope.launch {
            try {
                val info = ui.request("launcher.update") as JSONObject
                val tag = info.optString("tag")
                if (tag.isBlank()) return@launch
                val pub = parseVerParts(tag)
                val cur = parseVerParts(current)
                val cmp = (0 until maxOf(pub.size, cur.size)).asSequence()
                    .map { pub.getOrElse(it) { 0L }.compareTo(cur.getOrElse(it) { 0L }) }
                    .firstOrNull { it != 0 } ?: 0
                if (cmp > 0) {
                    val htmlUrl = info.optString("htmlUrl").ifBlank { LauncherRelease.RELEASES_PAGE }
                    val apkUrl = info.optString("apkUrl")
                    val apkName = info.optString("apkName")
                    val apkSize = info.optLong("apkSize", -1L)
                    val title = info.optString("title", tag).ifBlank { tag }
                    val notes = info.libraryString("notes").trim().ifEmpty { ui.t("此版本未提供更新说明。") }
                    pendingUpdate = LauncherUpdateInfo(
                        tag = tag,
                        title = title,
                        notes = notes,
                        htmlUrl = htmlUrl,
                        apkUrl = apkUrl,
                        apkName = apkName,
                        apkSize = apkSize,
                    )
                    // Avoid interrupting active downloads or higher-priority dialogs during silent startup check.
                    if (silent && (updateDownloadActive || ui.rustLocalModal != null || ui.showRuntimeSetupDialog || ui.runtimeDownloadScreenVisible)) {
                        return@launch
                    }
                    val header = ui.t("当前版本：{current}  →  最新版本：{latest}")
                        .replace("{current}", current)
                        .replace("{latest}", tag)
                    val assetLine = if (apkName.isNotBlank() && apkSize > 0L) {
                        "\n$apkName · ${librarySize(apkSize)}"
                    } else if (apkName.isNotBlank()) {
                        "\n$apkName"
                    } else {
                        ""
                    }
                    ui.rustLocalModal = "updateAvail:${tag}\u001f$header$assetLine\n\n$title\n\n$notes"
                } else if (!silent) {
                    ui.rustLocalModal = "updateLatest:Kindness tML-pocket · $current"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) {
                    ui.rustLocalModal = "updateError:${e.localizedMessage.orEmpty()}"
                }
            }
        }
    }

    fun startLauncherUpdateDownload(ui: LauncherUi, onApkReady: (File) -> Unit) {
        val info = pendingUpdate ?: return
        if (updateDownloadActive) return
        if (info.apkUrl.isBlank()) {
            ui.notify("未在 GitHub Release 中找到适配当前架构的 APK，请前往网页下载。")
            ui.open(info.htmlUrl.ifBlank { LauncherRelease.RELEASES_PAGE })
            return
        }
        val rawName = info.apkName.ifBlank { "tML-Pocket-Launcher-${info.tag}.apk" }
        val safeName = rawName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").let {
            if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk"
        }
        val destFile = File(File(appContext.cacheDir, "launcher-updates"), safeName)

        updateDownloadActive = true
        updateDownloadProgress = -1
        updateDownloadStatus = "${ui.t("正在下载更新")} · ${info.tag}"
        updateDownloadDetail = ui.t("正在连接 GitHub 下载安装包…")

        updateDownloadJob?.cancel()
        updateDownloadJob = scope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    LauncherRelease.downloadApk(
                        url = info.apkUrl,
                        destFile = destFile,
                        onProgress = { done, total ->
                            val effectiveTotal = if (total > 0L) total else info.apkSize
                            val pct = if (effectiveTotal > 0L) {
                                ((done * 100L) / effectiveTotal).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            val detail = if (effectiveTotal > 0L) {
                                "$safeName · ${librarySize(done)} / ${librarySize(effectiveTotal)}"
                            } else {
                                "$safeName · ${librarySize(done)}"
                            }
                            scope.launch(Dispatchers.Main.immediate) {
                                if (updateDownloadActive) {
                                    updateDownloadProgress = pct
                                    updateDownloadDetail = detail
                                }
                            }
                        },
                        isCancelled = { !isActive },
                    )
                }
                updateDownloadActive = false
                updateDownloadProgress = 100
                pendingInstallApk = downloaded
                onApkReady(downloaded)
            } catch (e: CancellationException) {
                updateDownloadActive = false
                ui.notify("已取消更新下载")
                throw e
            } catch (_: InterruptedIOException) {
                updateDownloadActive = false
                ui.notify("已取消更新下载")
            } catch (e: Exception) {
                updateDownloadActive = false
                ui.rustLocalModal = "updateDownloadError:${e.localizedMessage ?: ui.t("下载失败，请重试")}"
            } finally {
                updateDownloadJob = null
            }
        }
    }

    fun cancelLauncherUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        updateDownloadActive = false
    }

    companion object {
        private const val LAUNCHER_SITE = "https://fireworksky.github.io/tML-Pocket-Launcher/"
        private const val NEWS_REFRESH_MS = 60_000L

        private fun parseVerParts(version: String): List<Long> {
            val clean = version.trim().trimStart('v', 'V').substringBefore('-').substringBefore('+')
            return clean.split('.').mapNotNull { it.toLongOrNull() }.ifEmpty { listOf(0L) }
        }

        private fun parseNewsJson(body: String): List<JSONObject> {
            val raw = JSONArray(body)
            val date = Regex("""\d{4}-\d{2}-\d{2}""")
            return List(raw.length()) { index ->
                raw.getJSONObject(index).also { item ->
                    require(date.matches(item.getString("date")))
                    require(listOf("title", "category", "body").all { item.get(it) is String })
                    val links = item.getJSONArray("links")
                    for (i in 0 until links.length()) {
                        val link = links.getJSONObject(i)
                        require(link.get("label") is String && link.getString("url").startsWith("https://", true))
                    }
                }
            }
        }

        private fun fetchNewsJson(locale: String): String {
            val minute = System.currentTimeMillis() / NEWS_REFRESH_MS
            val conn = URL("${LAUNCHER_SITE}news-$locale.json?v=$minute").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 12000
                conn.readTimeout = 12000
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                check(conn.responseCode in 200..299)
                return conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val buf = CharArray(8192)
                    buildString {
                        while (true) {
                            val n = reader.read(buf)
                            if (n == -1) break
                            require(length + n <= 2 * 1024 * 1024)
                            append(buf, 0, n)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
    }
}
