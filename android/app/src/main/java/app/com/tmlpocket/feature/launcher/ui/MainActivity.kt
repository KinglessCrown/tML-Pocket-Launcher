package app.com.tmlpocket.feature.launcher.ui

import app.com.tmlpocket.feature.files.FileBrowserAccess
import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.provider.Settings
import android.provider.DocumentsContract
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.R
import app.com.tmlpocket.feature.game.GameActivity
import app.com.tmlpocket.feature.game.GameHostActivity
import app.com.tmlpocket.feature.game.GameLayoutEditor
import app.com.tmlpocket.feature.game.GameCrashReports
import app.com.tmlpocket.feature.installation.GameStorage
import app.com.tmlpocket.feature.installation.MobileTerrariaChannel
import app.com.tmlpocket.feature.launcher.LauncherController
import app.com.tmlpocket.feature.launcher.LauncherDiagnostics
import app.com.tmlpocket.feature.launcher.LauncherSettings
import app.com.tmlpocket.feature.launcher.LoadingArtwork
import app.com.tmlpocket.feature.launcher.LoadingAudio
import app.com.tmlpocket.feature.launcher.LoadingMusicPlayer
import app.com.tmlpocket.feature.mods.ModRepository.Companion.strings
import app.com.tmlpocket.feature.stores.GogLoginActivity
import app.com.tmlpocket.feature.releases.LauncherRelease
import org.json.JSONArray
import org.json.JSONObject

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.tmod.studio.StudioActivity
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal fun applyLauncherImmersiveMode(window: android.view.Window) {
    if (Build.VERSION.SDK_INT >= 28) {
        val attributes = window.attributes
        attributes.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        window.attributes = attributes
    }
    if (Build.VERSION.SDK_INT >= 30) {
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    } else {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}

private const val WORKSHOP_ACTION = "app.com.tmlpocket.WORKSHOP"

class MainActivity : ComponentActivity() {
    private lateinit var session: LauncherSession
    private lateinit var controller: LauncherController
    private lateinit var ui: LauncherUi
    private val requests = mutableMapOf<String, CancellableContinuation<Any>>()
    private var gogRequestId: String? = null
    private var wallpaperRequestId: String? = null
    private val wallpaper by lazy { WallpaperVideo(applicationContext) }
    private val wallpaperWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val gameStorage by lazy { GameStorage(applicationContext) }
    private var hadFileAccess = false
    private var launchPending = false
    private var returningFromGame = false
    private var launchMusicPlayer: LoadingMusicPlayer? = null
    private val crashWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val updateWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var crashCheckPending = false
    private var pendingCrash by mutableStateOf<GameCrashReports.Report?>(null)
    private var noticeAccepted by mutableStateOf(false)
    private var rustOwnsScreen by mutableStateOf(false)
    private var rustView: RustLauncherView? = null
    private var composeView: ComposeView? = null
    private lateinit var rustLib: RustLibraryState
    private lateinit var rustCfg: RustSettingsState
    private lateinit var rustStore: RustStoreState
    private var gogBrowser: android.webkit.WebView? = null
    private var gogTimeout: kotlinx.coroutines.Job? = null
    private var gogKeyboardTop by androidx.compose.runtime.mutableIntStateOf(0)
    private var activeSearchKey by mutableStateOf("")
    private var inlineSearchEdit: EditText? = null
    private var inlineSearchSyncing = false
    private var inlineSearchOpenedAtMs = 0L
    private var inlineSearchOnChange: ((String) -> Unit)? = null
    private var inlineSearchOnSubmit: (() -> Unit)? = null
    private var workshopSearchDebounceJob: Job? = null
    private var saveImportTarget: Pair<String, String>? = null
    private val savePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val target = saveImportTarget
        saveImportTarget = null
        if (target != null && uris.isNotEmpty() && ::rustLib.isInitialized && target == rustLib.saves.target) {
            rustLib.saves.run(ui, "import", uris = uris)
        }
    }
    private val saveTreePicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val target = saveImportTarget
        saveImportTarget = null
        if (target != null && uri != null && ::rustLib.isInitialized && target == rustLib.saves.target) {
            rustLib.saves.run(ui, "import", tree = uri)
        }
    }
    private val modProjectTreePicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && ::rustStore.isInitialized) rustStore.importModProjectTree(ui, uri)
    }
    private val studioLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (::rustStore.isInitialized && ui.page == "mod-projects") rustStore.reloadModProjects(ui)
    }
    private val loadingAnimPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ::rustCfg.isInitialized) importLoadingArtworkFromRust(uri, background = false)
    }
    private val loadingBgPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ::rustCfg.isInitialized) importLoadingArtworkFromRust(uri, background = true)
    }
    private val wallpaperImagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importWallpaperImageFromRust(uri)
    }
    private var pendingSettingsExportJson: String? = null
    private var settingsTransferBusy = false
    private val settingsExportCreator = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = pendingSettingsExportJson
        pendingSettingsExportJson = null
        if (uri != null && payload != null) writeSettingsExportFromRust(uri, payload)
    }
    private val settingsImportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSettingsPresetFromRust(uri)
    }
    private val rustBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (activeSearchKey.isNotEmpty()) {
                closeInlineSearch()
                return
            }
            rustView?.dispatchBack()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // An icon launch can add another MainActivity above a game or its editor.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
        if (BuildConfig.DEBUG && packageName.endsWith(".firstframe")) {
            val previous = runCatching {
                val record = JSONObject(java.io.File(filesDir, "launcher-exception.json").readText())
                val time = record.getLong("time")
                val seen = getSharedPreferences("startup-diagnostics", MODE_PRIVATE)
                if (seen.getLong("seen", 0) == time) null else record.getString("stack").also {
                    seen.edit().putLong("seen", time).apply()
                }
            }.getOrNull()
            if (previous != null) android.app.AlertDialog.Builder(this)
                .setTitle("上次启动异常")
                .setMessage(previous.lineSequence().take(16).joinToString("\n"))
                .setPositiveButton(android.R.string.ok, null).show()
        }
        Log.i("tMLPocketLauncher", "Launcher created; version=${BuildConfig.VERSION_NAME}; pid=${android.os.Process.myPid()}")
        session = LauncherSession.acquire(applicationContext)
        controller = session.controller
        hadFileAccess = gameStorage.granted
        applyOrientation()
        noticeAccepted = controller.settings.hasAcceptedNotice()
        ui = LauncherUi(this, session, ::request)
        rustLib = RustLibraryState(this, lifecycleScope) { tid, w, h, rgba ->
            rustView?.uploadThumb(tid, w, h, rgba)
        }
        rustCfg = RustSettingsState(this, lifecycleScope) { tid, w, h, rgba ->
            rustView?.uploadThumb(tid, w, h, rgba)
        }
        rustStore = RustStoreState(this, lifecycleScope) { tid, w, h, rgba ->
            rustView?.uploadThumb(tid, w, h, rgba)
        }
        savedInstanceState?.getStringArrayList("pages")?.filter { it in destinations }?.forEach(ui::navigate)
        if (intent.action == WORKSHOP_ACTION) enterWorkshop(intent, savedInstanceState == null)
        onBackPressedDispatcher.addCallback(this, rustBackCallback)
        val root = FrameLayout(this)
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (RustUiBridge.isLoaded) {
            val rv = RustLauncherView(this, ::handleRustUiAction) {
                if (::rustLib.isInitialized) rustLib.resetThumbCache()
                if (::rustCfg.isInitialized) {
                    rustCfg.resetThumbCache()
                    if (ui.page == "controls") rustCfg.onPageVisible("controls", ui)
                }
                if (::rustStore.isInitialized) rustStore.resetThumbCache()
            }
            rustView = rv
            root.addView(rv, lp)
        }
        val cv = ComposeView(this).apply {
            setContent { LauncherApp(ui, noticeAccepted, pendingCrash, rustOwnsScreen, rustLib, rustCfg, rustStore) }
        }
        composeView = cv
        root.addView(cv, lp)
        val playIntro = savedInstanceState == null && intent.action == Intent.ACTION_MAIN &&
            ui.preferences.optBoolean("launcherIntro", true)
        var startAngle by mutableStateOf(0f)
        if (Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { splash ->
                if (!playIntro) {
                    splash.remove()
                    return@setOnExitAnimationListener
                }
                // Match the five linear turns in launch_intro_turn before removing the system layer.
                val start = splash.iconAnimationStart
                val duration = splash.iconAnimationDuration?.toMillis() ?: 0L
                if (start != null && duration > 0L) {
                    val elapsed = java.time.Duration.between(start, java.time.Instant.now()).toMillis()
                    startAngle = (elapsed.coerceIn(0L, duration) * 1800f / duration) % 360f
                }
                splash.remove()
            }
        }
        // Keep Rust rendering underneath the one-shot splash, including during its fade.
        if (playIntro) {
            val intro = ComposeView(this)
            intro.setContent {
                LauncherIntro(true, startAngle) { visible ->
                    if (!visible) androidx.compose.runtime.LaunchedEffect(Unit) {
                        intro.post { root.removeView(intro) }
                    }
                }
            }
            root.addView(intro, lp)
        }
        val searchEdit = EditText(this).apply {
            alpha = 0f
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or
                EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                EditorInfo.IME_FLAG_NO_FULLSCREEN
            isFocusable = true
            isFocusableInTouchMode = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (inlineSearchSyncing || activeSearchKey.isEmpty()) return
                    inlineSearchOnChange?.invoke(s?.toString().orEmpty())
                }
            })
            setOnEditorActionListener { _, actionId, event ->
                val isEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_NEXT || isEnter) {
                    val key = activeSearchKey
                    inlineSearchOnSubmit?.invoke()
                    if (key == activeSearchKey) closeInlineSearch()
                    true
                } else {
                    false
                }
            }
        }
        inlineSearchEdit = searchEdit
        root.addView(searchEdit, FrameLayout.LayoutParams(1, 1))
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (::rustStore.isInitialized) {
                gogKeyboardTop = if (imeVisible && ui.page == "gog")
                    (v.rootView.height - insets.getInsets(WindowInsetsCompat.Type.ime()).bottom).coerceAtLeast(0)
                else 0
                rustStore.steamImeBottom = if (imeVisible && activeSearchKey.startsWith("steam.")) {
                    (v.rootView.height - insets.getInsets(WindowInsetsCompat.Type.ime()).bottom).coerceAtLeast(0)
                } else 0
            }
            if (!imeVisible && activeSearchKey.isNotEmpty() &&
                SystemClock.uptimeMillis() - inlineSearchOpenedAtMs > 550L
            ) {
                closeInlineSearch(hideIme = false)
            }
            ViewCompat.onApplyWindowInsets(v, insets)
        }
        setContentView(root)
        startRustUiSync()
        bindGogBrowser(root)
        enterImmersiveMode()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == WORKSHOP_ACTION) enterWorkshop(intent, true)
    }

    private fun enterWorkshop(request: Intent, openMods: Boolean) {
        setIntent(request)
        if (openMods) ui.navigate("manage")
        var returnRequested = false
        ui.returnToGame = returnToGame@{
            // Both the toolbar and Android Back can arrive before the ordered broadcast replies.
            if (returnRequested) return@returnToGame
            returnRequested = true
            val rejoin = Intent(GameHostActivity.EDITOR_REJOIN).setPackage(packageName)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("instance", ui.state.optString("activeInstance"))
            sendOrderedBroadcast(rejoin, null, object : BroadcastReceiver() {
                @Suppress("DEPRECATION")
                override fun onReceive(context: Context, intent: Intent) {
                    if (isDestroyed || isFinishing) return
                    val game = getResultExtras(false)?.getParcelable<Intent>("game")
                    if (resultCode == RESULT_OK && game != null) startActivity(game)
                    else ui.notify("游戏已退出，请重试")
                    ui.returnToGame = null
                    setIntent(Intent(this@MainActivity, MainActivity::class.java))
                }
            }, null, RESULT_CANCELED, null, null)

        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("pages", ArrayList(ui.pages))
    }

    private fun startLaunchMusicIfNeeded() {
        if (launchMusicPlayer != null) return
        val prefs = controller.settings.read()
        val bgVideoAudio = prefs.optBoolean("loadingBackgroundVideoAudio", false) &&
            LoadingArtwork.isCustomVideo(this, background = true)
        if (bgVideoAudio) return
        val vol = prefs.optInt("loadingMusicVolume", 75).coerceIn(0, 100) / 100f
        if (vol > 0.001f && LoadingAudio.custom(this).isFile) {
            launchMusicPlayer = LoadingMusicPlayer(this, vol)
        }
    }

    private fun fadeOutLaunchMusic(fast: Boolean) {
        val current = launchMusicPlayer ?: return
        launchMusicPlayer = null
        current.fadeOutAndRelease(if (fast) 140L else 360L)
    }

    private fun stopLaunchMusicNow() {
        launchMusicPlayer?.releaseNow()
        launchMusicPlayer = null
    }

    override fun onStart() {
        super.onStart()
        if (::ui.isInitialized) {
            session.attach(ui)
            if (ui.launching) launchMusicPlayer?.resume()
        }
    }

    override fun onResume() {
        super.onResume()
        enterImmersiveMode()
        rustView?.setRenderPaused(!rustOwnsScreen)
        if (noticeAccepted) {
            resumeLauncher()
            if (::rustCfg.isInitialized) {
                val pendingApk = rustCfg.pendingInstallApk
                if (pendingApk != null && pendingApk.isFile &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())
                ) {
                    installDownloadedLauncherApk(pendingApk)
                }
            }
            if (::rustLib.isInitialized && ui.page in RustUiBridge.supportedPages) {
                if (ui.page == "games") rustLib.refreshPeInspection(ui)
                rustLib.onPageVisible(ui.page, ui)
                if (::rustCfg.isInitialized) {
                    if (ui.page == "controls") rustCfg.loadControlPacks(ui)
                    rustCfg.onPageVisible(ui.page, ui)
                }
                if (::rustStore.isInitialized) {
                    rustStore.onPageVisible(ui.page, ui)
                }
            }
        }
    }

    override fun onPause() {
        if (::rustStore.isInitialized) {
            if (activeSearchKey.startsWith("steam.")) closeInlineSearch()
            rustStore.steamPassword = ""
            rustStore.steamCode = ""
            rustStore.stopStatusPolling()
        }
        rustView?.setRenderPaused(true)
        super.onPause()
    }

    private fun startRustUiSync() {
        if (!RustUiBridge.isLoaded) return
        lifecycleScope.launch {
            snapshotFlow { ui.page to rustStore.storeStatus?.optJSONObject("steam")?.optString("phase") }
                .distinctUntilChanged().collect { (page, phase) ->
                    if (activeSearchKey.startsWith("steam.")) closeInlineSearch()
                    if (page != "steam" || phase == "ready") rustStore.clearSteamInput()
                    else {
                        rustStore.steamCode = ""
                        if (phase in setOf("email", "device", "confirmation")) rustStore.steamPassword = ""
                    }
                }
        }
        lifecycleScope.launch {
            snapshotFlow {
                val st = ui.state
                listOf(
                    noticeAccepted,
                    ui.page,
                    ui.gameTab,
                    ui.settingSection,
                    st.optString("activeInstance"),
                    st.optLong("packageRevision"),
                    ui.language,
                    st.optBoolean("gameRunning"),
                    ui.preferences.optString("controlTextureSource", "drawn"),
                    st.optJSONArray("installedTerraria").objects().any { it.optBoolean("hasPeTextures") },
                    st.optBoolean("storageGranted"),
                    rustLib.gamesCatalogExpanded,
                    if (ui.page == "manage") modCheckKey(st) else st.optJSONArray("mods")?.length() ?: 0,
                    ui.guidedSetupStage,
                    st.optString("appVersion"),
                )
            }.distinctUntilChanged().collect {
                if (activeSearchKey.isNotEmpty()) closeInlineSearch()
                if (!noticeAccepted) return@collect
                if (ui.state.libraryString("appVersion").isNotEmpty()) {
                    rustCfg.checkLauncherUpdateOnStartup(ui)
                }
                if (ui.guidedSetupStage == GuidedSetupStage.ChooseTml && ui.page == "versions") {
                    rustLib.catalogChannel = "stable"
                    rustLib.catalogSort = "latest"
                    rustLib.catalogQuery = ""
                }
                if (ui.page == "games") rustLib.refreshPeInspection(ui)
                if (ui.page in RustUiBridge.supportedPages) {
                    rustLib.onPageVisible(ui.page, ui)
                    rustCfg.onPageVisible(ui.page, ui)
                    rustStore.onPageVisible(ui.page, ui)
                }
            }
        }
        lifecycleScope.launch {
            snapshotFlow {
                // Observe thumbnail uploads, download queue changes & loading artwork version bumps so Rust redraws immediately.
                rustLib.thumbRevision
                rustCfg.thumbRevision
                rustStore.thumbRevision
                ui.launcherIconVersion
                ui.loadingArtworkVersion
                ui.loadingBackgroundVersion
                ui.wallpaperVersion
                ui.history.size
                ui.storeDownloads?.tasks?.toList()
                ui.storeDownloads?.simultaneousDownloads
                ui.storeDownloads?.installed?.toList()
                ui.returnToGame
                activeSearchKey
                rustCfg.updateDownloadActive
                rustCfg.updateDownloadProgress
                rustCfg.updateDownloadStatus
                rustCfg.updateDownloadDetail
                rustCfg.pendingInstallApk
                val owns = !(ui.launching && ui.launchError.isEmpty()) &&
                    !ui.rustOverlayCustomize &&
                    !rustLib.hasComposeOverlay &&
                    !rustCfg.hasComposeOverlay &&
                    !rustStore.hasComposeOverlay &&
                    (!noticeAccepted || ui.runtimeDownloadScreenVisible || rustCfg.updateDownloadActive || ui.page in RustUiBridge.supportedPages)
                val bytes = if (owns) {
                    RustUiBridge.packState(
                        context = this@MainActivity,
                        ui = ui,
                        lib = rustLib,
                        cfg = rustCfg,
                        store = rustStore,
                        noticeAccepted = noticeAccepted,
                        pendingCrash = pendingCrash,
                        systemDark = systemDark(),
                        activeDownloadsCount = ui.activeStoreDownloadCount,
                        localModal = ui.rustLocalModal,
                        activeSearchKey = activeSearchKey,
                    )
                } else {
                    null
                }
                owns to bytes
            }.collect { (owns, bytes) ->
                rustOwnsScreen = owns
                rustBackCallback.isEnabled = owns
                composeView?.visibility = if (owns) View.GONE else View.VISIBLE
                if (owns && bytes != null) {
                    rustView?.updateState(bytes, ui.preferences.optString("launcherFont", "system"),
                        ui.launcherFontVersion, ui.launcherIconVersion)
                }
                rustView?.setRenderPaused(!owns)
            }
        }
    }

    private fun releaseGogBrowser() {
        gogTimeout?.cancel()
        gogBrowser?.let {
            gogBrowser = null
            (it.parent as? FrameLayout)?.removeView(it)
            it.webViewClient = android.webkit.WebViewClient()
            it.stopLoading()
            it.destroy()
        }
    }

    private fun bindGogBrowser(root: FrameLayout) {
        lifecycleScope.launch {
            var active: android.net.Uri? = null
            snapshotFlow {
                val address = rustStore.gogAddress.takeIf { ui.page == "gog" }
                val visible = rustOwnsScreen && ui.rustLocalModal.isNullOrEmpty()
                Triple(address, rustStore.gogPanel.takeIf { visible }, gogKeyboardTop)
            }.collect { (address, panel, keyboardTop) ->
                if (active != address) {
                    releaseGogBrowser()
                    active = address
                }
                if (address == null || panel == null) {
                    gogBrowser?.visibility = View.GONE
                    return@collect
                }
                val top = panel.top
                val bottom = if (keyboardTop > top) minOf(keyboardTop, panel.bottom) else panel.bottom
                val bounds = FrameLayout.LayoutParams(panel.width(), (bottom - top).coerceAtLeast(1)).apply {
                    leftMargin = panel.left
                    topMargin = top
                }
                if (gogBrowser == null) {
                    fun current() = ui.page == "gog" && rustStore.gogAddress == address && !isDestroyed
                    fun failed() { if (current()) rustStore.failGogLogin() }
                    fun started(host: String) {
                        if (!current()) return
                        rustStore.gogWebLoading = true
                        rustStore.gogDomain = host.takeUnless { it == "login.gog.com" || it == "auth.gog.com" }.orEmpty()
                        gogTimeout?.cancel()
                        gogTimeout = lifecycleScope.launch { kotlinx.coroutines.delay(60_000); failed() }
                    }
                    started("auth.gog.com")
                    val browser = try {
                        app.com.tmlpocket.feature.stores.createGogWebView(
                            this@MainActivity, address, gogColors, ui.language,
                            cancel = { if (current()) ui.back() }, fail = ::failed,
                            complete = { if (current()) rustStore.exchangeGogCode(ui, it) },
                            started = ::started,
                            loaded = {
                                if (current()) {
                                    gogTimeout?.cancel()
                                    rustStore.gogWebLoading = false
                                }
                            },
                        )
                    } catch (_: Exception) {
                        failed()
                        return@collect
                    }
                    // Match the Rust frame's 16 dp outer corners. Extend the outline
                    // across the shared edge so the seam against the artwork stays square.
                    browser.outlineProvider = object : android.view.ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: android.graphics.Outline) {
                            val radius = 16f * view.resources.displayMetrics.density
                            val extend = kotlin.math.ceil(radius).toInt()
                            val stacked = view.resources.configuration.screenWidthDp <= 560
                            outline.setRoundRect(
                                if (stacked) 0 else -extend, if (stacked) -extend else 0,
                                view.width, view.height, radius,
                            )
                        }
                    }
                    browser.clipToOutline = true
                    gogBrowser = browser
                    root.addView(browser, root.indexOfChild(composeView), bounds)
                } else {
                    gogBrowser?.layoutParams = bounds
                    gogBrowser?.invalidateOutline()
                    gogBrowser?.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun showNativeTextPrompt(
        title: String,
        initial: String,
        hint: String,
        allowClear: Boolean,
        multiline: Boolean = false,
        numeric: Boolean = false,
        onSubmit: (String) -> Unit,
    ) {
        val padH = (22 * resources.displayMetrics.density).toInt()
        val padV = (10 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(this).apply { setPadding(padH, padV, padH, 0) }
        val input = EditText(this).apply {
            if (multiline) {
                isSingleLine = false
                minLines = 4
                maxLines = 8
            } else {
                setSingleLine(true)
            }
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
            this.hint = hint
            setText(initial)
            setSelection(initial.length)
        }
        container.addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(container)
            .setPositiveButton(ui.t("确定")) { _, _ -> onSubmit(input.text?.toString().orEmpty()) }
            .setNegativeButton(ui.t("取消"), null)
        if (allowClear && initial.isNotEmpty()) {
            builder.setNeutralButton(ui.t("清空")) { _, _ -> onSubmit("") }
        }
        builder.show()
    }

    private fun showNativeSingleChoice(
        title: String,
        labels: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
    ) {
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), selectedIndex) { dlg, which ->
                dlg.dismiss()
                onSelect(which)
            }
            .setNegativeButton(ui.t("取消"), null)
            .show()
    }

    private fun focusSteamField(field: String) {
        if (ui.page != "steam" || rustStore.steamPending) return
        when (field) {
            "steam.user" -> openInlineSearch(field, rustStore.steamUsername, { rustStore.steamUsername = it }) {
                focusSteamField("steam.password")
            }
            "steam.password" -> openInlineSearch(field, rustStore.steamPassword, { rustStore.steamPassword = it }) {
                rustStore.submitSteam(ui, guard = false)
            }
            "steam.guard" -> openInlineSearch(field, rustStore.steamCode, { rustStore.steamCode = it }) {
                rustStore.submitSteam(ui, guard = true)
            }
        }
    }

    private fun importLoadingArtworkFromRust(uri: Uri, background: Boolean) {
        rustCfg.loadingArtworkBusy = true
        ui.run {
            try {
                withContext(Dispatchers.IO) { LoadingArtwork.import(this@MainActivity, uri, background) }
                if (!background && !ui.preferences.optBoolean("loadingAnimationEnabled", true)) {
                    ui.request("settings.save", params("preferences" to params("loadingAnimationEnabled" to true)))
                }
                if (background) ui.loadingBackgroundVersion++ else ui.loadingArtworkVersion++
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: LoadingArtwork.InvalidFile) {
                ui.notify(ui.t(error.messageKey))
            } catch (_: Exception) {
                ui.notify(ui.t(if (background) "加载背景保存失败" else "加载动画保存失败"))
            } finally {
                rustCfg.loadingArtworkBusy = false
            }
        }
    }

    private fun importWallpaperImageFromRust(uri: Uri) {
        val files = getSharedPreferences("launcher-wallpaper", Context.MODE_PRIVATE)
        ui.run {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val previous = files.getString("image", null)
            files.edit().putString("image", uri.toString()).apply()
            ui.wallpaperVersion++
            ui.save("background", "custom")
            if (previous != null && previous != uri.toString()) {
                runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(previous), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
    }

    private fun changeWallpaperVideoFromRust(remove: Boolean) {
        if (rustCfg.wallpaperVideoBusy) return
        rustCfg.wallpaperVideoBusy = true
        ui.run {
            try {
                if (remove || ui.request("wallpaper.pickVideo") == true) {
                    if (remove) ui.request("wallpaper.removeVideo")
                    ui.wallpaperVersion++
                    ui.save("background", if (remove) "none" else "video")
                }
            } finally {
                rustCfg.wallpaperVideoBusy = false
            }
        }
    }

    private fun exportSettingsPresetFromRust() {
        if (settingsTransferBusy) return
        settingsTransferBusy = true
        ui.run {
            try {
                val res = ui.request("settings.exportPreset") as JSONObject
                pendingSettingsExportJson = res.getString("json")
                val fileName = res.optString("fileName").ifBlank { "tml-settings.json" }
                settingsExportCreator.launch(fileName)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pendingSettingsExportJson = null
                ui.notify(error.localizedMessage ?: "导出配置失败")
            } finally {
                settingsTransferBusy = false
            }
        }
    }

    private fun launchSettingsImportPickerFromRust() {
        if (settingsTransferBusy || ui.state.optBoolean("busy")) return
        try {
            settingsImportPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
        } catch (error: Exception) {
            ui.notify(error.localizedMessage ?: "导入配置失败")
        }
    }

    private fun writeSettingsExportFromRust(uri: Uri, payload: String) {
        if (settingsTransferBusy) return
        settingsTransferBusy = true
        ui.run {
            try {
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("无法写入所选文件")
                }
                ui.notify("设置配置已导出。")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ui.notify(error.localizedMessage ?: "导出配置失败")
            } finally {
                settingsTransferBusy = false
            }
        }
    }

    private fun importSettingsPresetFromRust(uri: Uri) {
        if (settingsTransferBusy) return
        settingsTransferBusy = true
        ui.run {
            try {
                val text = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val buf = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(chunk)
                            if (n <= 0) break
                            total += n
                            require(total <= app.com.tmlpocket.feature.launcher.SettingsTransfer.MAX_IMPORT_BYTES) { "配置文件过大" }
                            buf.write(chunk, 0, n)
                        }
                        buf.toString("UTF-8")
                    } ?: error("无法读取所选文件")
                }
                val res = ui.request("settings.importPreset", params("json" to text)) as JSONObject
                val tier = res.optString("tier", "custom")
                val tierLabel = when (tier) {
                    "low" -> ui.t("低配")
                    "mid" -> ui.t("中配")
                    "high" -> ui.t("高配")
                    "flagship" -> ui.t("旗舰")
                    else -> ui.t("自定义配置")
                }
                val pendingRenderer = res.optString("pendingRendererPlugin").trim()
                val pendingRendererId = res.optString("pendingRendererId").trim()
                val pendingRendererPkg = res.optString("pendingRendererPackage").trim()
                val pendingDotnet = res.optString("pendingDotnetRuntime").trim()
                val pendingComponent = res.optString("pendingComponentRuntime").trim()
                val missingRuntimes = res.optJSONArray("missingDotnetRuntimes")?.libraryStrings().orEmpty()
                val noteCount = res.optJSONArray("notes")?.length() ?: 0
                val hasDownloads = pendingRenderer.isNotEmpty() || missingRuntimes.isNotEmpty()
                val msg = when {
                    hasDownloads -> ui.t("已导入配置（{tier}），正在自动下载缺失组件…").replace("{tier}", tierLabel)
                    noteCount > 0 -> ui.t("已导入配置（{tier}），部分不兼容项已自动适配本机。").replace("{tier}", tierLabel)
                    else -> ui.t("已导入配置（{tier}），下次启动游戏生效。").replace("{tier}", tierLabel)
                }
                ui.notify(msg)
                if (pendingRenderer.isNotEmpty()) {
                    val label = pendingRendererId.ifBlank { pendingRenderer }
                    try {
                        val dlRes = ui.request(
                            "renderers.download",
                            params(
                                "id" to pendingRendererId,
                                "packageName" to pendingRendererPkg,
                                "selectIdentity" to pendingRenderer,
                            ),
                        ) as JSONObject
                        if (dlRes.optString("selectedIdentity").isNotEmpty()) {
                            ui.notify(ui.t("已自动下载并启用渲染器：{name}").replace("{name}", label))
                        } else {
                            ui.notify(ui.t("渲染器 {name} 自动下载失败：{detail}").replace("{name}", label).replace("{detail}", ui.t("未找到对应的渲染器插件")))
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        val detail = ui.t(error.localizedMessage ?: "下载失败")
                        ui.notify(ui.t("渲染器 {name} 自动下载失败：{detail}").replace("{name}", label).replace("{detail}", detail))
                    }
                }
                for (major in missingRuntimes) {
                    val op = if (major == "11") "runtime.download11" else "runtime.download10"
                    try {
                        ui.notify(ui.t("正在自动下载 .NET {version} 运行时…").replace("{version}", major))
                        ui.request(op, params("selectAfterInstall" to false))
                        val rtPatch = JSONObject()
                        if (pendingDotnet == major) rtPatch.put("dotnetRuntime", major)
                        if (pendingComponent == major) rtPatch.put("componentRuntime", major)
                        if (rtPatch.length() > 0) {
                            ui.request("settings.save", params("preferences" to rtPatch))
                        }
                        ui.notify(ui.t("已安装 .NET {version} 运行时").replace("{version}", major))
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        val detail = ui.t(error.localizedMessage ?: "下载失败")
                        ui.notify(ui.t(".NET {version} 自动下载失败：{detail}").replace("{version}", major).replace("{detail}", detail))
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ui.notify(error.localizedMessage ?: "导入配置失败")
            } finally {
                settingsTransferBusy = false
            }
        }
    }

    private fun copyDeviceSpecsFromRust() {
        val p = ui.preferences
        val deviceInfo = ui.state.optJSONObject("deviceInfo")
        val model = deviceInfo?.optString("model").orEmpty().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
        val soc = deviceInfo?.optString("soc").orEmpty()
        val gpu = deviceInfo?.optString("gpu").orEmpty()
        val cpuCores = deviceInfo?.optInt("cpuCores", Runtime.getRuntime().availableProcessors()) ?: Runtime.getRuntime().availableProcessors()
        val androidVer = deviceInfo?.optString("androidVersion").orEmpty().ifBlank { Build.VERSION.RELEASE.orEmpty() }
        val is64 = deviceInfo?.optBoolean("is64Bit", android.os.Process.is64Bit()) ?: android.os.Process.is64Bit()
        val totalRam = deviceInfo?.optInt("totalRamMiB", ui.state.optInt("deviceTotalRamMiB", 0)) ?: 0
        val availRam = deviceInfo?.optInt("availableRamMiB", 0) ?: 0
        val autoHeap = deviceInfo?.optInt("autoHeapLimitMiB", 0) ?: 0
        val savedHeap = p.optInt("managedHeapLimitMiB", 0)
        val curGc = p.optString("managedMemoryMode", "default")
        val enabledMods = ui.state.optJSONArray("mods").objects().filter { it.optBoolean("enabled") && !it.optBoolean("builtin") }
        val heavyNames = enabledMods.filter { it.optString("id").lowercase(Locale.ROOT) in heavyMods }
            .take(3).map { it.optString("title").ifBlank { it.optString("id") } }
        val mobilePerfOn = ui.state.optJSONArray("patches").objects().any { it.optString("id") == "mobile-perf" && it.optBoolean("enabled") }
        val recTier = deviceInfo?.optString("recommendedEngineTier").orEmpty().ifBlank { "mid" }
        val effectsTier = ui.state.optJSONObject("engineEffects")?.optString("tier").orEmpty().ifBlank { recTier }
        val resText = when {
            p.optBoolean("customResolutionEnabled") -> "${p.optInt("customResolutionWidth")}x${p.optInt("customResolutionHeight")}"
            p.optBoolean("fixed1080p") -> "2400x1080"
            else -> "${p.optInt("renderResolutionPercent", 100)}%"
        }
        val fpsCap = p.optInt("gameFrameRateCap", 60)
        val fpsText = if (fpsCap == 0) "unlimited" else "$fpsCap FPS"
        val rName = p.optString("rendererPlugin", "native")
        val dId = p.optString("vulkanDriver", "system")
        val dName = ui.state.optJSONArray("customVulkanDrivers").objects().find { it.optString("id") == dId }?.optString("name") ?: dId
        val vkSuffix = if (rName == "vulkan") " ($dName)" else ""
        fun fmtM(m: Int) = if (m >= 1024) String.format(Locale.ROOT, "%.1f GB", m / 1024.0) else "$m MB"
        val deviceLine = buildString {
            append(model)
            val arch = if (is64) "64-bit" else "32-bit"
            if (androidVer.isNotEmpty()) append(" · Android $androidVer ($arch)") else append(" ($arch)")
            if (soc.isNotEmpty()) append(" · $soc (${cpuCores}C)") else append(" · ${cpuCores}C")
            if (gpu.isNotEmpty()) append(" · $gpu")
        }
        val report = buildString {
            appendLine("Device: $deviceLine")
            if (totalRam > 0) appendLine("RAM: ${fmtM(totalRam)} total (${fmtM(availRam)} free)")
            appendLine("Profile: ${p.optString("performanceProfile", "balanced")} | FPS Cap: $fpsText | ADPF: ${if (p.optBoolean("adpfEnabled", true)) "on" else "off"} | Swappy: ${if (p.optBoolean("swappyEnabled", true)) "on" else "off"} | FastLoad: ${if (p.optBoolean("modLoadFastPath", true)) "on" else "off"}")
            appendLine("Renderer: $rName$vkSuffix [sdl3] | Res: $resText | ASTC: ${if (p.optBoolean("textureMemorySaving", false)) "on" else "off"} | HighHz: ${if (p.optBoolean("highRefreshRate", true)) "on" else "off"}")
            appendLine("Game Effects: ${if (mobilePerfOn) "on ($effectsTier)" else "off"} (recommended: $recTier)")
            appendLine("GC mode: $curGc | Heap limit: ${if (savedHeap > 0) "$savedHeap MiB" else "auto ($autoHeap MiB)"}")
            appendLine("Mods: ${enabledMods.size} enabled" + if (heavyNames.isNotEmpty()) " (heavy: ${heavyNames.joinToString(", ")})" else "")
        }.trim()
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("device-specs", report))
        ui.notify("已复制设备信息")
    }

    private fun openInlineSearch(
        key: String,
        initial: String,
        onChange: (String) -> Unit,
        onSubmit: () -> Unit = {},
    ) {
        val edit = inlineSearchEdit ?: return
        activeSearchKey = key
        inlineSearchOnChange = onChange
        inlineSearchOnSubmit = onSubmit
        inlineSearchOpenedAtMs = SystemClock.uptimeMillis()
        inlineSearchSyncing = true
        val steam = key.startsWith("steam.")
        val limit = when (key) {
            "steam.user" -> 128
            "steam.password" -> 256
            "steam.guard" -> 10
            "saveName" -> if (ui.page == "players") 20 else 40
            else -> null
        }
        edit.filters = if (limit != null) arrayOf(android.text.InputFilter.LengthFilter(limit)) else emptyArray()
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            if (key == "steam.password") InputType.TYPE_TEXT_VARIATION_PASSWORD else 0
        edit.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or when {
            key == "steam.user" -> EditorInfo.IME_ACTION_NEXT
            steam -> EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            else -> EditorInfo.IME_ACTION_SEARCH
        }
        edit.setText(initial)
        edit.setSelection(edit.text?.length ?: 0)
        inlineSearchSyncing = false
        edit.requestFocus()
        getSystemService(InputMethodManager::class.java)?.restartInput(edit)
        edit.post {
            val ctrl = WindowInsetsControllerCompat(window, edit)
            ctrl.show(WindowInsetsCompat.Type.ime())
            getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeInlineSearch(hideIme: Boolean = true) {
        if (activeSearchKey.isEmpty() && !hideIme) return
        val steam = activeSearchKey.startsWith("steam.")
        activeSearchKey = ""
        if (steam) {
            rustStore.steamImeBottom = 0
            inlineSearchEdit?.text?.clear()
        }
        inlineSearchOnChange = null
        inlineSearchOnSubmit = null
        val edit = inlineSearchEdit
        if (edit != null) {
            if (hideIme) {
                WindowInsetsControllerCompat(window, edit).hide(WindowInsetsCompat.Type.ime())
                getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(edit.windowToken, 0)
            }
            edit.clearFocus()
        }
        rustView?.requestFocus()
        enterImmersiveMode()
    }

    private fun syncInlineSearchTextIfActive(key: String, value: String) {
        if (activeSearchKey != key) return
        val edit = inlineSearchEdit ?: return
        inlineSearchSyncing = true
        edit.setText(value)
        edit.setSelection(edit.text?.length ?: 0)
        inlineSearchSyncing = false
    }

    private fun handleRustUiAction(action: String) {
        if (activeSearchKey.isNotEmpty() &&
            !action.startsWith("prompt:") &&
            !action.startsWith("search.clear:") &&
            action != "search.blur"
        ) {
            closeInlineSearch()
        }
        when {
            action == "search.blur" -> closeInlineSearch()
            action.startsWith("search.clear:") -> {
                val key = action.removePrefix("search.clear:")
                when (key) {
                    "settings" -> rustCfg.settingsQuery = ""
                    "catalog" -> rustLib.catalogQuery = ""
                    "mods" -> rustLib.modsQuery = ""
                    "packs" -> rustLib.packsQuery = ""
                    "textures" -> rustLib.texturesQuery = ""
                    "workshop" -> {
                        workshopSearchDebounceJob?.cancel()
                        rustStore.applyWorkshopSearch(ui, "") {}
                    }
                }
                syncInlineSearchTextIfActive(key, "")
            }
            // ---- Navigation & Back ----
            action == "sys.back" -> when {
                rustLib.saves.detail != null && ui.page in setOf("players", "worlds") -> rustLib.saves.closeDetails()
                ui.returnToGame != null && ui.page == "manage" -> ui.returnToGame?.invoke()
                ui.page == "games" && ui.gameTab == "tml" && rustLib.gamesCatalogExpanded -> {
                    rustLib.gamesCatalogExpanded = false
                }
                ui.pages.size > 1 -> ui.back()
                else -> ui.rustLocalModal = "exit"
            }
            action == "returnToGame" -> ui.returnToGame?.invoke()
            action == "nav:home" -> {
                if (ui.guidedSetupStage == GuidedSetupStage.ChooseTml) ui.cancelGuidedSetup()
                ui.goHome()
            }
            action == "nav:games" -> ui.navigate("games")
            action == "nav:games_terraria" -> {
                ui.gameTab = "terraria"
                ui.navigate("games")
            }
            action == "nav:mods" -> ui.navigate("mods")
            action == "nav:workshop" -> ui.navigate("workshop")
            action == "nav:workshop-resources" -> ui.navigate("workshop-resources")
            action == "nav:mod-projects" -> ui.navigate("mod-projects")
            action == "nav:steam" -> ui.navigate("steam")
            action == "nav:gog" -> ui.navigate("gog")
            action == "nav:manage" -> ui.navigate("manage")
            action == "nav:controls" -> ui.navigate("controls")
            action == "nav:settings" -> ui.navigate("settings")
            action == "nav:downloads" -> ui.navigate("downloads")
            action == "nav:logs" -> ui.navigate("logs")
            action == "nav:instances" -> ui.navigate("instances")
            action == "nav:versions" -> ui.navigate("versions")
            action == "nav:installed-versions" -> ui.navigate("installed-versions")
            action == "nav:packs" -> ui.navigate("packs")
            action == "nav:players" -> ui.navigate("players")
            action == "nav:worlds" -> ui.navigate("worlds")
            action == "prompt:saveName" -> {
                val saves = rustLib.saves
                if (saves.group == -1 && saves.detail != null) openInlineSearch("saveName", saves.draft, { saves.draft = it })
            }
            action.startsWith("saves.") -> {
                val saves = rustLib.saves
                if (saves.target != (ui.state.optString("activeInstance") to ui.page)) return
                val entry = saves.entries.firstOrNull { it.optString("file") == action.substringAfter(':', "") }
                when (action.substringBefore(':')) {
                    "saves.import" -> saves.importMenu()
                    "saves.source" -> saves.importMenu(chooseSource = true)
                    "saves.files", "saves.folder" -> {
                        saves.closeDetails()
                        saveImportTarget = saves.target
                        if (action == "saves.folder") saveTreePicker.launch(null) else savePicker.launch(arrayOf("*/*"))
                    }
                    "saves.otherImport" -> {
                        val kind = action.substringAfter(':')
                        if (kind in setOf("mod", "texture", "pack")) {
                            saves.closeDetails()
                            rustLib.overlayImportKind = kind
                        }
                    }
                    "saves.refresh" -> saves.run(ui, "list")
                    "saves.close" -> saves.closeDetails()
                    "saves.confirm" -> {
                        val row = saves.detail ?: return
                        if (saves.group == -1) saves.run(ui, "rename", row, saves.draft.trim())
                        else if (saves.group == -2 && !row.optBoolean("favorite")) saves.run(ui, "delete", row)
                    }
                    "saves.select" -> if (entry != null) saves.selected = entry.getString("file")
                    "saves.delete" -> if (entry != null) {
                        if (entry.optBoolean("favorite")) ui.notify(ui.t("请先取消收藏再删除存档。"))
                        else saves.show(ui, entry, -2)
                    }
                    "saves.favorite" -> if (entry != null) saves.run(ui, "favorite", entry)
                    "saves.open" -> {
                        val index = action.substringAfter(':').substringBefore(':').toIntOrNull() ?: return
                        val file = action.substringAfter(':').substringAfter(':')
                        val row = saves.entries.firstOrNull { it.optString("file") == file } ?: return
                        saves.show(ui, row, index)
                    }
                    "saves.copy" -> if (entry != null) {
                        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(ui.t("种子"), entry.optString("seed")))
                        ui.notify(ui.t("已复制种子"))
                    }
                    "saves.rename" -> if (entry != null) saves.show(ui, entry, -1)
                }
            }
            action == "nav:textures" -> ui.navigate("textures")
            action == "nav:backups" -> ui.navigate("backups")
            action == "nav:files" -> ui.navigate("files")
            action == "nav:patches" -> ui.navigate("patches")
            action == "nav:storage" -> ui.navigate("storage")
            action == "nav:about" -> ui.navigate("about")
            action == "nav:activity" -> ui.navigate("activity")
            action == "nav:news" -> ui.navigate("news")
            action.startsWith("openUrl:") -> ui.open(action.removePrefix("openUrl:"))
            action.startsWith("nav:quick:") -> {
                val id = action.removePrefix("nav:quick:")
                ui.navigate(quickRoutes[id] ?: id)
            }
            action == "top.importMenu" && ui.page in setOf("players", "worlds") -> handleRustUiAction("saves.import")
            action == "top.importMenu" -> rustLib.overlayImportMenu = true

            // ---- Phase 1 Home & Runtime ----
            action == "home.customize" -> ui.rustOverlayCustomize = true
            action == "home.news" -> ui.navigate("news")
            action == "home.help" -> ui.rustLocalModal = "help"
            action == "home.back" -> ui.rustLocalModal = "exit"
            action == "home.runtimeCheck" -> ui.run {
                try {
                    ui.applySnapshot(ui.request("refresh") as JSONObject)
                    ui.rustLocalModal = "runtimeCheck"
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    ui.rustLocalModal = "runtimeCheckError:${failure.localizedMessage.orEmpty()}"
                }
            }
            action == "files.permission" -> ui.action("files.permission")
            action == "launch" -> ui.action("launch")
            action == "guidedSetup" -> ui.startGuidedSetup()
            action == "perfFixes.disableBanner" -> {
                evaluatePerfFixesConflict(ui.state)?.let { conflict ->
                    ui.disablePerfFixesMod(conflict.modIds, conflict.modNames)
                }
            }
            action == "runtime.openSetup" -> ui.openRuntimeSetup()
            action == "runtime.dismissSetup" -> ui.dismissRuntimeSetup()
            action == "runtime.component:10" || action == "runtime.component:11" ->
                ui.startDotnetRuntimeDownload(action.substringAfter(':'), selectForGame = false)
            action in setOf("settings.font", "settings.icon", "settings.loading") ->
                rustCfg.appearanceSheet = action.substringAfter('.')
            action == "runtime.download:10" -> ui.startDotnetRuntimeDownload("10")
            action == "runtime.download:11" -> ui.startDotnetRuntimeDownload("11")
            action == "cancel" -> {
                if (rustCfg.updateDownloadActive) rustCfg.cancelLauncherUpdateDownload()
                else ui.action("cancel")
            }
            action == "modal.dismiss" -> when {
                pendingCrash != null -> {
                    val crash = pendingCrash!!
                    ui.action("crashReport.dismiss", params("session" to crash.session))
                }
                ui.launchError.isNotEmpty() -> ui.finishLaunch()
                ui.showRuntimeSetupDialog -> ui.dismissRuntimeSetup()
                ui.perfFixesConflict != null -> ui.perfFixesConflict = null
                ui.lowRamWarning != null -> ui.lowRamWarning = null
                ui.rustLocalModal == "updatePermNeeded" -> {
                    ui.rustLocalModal = null
                    rustCfg.pendingInstallApk = null
                }
                ui.rustLocalModal?.startsWith("updateAvail:") == true -> {
                    ui.rustLocalModal = null
                }
                ui.rustLocalModal?.startsWith("updateDownloadError:") == true -> {
                    ui.rustLocalModal = null
                }
                ui.rustLocalModal != null -> ui.rustLocalModal = null
                rustStore.pendingMissingDepInstall(ui) != null -> {
                    val first = rustStore.pendingMissingDepInstall(ui)!!.first
                    ui.storeDownloads?.installed?.remove(first)
                }
            }
            action == "modal.secondary" -> when {
                pendingCrash != null -> {
                    val crash = pendingCrash!!
                    ui.action("crashReport.copy", params("session" to crash.session))
                    ui.notify(ui.t("已复制诊断报告"))
                }
                ui.launchError.isNotEmpty() -> {
                    ui.finishLaunch()
                    ui.navigate("logs")
                }
                ui.perfFixesConflict != null -> ui.proceedAfterPerfFixesConflict(disableMod = false)
                ui.lowRamWarning != null -> ui.proceedAfterWarning(false)
                ui.rustLocalModal?.startsWith("updateAvail:") == true ||
                    ui.rustLocalModal?.startsWith("updateDownloadError:") == true -> {
                    ui.rustLocalModal = null
                    ui.open(rustCfg.pendingUpdate?.htmlUrl?.ifBlank { LauncherRelease.RELEASES_PAGE } ?: LauncherRelease.RELEASES_PAGE)
                }
            }
            action == "modal.primary" -> when {
                pendingCrash != null -> {
                    val crash = pendingCrash!!
                    ui.action("crashReport.share", params("session" to crash.session))
                }
                ui.launchError.isNotEmpty() -> when {
                    ui.missingPe -> ui.action("terraria.mobile.openStore")
                    ui.launchError.contains("Steam") -> {
                        ui.finishLaunch()
                        ui.navigate("steam")
                    }
                    else -> {
                        ui.finishLaunch()
                        ui.action("launch", ui.lastLaunch)
                    }
                }
                ui.perfFixesConflict != null -> ui.proceedAfterPerfFixesConflict(disableMod = true)
                ui.lowRamWarning != null -> ui.proceedAfterWarning(true)
                ui.rustLocalModal == "exit" -> {
                    ui.rustLocalModal = null
                    if (!ui.state.optBoolean("busy")) ui.action("finish")
                }
                ui.rustLocalModal == "updatePermNeeded" -> {
                    ui.rustLocalModal = null
                    openInstallUnknownAppsSettings()
                }
                ui.rustLocalModal?.startsWith("updateAvail:") == true ||
                    ui.rustLocalModal?.startsWith("updateDownloadError:") == true -> {
                    ui.rustLocalModal = null
                    rustCfg.startLauncherUpdateDownload(ui) { apkFile ->
                        installDownloadedLauncherApk(apkFile)
                    }
                }
                ui.rustLocalModal != null -> ui.rustLocalModal = null
                rustStore.pendingMissingDepInstall(ui) != null -> {
                    val (first, deps) = rustStore.pendingMissingDepInstall(ui)!!
                    val queue = ui.storeDownloads
                    if (queue != null) {
                        deps.forEach { dep ->
                            val name = dep.optString("name")
                            val args = params("appId" to 1281930, "expectedMod" to name)
                            dep.optString("requiredVersion").takeIf(String::isNotBlank)?.let { args.put("minimumVersion", it) }
                            queue.enqueue("workshop.download", args, dep.optString("title", name), "tModLoader 创意工坊")
                        }
                        queue.installed.remove(first)
                    }
                }
            }

            // ---- Phase 2: Games & Editions ----
            action == "games.tab:terraria" -> ui.gameTab = "terraria"
            action == "games.tab:tml" -> ui.gameTab = "tml"
            action.startsWith("edition.manage:") -> {
                rustLib.overlayEditionManage = action.removePrefix("edition.manage:")
            }
            action.startsWith("edition.primary:") -> when (val src = action.removePrefix("edition.primary:")) {
                "steam" -> ui.navigate("steam")
                "gog" -> ui.navigate("gog")
                "android" -> {
                    val inspection = rustLib.peInspection
                    val packages = inspection?.optJSONArray("packages").objects()
                    val compatible = packages.filter { it.optString("status") == "unity" }
                    if (compatible.size > 1) {
                        rustLib.overlayEditionManage = "android"
                    } else {
                        val activePkg = ui.state.libraryString("androidPackage")
                        val target = compatible.firstOrNull { it.optString("packageName") == activePkg } ?: compatible.firstOrNull()
                        if (target != null) {
                            if (ui.guidedSetupActive) ui.startGuidedAndroidSetup(target)
                            else ui.action("terraria.mobile.use", params("packageName" to target.getString("packageName")))
                        } else {
                            rustLib.overlayEditionManage = "android"
                        }
                    }
                }
                else -> rustLib.overlayEditionManage = src
            }
            action.startsWith("edition.secondary:") -> when (val src = action.removePrefix("edition.secondary:")) {
                "steam", "gog" -> rustLib.overlayImportKind = "terraria-$src"
                else -> rustLib.overlayEditionManage = src
            }

            // ---- Phase 2: tModLoader Release Catalog & Installed Versions ----
            action == "catalog.expand" -> {
                rustLib.gamesCatalogExpanded = true
                if (rustLib.catalogEntries.isEmpty()) rustLib.loadCatalog(ui, reset = true)
            }
            action == "catalog.collapse" -> rustLib.gamesCatalogExpanded = false
            action == "catalog.refresh" -> rustLib.loadCatalog(ui, reset = true)
            action == "catalog.more" -> {
                rustLib.catalogPage++
                rustLib.loadCatalog(ui, reset = false)
            }
            action.startsWith("catalog.channel:") -> {
                rustLib.catalogChannel = action.removePrefix("catalog.channel:")
            }
            action == "catalog.sort.cycle" -> rustLib.cycleCatalogSort()
            action == "catalog.source.cycle" -> rustLib.cycleCatalogSource(ui)
            action.startsWith("catalog.download:") -> {
                val id = action.removePrefix("catalog.download:")
                val entry = rustLib.catalogEntries.firstOrNull { it.optString("id") == id }
                val tag = entry?.optString("tag").orEmpty().ifBlank { id }
                val provider = if (id.startsWith("gitee-")) "Gitee" else "GitHub"
                val queue = ui.storeDownloads
                if (queue != null) {
                    val taskId = queue.enqueue("download", params("id" to id), "tModLoader $tag", provider)
                    if (taskId != null && ui.guidedSetupStage == GuidedSetupStage.ChooseTml) {
                        queue.guidedDownloadId = taskId
                        ui.guidedSetupStage = GuidedSetupStage.DownloadingTml
                    }
                    ui.notify("${ui.t("已加入下载队列")}：tModLoader $tag")
                } else {
                    ui.action("download", params("id" to id))
                }
            }
            action.startsWith("versions.select:") -> {
                val id = action.removePrefix("versions.select:")
                ui.run {
                    ui.libraryCall {
                        ui.request("versions.select", params("id" to id))
                        if (ui.guidedSetupStage == GuidedSetupStage.ChooseTml) ui.onGuidedTmlReady()
                    }
                }
            }
            action.startsWith("versions.uninstall:") -> {
                ui.action("versions.uninstall", params("id" to action.removePrefix("versions.uninstall:")))
            }

            // ---- Phase 2: Instances ----
            action.startsWith("instances.select:") -> {
                ui.action("instances.select", params("id" to action.removePrefix("instances.select:")))
            }
            action.startsWith("instances.archive:") -> {
                val rest = action.removePrefix("instances.archive:")
                val sep = rest.lastIndexOf('|')
                if (sep > 0) {
                    val id = rest.substring(0, sep)
                    val archived = rest.substring(sep + 1) == "1"
                    ui.action("instances.archive", params("id" to id, "archived" to archived))
                }
            }
            action.startsWith("instances.delete:") -> {
                ui.action("instances.delete", params("id" to action.removePrefix("instances.delete:")))
            }

            // ---- Phase 2: Local Mod Manager ----
            action.startsWith("mods.filter:") -> rustLib.modsFilter = action.removePrefix("mods.filter:")
            action == "mods.sort.cycle" -> rustLib.cycleModsSort()
            action == "mods.toggleView" -> rustLib.modsCompact = !rustLib.modsCompact
            action == "mods.resetFilter" -> {
                rustLib.modsQuery = ""
                rustLib.modsFilter = "all"
            }
            action.startsWith("mods.toggle:") -> {
                val rest = action.removePrefix("mods.toggle:")
                val sep = rest.lastIndexOf('|')
                if (sep > 0) {
                    val id = rest.substring(0, sep)
                    val enabled = rest.substring(sep + 1) == "1"
                    ui.run {
                        ui.libraryCall {
                            val res = ui.request("mods.enable", params("ids" to JSONArray(listOf(id)), "enabled" to enabled))
                            rustLib.overlayMissingDeps = (res as? JSONObject)?.optJSONObject("missingDependencies")
                        }
                    }
                }
            }
            action == "mods.enableAll" || action == "mods.disableAll" -> {
                val enabled = action == "mods.enableAll"
                val ids = ui.state.optJSONArray("mods").objects()
                    .filter { !it.optBoolean("builtin") && it.libraryString("error").isEmpty() }
                    .map { it.getString("id") }
                if (ids.isNotEmpty()) {
                    ui.run {
                        ui.libraryCall {
                            val res = ui.request("mods.enable", params("ids" to JSONArray(ids), "enabled" to enabled))
                            rustLib.overlayMissingDeps = (res as? JSONObject)?.optJSONObject("missingDependencies")
                        }
                    }
                }
            }
            action == "mods.updateAction" -> {
                val pending = rustLib.pendingModUpdates(ui)
                if (pending.isNotEmpty()) {
                    rustLib.overlayConfirmModUpdates = true
                } else {
                    rustLib.ensureModUpdateChecks(ui, force = true)
                }
            }
            action.startsWith("mods.detail:") -> {
                val rest = action.removePrefix("mods.detail:")
                val sep = rest.lastIndexOf('|')
                if (sep > 0) {
                    val id = rest.substring(0, sep)
                    val tab = rest.substring(sep + 1)
                    val localMod = ui.state.optJSONArray("mods").objects().firstOrNull { it.optString("id") == id }
                    if (localMod != null) {
                        val match = rustLib.modsMatches[id]
                        val wsId = localMod.libraryString("workshopId").ifBlank { match?.optString("id").orEmpty() }
                        rustLib.overlayModDetail = ModDetailTarget(
                            appId = 1281930,
                            workshopId = wsId,
                            localMod = localMod,
                            localIconData = rustLib.modsIconData[id].orEmpty(),
                            initialWorkshopItem = match,
                            updateMatch = match,
                            initialTab = tab,
                        )
                    }
                }
            }

            // ---- Phase 2: Mod Packs ----
            action == "packs.sort.cycle" -> {
                rustLib.packsSort = if (rustLib.packsSort == "name") "size" else "name"
            }
            action.startsWith("packs.apply:") -> {
                ui.action("packs.apply", params("name" to action.removePrefix("packs.apply:")))
            }
            action.startsWith("packs.delete:") -> {
                ui.action("packs.delete", params("name" to action.removePrefix("packs.delete:")))
            }
            action == "packs.shareCurrent" -> {
                val enabledMods = ui.state.optJSONArray("mods").objects()
                    .filter { (it.isNull("error") || it.optString("error").isBlank()) && it.optBoolean("enabled") && !it.optBoolean("builtin") }
                    .map { it.getString("id") }
                if (enabledMods.isNotEmpty()) {
                    rustLib.overlaySharePack = SharedPack("Multiplayer Pack", enabledMods)
                }
            }
            action.startsWith("packs.share:") -> {
                val name = action.removePrefix("packs.share:")
                val pack = ui.state.optJSONArray("packs").objects().firstOrNull { it.optString("name") == name }
                val mods = pack?.optJSONArray("mods").libraryStrings()
                if (mods.isNotEmpty()) rustLib.overlaySharePack = SharedPack(name, mods)
            }
            action == "packs.importCode" -> rustLib.overlayImportShareCode = true
            action.startsWith("packs.export:") -> {
                val name = action.removePrefix("packs.export:")
                rustLib.overlayExportPack = ui.state.optJSONArray("packs").objects().firstOrNull { it.optString("name") == name }
            }

            // ---- Phase 2: Local Textures ----
            action == "textures.refresh" -> rustLib.loadTextures(ui)
            action.startsWith("textures.manage:") -> {
                val rest = action.removePrefix("textures.manage:")
                val opSep = rest.lastIndexOf('|')
                val prefix = if (opSep > 0) rest.substring(0, opSep) else ""
                val archSep = prefix.lastIndexOf('|')
                if (opSep > 0 && archSep > 0) {
                    val file = prefix.substring(0, archSep)
                    val archived = prefix.substring(archSep + 1) == "1"
                    val op = rest.substring(opSep + 1)
                    val instance = ui.state.libraryString("activeInstance")
                    ui.run {
                        ui.libraryCall {
                            ui.request("textures.manage", params("instance" to instance, "file" to file, "archived" to archived, "action" to op))
                            rustLib.loadTextures(ui)
                        }
                    }
                }
            }

            // ---- Phase 2: Backups ----
            action == "backups.create" -> ui.run {
                ui.libraryCall {
                    ui.request("backups.create")
                    rustLib.loadBackups(ui)
                }
            }
            action == "backups.refresh" -> rustLib.loadBackups(ui)
            action.startsWith("backups.restore:") -> {
                val id = action.removePrefix("backups.restore:")
                ui.run {
                    ui.libraryCall {
                        ui.request("backups.restore", params("id" to id))
                        rustLib.loadBackups(ui)
                    }
                }
            }
            action.startsWith("backups.delete:") -> {
                val id = action.removePrefix("backups.delete:")
                ui.run {
                    ui.libraryCall {
                        ui.request("backups.delete", params("id" to id))
                        rustLib.loadBackups(ui)
                    }
                }
            }
            action.startsWith("backups.export:") -> {
                val id = action.removePrefix("backups.export:")
                rustLib.overlayExportBackup = rustLib.backupsEntries.firstOrNull { it.optString("id") == id }
            }

            // ---- Phase 2: File Imports & Patches ----
            action.startsWith("import:") -> rustLib.overlayImportKind = action.removePrefix("import:")
            action.startsWith("patches.scope:") -> ui.patchScope = action.removePrefix("patches.scope:")
            action.startsWith("patches.settings:") -> rustLib.overlayPatchId = action.removePrefix("patches.settings:")
            action.startsWith("patches.toggle:") -> {
                val rest = action.removePrefix("patches.toggle:")
                val eq = rest.lastIndexOf('=')
                if (eq > 0) {
                    ui.action("patches.toggle", params("id" to rest.substring(0, eq), "enabled" to (rest.substring(eq + 1) == "1")))
                }
            }

            // ---- Phase 2: Inline Keyboard Search & Native Text Prompts ----
            action == "prompt:catalog.search" -> openInlineSearch(
                key = "catalog",
                initial = rustLib.catalogQuery,
                onChange = { rustLib.catalogQuery = it },
            )
            action == "prompt:mods.search" -> openInlineSearch(
                key = "mods",
                initial = rustLib.modsQuery,
                onChange = { rustLib.modsQuery = it },
            )
            action == "prompt:packs.search" -> openInlineSearch(
                key = "packs",
                initial = rustLib.packsQuery,
                onChange = { rustLib.packsQuery = it },
            )
            action == "prompt:textures.search" -> openInlineSearch(
                key = "textures",
                initial = rustLib.texturesQuery,
                onChange = { rustLib.texturesQuery = it },
            )
            action == "prompt:instances.create" -> showNativeTextPrompt(
                title = ui.t("创建实例"),
                initial = "",
                hint = ui.t("实例名称"),
                allowClear = false,
            ) { name ->
                if (name.isNotBlank()) {
                    ui.run { ui.libraryCall { ui.request("instances.create", params("id" to "", "name" to name.trim())) } }
                }
            }
            action.startsWith("prompt:instances.rename:") -> {
                val rest = action.removePrefix("prompt:instances.rename:")
                val sep = rest.indexOf('|')
                if (sep > 0) {
                    val id = rest.substring(0, sep)
                    val oldName = rest.substring(sep + 1)
                    showNativeTextPrompt(
                        title = ui.t("重命名"),
                        initial = oldName,
                        hint = ui.t("实例名称"),
                        allowClear = false,
                    ) { name ->
                        if (name.isNotBlank()) {
                            ui.run { ui.libraryCall { ui.request("instances.rename", params("id" to id, "name" to name.trim())) } }
                        }
                    }
                }
            }
            action == "prompt:packs.save" -> showNativeTextPrompt(
                title = ui.t("保存模组包"),
                initial = "",
                hint = ui.t("模组包名称"),
                allowClear = false,
            ) { name ->
                if (name.isNotBlank()) ui.action("packs.save", params("name" to name.trim()))
            }

            // ---- Phase 3: Settings Workspace & Preferences ----
            action == "prompt:settings.search" -> openInlineSearch(
                key = "settings",
                initial = rustCfg.settingsQuery,
                onChange = { rustCfg.settingsQuery = it },
            )
            action == "settings.clearSearch" -> {
                rustCfg.settingsQuery = ""
                syncInlineSearchTextIfActive("settings", "")
            }
            action.startsWith("settings.cat:") -> {
                rustCfg.settingsQuery = ""
                syncInlineSearchTextIfActive("settings", "")
                val raw = action.removePrefix("settings.cat:")
                val sep = raw.indexOf('|')
                if (sep > 0) {
                    ui.settingSection = raw.substring(0, sep)
                    val flag = raw.substring(sep + 1)
                    if (flag == "adv") rustCfg.advancedSettingsExpanded = true
                    if (flag == "patches") rustCfg.patchesExpanded = true
                    if (flag == "paths") rustCfg.storagePathsExpanded = true
                    if (flag == "effects") rustCfg.engineEffectsExpanded = true
                } else {
                    ui.settingSection = raw
                }
            }
            action.startsWith("pref.set:") -> {
                val rest = action.removePrefix("pref.set:")
                val eq = rest.indexOf('=')
                if (eq > 0) ui.save(rest.substring(0, eq), rest.substring(eq + 1))
            }
            action.startsWith("pref.int:") -> {
                val rest = action.removePrefix("pref.int:")
                val eq = rest.indexOf('=')
                if (eq > 0) rest.substring(eq + 1).toIntOrNull()?.let { ui.save(rest.substring(0, eq), it) }
            }
            action.startsWith("pref.bool:") -> {
                val rest = action.removePrefix("pref.bool:")
                val eq = rest.indexOf('=')
                if (eq > 0) ui.save(rest.substring(0, eq), rest.substring(eq + 1) == "1")
            }
            action == "settings.togglePerfDetails" -> rustCfg.perfDetailsExpanded = !rustCfg.perfDetailsExpanded
            action == "settings.toggleEffectsExpand" -> rustCfg.engineEffectsExpanded = !rustCfg.engineEffectsExpanded
            action == "settings.toggleEffectsCustom" -> rustCfg.engineEffectsCustomOpen = !rustCfg.engineEffectsCustomOpen
            action == "settings.toggleLiquidControls" -> rustCfg.liquidControlsExpanded = !rustCfg.liquidControlsExpanded
            action == "settings.toggleAdvanced" -> rustCfg.advancedSettingsExpanded = !rustCfg.advancedSettingsExpanded
            action == "settings.toggleStoragePaths" -> rustCfg.storagePathsExpanded = !rustCfg.storagePathsExpanded
            action == "settings.togglePatches" -> rustCfg.patchesExpanded = !rustCfg.patchesExpanded
            action == "settings.copyDeviceSpecs" -> copyDeviceSpecsFromRust()
            action.startsWith("settings.applyRamRec:") -> {
                val rest = action.removePrefix("settings.applyRamRec:")
                val sep = rest.indexOf('|')
                if (sep > 0) {
                    val gcMode = rest.substring(0, sep)
                    val heap = rest.substring(sep + 1).toIntOrNull() ?: 0
                    val patch = params("managedMemoryMode" to gcMode)
                    if (android.os.Process.is64Bit()) patch.put("managedHeapLimitMiB", heap)
                    ui.run {
                        ui.request("settings.save", params("preferences" to patch))
                        ui.notify("已应用建议内存配置")
                    }
                }
            }
            action.startsWith("slider:heap:") -> {
                val v = action.removePrefix("slider:heap:").toIntOrNull()
                if (v != null && v > 0) ui.save("managedHeapLimitMiB", v)
            }
            action.startsWith("prompt:settings.heap:") -> {
                val parts = action.removePrefix("prompt:settings.heap:").split('|')
                val cur = parts.getOrNull(0).orEmpty()
                val min = parts.getOrNull(1)?.toIntOrNull() ?: LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB
                val max = parts.getOrNull(2)?.toIntOrNull() ?: LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB
                showNativeTextPrompt(
                    title = ui.t(".NET 堆内存上限"),
                    initial = cur,
                    hint = "${min}MB – ${max}MB",
                    allowClear = false,
                    numeric = true,
                ) { raw ->
                    raw.trim().toIntOrNull()?.takeIf { it > 0 }?.let {
                        ui.save("managedHeapLimitMiB", it.coerceIn(min, max))
                    }
                }
            }
            action == "settings.exportPreset" -> exportSettingsPresetFromRust()
            action == "settings.importPreset" -> launchSettingsImportPickerFromRust()
            action == "settings.downloadModDev" -> ui.action("modDevelopment.download")
            action == "settings.devOptions" -> ui.action("system.developerOptions")
            action == "prompt:settings.launchArgs" -> {
                val initial = ui.preferences.optJSONArray("launchArguments")?.libraryStrings()?.joinToString("\n").orEmpty()
                showNativeTextPrompt(
                    title = ui.t("启动参数"),
                    initial = initial,
                    hint = ui.t("每行一个参数，在下一次启动生效。"),
                    allowClear = true,
                    multiline = true,
                ) { text ->
                    ui.run {
                        val list = text.lines().map(String::trim).filter(String::isNotEmpty)
                        ui.request("settings.save", params("preferences" to params("launchArguments" to JSONArray(list))))
                        ui.notify("启动参数已保存。")
                    }
                }
            }

            // ---- Phase 3: Engine Effects (PerfConfig) ----
            action.startsWith("effects.masterToggle:") -> {
                val parts = action.removePrefix("effects.masterToggle:").split('|')
                val enabled = parts.getOrNull(0) == "1"
                val recTier = parts.getOrNull(1).orEmpty().ifBlank { "mid" }
                val exists = ui.state.optJSONObject("engineEffects")?.optBoolean("exists") == true
                if (enabled && !exists) ui.action("engineEffects.save", params("tier" to recTier))
                else ui.action("patches.toggle", params("id" to "mobile-perf", "enabled" to enabled))
            }
            action.startsWith("effects.tier:") -> {
                ui.action("engineEffects.save", params("tier" to action.removePrefix("effects.tier:")))
            }
            action.startsWith("slider:dust:") -> {
                action.removePrefix("slider:dust:").toIntOrNull()?.let { ui.action("engineEffects.save", params("MaxActiveDustBudget" to it)) }
            }
            action.startsWith("effects.int:") -> {
                val rest = action.removePrefix("effects.int:")
                val eq = rest.indexOf('=')
                if (eq > 0) rest.substring(eq + 1).toIntOrNull()?.let { ui.action("engineEffects.save", params(rest.substring(0, eq) to it)) }
            }
            action.startsWith("effects.str:") -> {
                val rest = action.removePrefix("effects.str:")
                val eq = rest.indexOf('=')
                if (eq > 0) ui.action("engineEffects.save", params(rest.substring(0, eq) to rest.substring(eq + 1)))
            }
            action.startsWith("effects.bool:") -> {
                val rest = action.removePrefix("effects.bool:")
                val eq = rest.indexOf('=')
                if (eq > 0) ui.action("engineEffects.save", params(rest.substring(0, eq) to (rest.substring(eq + 1) == "1")))
            }
            action.startsWith("effects.pair:") -> {
                val rest = action.removePrefix("effects.pair:")
                val eq = rest.indexOf('=')
                if (eq > 0) {
                    val keys = rest.substring(0, eq).split(',')
                    val v = rest.substring(eq + 1) == "1"
                    if (keys.size == 2) ui.action("engineEffects.save", params(keys[0] to v, keys[1] to v))
                }
            }

            // ---- Phase 3: Renderer & Resolution ----
            action.startsWith("renderer.download:") -> {
                val rest = action.removePrefix("renderer.download:")
                val sep = rest.indexOf('|')
                val id = if (sep > 0) rest.substring(0, sep) else rest
                val name = if (sep > 0) rest.substring(sep + 1) else id
                ui.run {
                    ui.request("renderers.download", params("id" to id))
                    ui.notify(ui.t("开始下载渲染器插件") + "：$name")
                }
            }
            action == "settings.rendererPlugins" -> rustCfg.overlayRendererPlugins = true
            action.startsWith("turnip.delete:") -> {
                val key = action.removePrefix("turnip.delete:")
                ui.run {
                    ui.request("turnip.delete", params("key" to key))
                    ui.notify("已删除自定义驱动。")
                }
            }
            action.startsWith("renderDiag.arm:") -> {
                ui.action("renderDiagnostics.arm", params("enabled" to (action.removePrefix("renderDiag.arm:") == "1")))
            }
            action == "renderDiag.share" -> ui.action("renderDiagnostics.share")
            action.startsWith("slider:res:") || action.startsWith("res.percent:") -> {
                val pct = action.substringAfterLast(':').toIntOrNull()?.coerceIn(25, 100)
                if (pct != null) {
                    ui.action(
                        "settings.save",
                        params("preferences" to params("fixed1080p" to false, "customResolutionEnabled" to false, "renderResolutionPercent" to pct)),
                    )
                }
            }
            action == "res.1600" -> ui.action(
                "settings.save",
                params(
                    "preferences" to params(
                        "customResolutionEnabled" to true,
                        "customResolutionWidth" to LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH,
                        "customResolutionHeight" to LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT,
                    ),
                ),
            )
            action == "res.1080p" -> ui.action(
                "settings.save",
                params("preferences" to params("fixed1080p" to true, "customResolutionEnabled" to false)),
            )
            action == "res.custom" -> rustCfg.overlayCustomResolution = true

            // ---- Phase 3: Input, Appearance, Liquid Glass, Artwork, Wallpaper ----
            action.startsWith("input.toggle:") -> {
                val rest = action.removePrefix("input.toggle:")
                val eq = rest.indexOf('=')
                if (eq > 0) rustCfg.toggleInputSetting(ui, rest.substring(0, eq), rest.substring(eq + 1) == "1")
            }
            action.startsWith("slider:liquidBlur:") -> {
                action.removePrefix("slider:liquidBlur:").toIntOrNull()?.let { ui.save("liquidBlur", it.coerceIn(0, 32)) }
            }
            action.startsWith("slider:liquidTransparency:") -> {
                action.removePrefix("slider:liquidTransparency:").toIntOrNull()?.let { ui.save("liquidTransparency", it.coerceIn(0, 100)) }
            }
            action.startsWith("slider:liquidHighlight:") -> {
                action.removePrefix("slider:liquidHighlight:").toIntOrNull()?.let { ui.save("liquidHighlight", it.coerceIn(0, 100)) }
            }
            action.startsWith("artwork.spritesheet:") -> {
                rustCfg.overlaySpritesheetBg = action.removePrefix("artwork.spritesheet:") == "1"
            }
            action == "artwork.pick:0" -> loadingAnimPicker.launch(arrayOf("image/gif", "image/webp", "image/png", "image/jpeg", "video/mp4"))
            action == "artwork.pick:1" -> loadingBgPicker.launch(arrayOf("image/gif", "image/webp", "image/png", "image/jpeg", "video/mp4"))
            action == "artwork.removeAnim" -> {
                rustCfg.loadingArtworkBusy = true
                ui.run {
                    try {
                        withContext(Dispatchers.IO) { LoadingArtwork.clear(this@MainActivity, false) }
                        ui.request("settings.save", params("preferences" to params("loadingAnimationEnabled" to false)))
                        ui.loadingArtworkVersion++
                        ui.notify("已移除游戏加载动画")
                    } finally {
                        rustCfg.loadingArtworkBusy = false
                    }
                }
            }
            action.startsWith("artwork.restore:") -> {
                val bg = action.removePrefix("artwork.restore:") == "1"
                rustCfg.loadingArtworkBusy = true
                ui.run {
                    try {
                        val cleared = withContext(Dispatchers.IO) { LoadingArtwork.clear(this@MainActivity, bg) }
                        if (!cleared) {
                            ui.notify(ui.t(if (bg) "无法恢复主题背景" else "无法恢复默认动画"))
                        } else {
                            if (!bg && !ui.preferences.optBoolean("loadingAnimationEnabled", true)) {
                                ui.request("settings.save", params("preferences" to params("loadingAnimationEnabled" to true)))
                            }
                            if (bg) ui.loadingBackgroundVersion++ else ui.loadingArtworkVersion++
                            if (!bg) ui.notify("已恢复默认动画")
                        }
                    } finally {
                        rustCfg.loadingArtworkBusy = false
                    }
                }
            }
            action.startsWith("wallpaper.mode:") -> when (val mode = action.removePrefix("wallpaper.mode:")) {
                "diy" -> rustCfg.overlayTintDialog = true
                "custom" -> wallpaperImagePicker.launch(arrayOf("image/*"))
                "video" -> changeWallpaperVideoFromRust(remove = false)
                else -> ui.save("background", mode)
            }
            action == "wallpaper.removeImage" -> {
                val files = getSharedPreferences("launcher-wallpaper", Context.MODE_PRIVATE)
                ui.run {
                    ui.request("settings.save", params("preferences" to params("background" to "none")))
                    val prev = files.getString("image", null)
                    files.edit().remove("image").apply()
                    if (prev != null) runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(prev), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    File(noBackupFilesDir, "legacy-wallpaper-image").delete()
                    ui.wallpaperVersion++
                }
            }
            action == "wallpaper.removeVideo" -> changeWallpaperVideoFromRust(remove = true)
            action == "settings.flowDialog" -> rustCfg.overlayFlowSettings = true

            // ---- Phase 3: Storage & About ----
            action == "storage.clearCache" -> rustCfg.clearCache(ui)
            action.startsWith("storage.open:") -> ui.action("storage.openFolder", params("folder" to action.removePrefix("storage.open:")))
            action == "storage.enableShared" -> rustCfg.enableSharedStorage(ui)
            action == "about.checkUpdate" -> rustCfg.checkLauncherUpdate(ui)
            action == "about.notice" -> rustCfg.overlayNotice = true

            // ---- Phase 3: Controls Pack Library ----
            action == "controls.new" -> rustCfg.overlayControlNew = true
            action == "controls.import" -> rustCfg.overlayControlFileMode = "import"
            action.startsWith("controls.export:") -> rustCfg.overlayControlFileMode = "export"
            action.startsWith("controls.select:") -> rustCfg.selectControlPack(ui, action.removePrefix("controls.select:"))
            action == "controls.refresh" -> rustCfg.loadControlPacks(ui)
            action.startsWith("controls.texture:") -> ui.save("controlTextureSource", action.removePrefix("controls.texture:"))
            action == "controls.toggleBg" -> rustCfg.toggleControlBg()
            action.startsWith("controls.apply:") -> rustCfg.runControlPackAction(ui, "apply", params("id" to action.removePrefix("controls.apply:")))
            action.startsWith("controls.delete:") -> rustCfg.runControlPackAction(ui, "delete", params("id" to action.removePrefix("controls.delete:")))
            action.startsWith("controls.copy:") -> {
                val id = action.removePrefix("controls.copy:")
                val name = rustCfg.controlListing?.optJSONArray("packs").objects().find { it.optString("id") == id }?.optString("name").orEmpty()
                rustCfg.runControlPackAction(ui, "copy", params("id" to id, "name" to name))
            }

            // ---- Phase 3: Logs, Activity & News ----
            action == "logs.refresh" -> rustCfg.loadLogs(ui)
            action == "logs.copy" -> {
                if (rustCfg.logsRawText.isNotEmpty()) {
                    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("launcher-logs", rustCfg.logsRawText))
                    ui.notify("已复制日志")
                }
            }
            action == "logs.shareGame" -> ui.action("gameDiagnostics.share")
            action == "logs.shareCrash" -> ui.action("crashReport.shareLatest")
            action == "logs.shareLauncher" -> ui.action("crashReport.shareLauncher")
            action.startsWith("logs.filter:") -> {
                action.removePrefix("logs.filter:").toIntOrNull()?.let { rustCfg.logsFilter = it.coerceIn(0, 3) }
            }
            action.startsWith("activity.filter:") -> {
                action.removePrefix("activity.filter:").toIntOrNull()?.let { rustCfg.activityFilter = it.coerceIn(0, 3) }
            }
            action == "activity.clear" -> {
                ui.history.clear()
                rustCfg.activityFilter = 0
            }
            action == "news.refresh" -> rustCfg.loadNews(ui, force = true)

            // ---- Phase 4: First-Run Legal Notice ----
            action == "notice.accept" -> if (!rustStore.noticeSaving) {
                rustStore.noticeSaving = true
                rustStore.noticeFailed = false
                ui.run {
                    try {
                        ui.request("notice.accept")
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        rustStore.noticeFailed = true
                    } finally {
                        rustStore.noticeSaving = false
                    }
                }
            }
            action == "notice.exit" -> ui.action("finish")

            // ---- Phase 4: Steam Workshop Browser ----
            action == "prompt:workshop.search" -> openInlineSearch(
                key = "workshop",
                initial = rustStore.wsSearch,
                onChange = { term ->
                    rustStore.wsSearch = term
                    workshopSearchDebounceJob?.cancel()
                    workshopSearchDebounceJob = lifecycleScope.launch {
                        delay(500L)
                        rustStore.applyWorkshopSearch(ui, term) {}
                    }
                },
                onSubmit = {
                    workshopSearchDebounceJob?.cancel()
                    rustStore.applyWorkshopSearch(ui, rustStore.wsSearch) { directId ->
                        rustLib.overlayModDetail = ModDetailTarget(
                            appId = rustStore.wsAppId,
                            workshopId = directId,
                            initialTab = "overview",
                        )
                    }
                },
            )
            action == "workshop.toggleFilters" -> rustStore.wsFiltersOpen = !rustStore.wsFiltersOpen
            action == "workshop.resetFilters" -> rustStore.resetWorkshopFilters(ui)
            action.startsWith("workshop.pick:") -> when (action.removePrefix("workshop.pick:")) {
                "sort" -> {
                    val opts = RustStoreState.workshopSorts
                    val cur = opts.indexOfFirst { it.first == rustStore.wsSort }.coerceAtLeast(0)
                    showNativeSingleChoice(ui.t("排序"), opts.map { ui.t(it.second) }, cur) { idx ->
                        val next = opts[idx].first
                        if (next != rustStore.wsSort) {
                            rustStore.wsSort = next
                            rustStore.loadWorkshop(ui, reset = true)
                        }
                    }
                }
                "days" -> {
                    val opts = RustStoreState.workshopDays
                    val cur = opts.indexOfFirst { it.first == rustStore.wsDays }.coerceAtLeast(0)
                    showNativeSingleChoice(ui.t("时间范围"), opts.map { ui.t(it.second) }, cur) { idx ->
                        val next = opts[idx].first
                        if (next != rustStore.wsDays) {
                            rustStore.wsDays = next
                            rustStore.loadWorkshop(ui, reset = true)
                        }
                    }
                }
                "resourceType" -> {
                    val opts = listOf("packs" to "资源包", "worlds" to "世界")
                    val cur = opts.indexOfFirst { it.first == rustStore.wsResourceType }.coerceAtLeast(0)
                    showNativeSingleChoice(ui.t("资源类型"), opts.map { ui.t(it.second) }, cur) { idx ->
                        val next = opts[idx].first
                        if (next != rustStore.wsResourceType) {
                            rustStore.wsResourceType = next
                            rustStore.wsCategory = ""
                            rustStore.refreshInstalledResourceIds(ui)
                            rustStore.loadWorkshop(ui, reset = true)
                        }
                    }
                }
                "category" -> {
                    val raw = when {
                        rustStore.wsAppId == RustStoreState.MODS_APP_ID -> RustStoreState.modCategories
                        rustStore.wsResourceType == "worlds" -> RustStoreState.worldCategories
                        else -> RustStoreState.packCategories
                    }
                    val opts = listOf("" to ui.t("全部内容")) + raw.map { it to it }
                    val cur = opts.indexOfFirst { it.first == rustStore.wsCategory }.coerceAtLeast(0)
                    showNativeSingleChoice(ui.t("分类"), opts.map { it.second }, cur) { idx ->
                        val next = opts[idx].first
                        if (next != rustStore.wsCategory) {
                            rustStore.wsCategory = next
                            rustStore.loadWorkshop(ui, reset = true)
                        }
                    }
                }
                "version" -> {
                    val opts = listOf("" to ui.t("全部版本")) + RustStoreState.modVersions.map { it to it }
                    val cur = opts.indexOfFirst { it.first == rustStore.wsVersion }.coerceAtLeast(0)
                    showNativeSingleChoice(ui.t("版本"), opts.map { it.second }, cur) { idx ->
                        val next = opts[idx].first
                        if (next != rustStore.wsVersion) {
                            rustStore.wsVersion = next
                            rustStore.loadWorkshop(ui, reset = true)
                        }
                    }
                }
                "language" -> {
                    val opts = listOf("" to ui.t("全部语言")) + RustStoreState.modLanguages.map { it to it }
                    val cur = opts.indexOfFirst { it.first == rustStore.wsLanguage }.coerceAtLeast(0)
                    showNativeSingleChoice(ui.t("语言"), opts.map { it.second }, cur) { idx ->
                        val next = opts[idx].first
                        if (next != rustStore.wsLanguage) {
                            rustStore.wsLanguage = next
                            rustStore.loadWorkshop(ui, reset = true)
                        }
                    }
                }
            }
            action == "workshop.retry" -> rustStore.loadWorkshop(ui, reset = false, forceRefresh = true)
            action == "workshop.more" -> {
                rustStore.wsPage++
                rustStore.loadWorkshop(ui, reset = false)
            }
            action.startsWith("workshop.detail:") -> {
                val id = action.removePrefix("workshop.detail:")
                val item = rustStore.wsResults.firstOrNull { it.optString("id") == id }
                val localMod = if (rustStore.wsAppId == RustStoreState.MODS_APP_ID) {
                    val modName = item?.optJSONArray("tags").storeStrings()
                        .firstOrNull { it.startsWith("name:", true) }?.substringAfter(':').orEmpty()
                    ui.state.optJSONArray("mods").objects().firstOrNull {
                        it.libraryString("workshopId") == id || (modName.isNotBlank() && it.optString("id").equals(modName, true))
                    }
                } else null
                rustLib.overlayModDetail = ModDetailTarget(
                    appId = rustStore.wsAppId,
                    workshopId = id,
                    localMod = localMod,
                    localIconData = localMod?.optString("id")?.let { rustLib.modsIconData[it] }.orEmpty(),
                    initialWorkshopItem = item,
                    initialTab = "overview",
                )
            }
            action.startsWith("workshop.download:") -> {
                val id = action.removePrefix("workshop.download:")
                val item = rustStore.wsResults.firstOrNull { it.optString("id") == id }
                val title = stripTerrariaAndBbCode(item?.optString("title").orEmpty()).ifBlank { id }
                val target = params("appId" to rustStore.wsAppId, "id" to id)
                val queue = ui.storeDownloads
                if (queue != null) {
                    val existing = queue.matching("workshop.download", target)
                    if (existing != null && existing.status == "paused") {
                        queue.retry(existing)
                    } else {
                        val src = if (rustStore.wsAppId == RustStoreState.MODS_APP_ID) "tModLoader 创意工坊" else "Terraria 创意工坊"
                        queue.enqueue("workshop.download", target, title, src)
                    }
                    ui.notify("${ui.t("已加入下载队列")}：$title")
                }
            }

            // ---- Phase 4: Steam & GOG Store ----
            action in setOf("prompt:steam.user", "prompt:steam.password", "prompt:steam.guard") ->
                focusSteamField(action.removePrefix("prompt:"))
            action == "steam.login" -> rustStore.submitSteam(ui, guard = false)
            action == "steam.guard" -> rustStore.submitSteam(ui, guard = true)
            action == "steam.reconnect" -> rustStore.runSteamCommand(ui, "store.steam.reconnect")
            action == "steam.logout" -> rustStore.runSteamCommand(ui, "store.steam.logout")
            action == "steam.probe" -> rustStore.runSteamCommand(ui, "store.steam.probe")
            action == "steam.toggleDiag" -> rustStore.steamDiagOpen = !rustStore.steamDiagOpen
            action == "steam.cloudImport" -> rustStore.overlaySteamCloudImport = true
            action == "steam.refreshDetails" -> rustStore.loadSteamDetails(ui, force = true)
            action == "steam.downloadTerraria" -> {
                val name = rustStore.steamDetails?.optString("name")?.ifBlank { "Terraria" } ?: "Terraria"
                ui.storeDownloads?.enqueue("store.steam.download", JSONObject(), name, "Steam · Linux 游戏资源")
                ui.navigate("downloads")
            }
            action.startsWith("gog.panel:") -> if (ui.page == "gog") {
                val p = action.removePrefix("gog.panel:").split(':').mapNotNull(String::toIntOrNull)
                if (p.size == 4 && p[2] > p[0] && p[3] > p[1]) {
                    rustStore.gogPanel = android.graphics.Rect(p[0], p[1], p[2], p[3])
                }
            }
            action == "gog.authorize" -> rustStore.initGogAccount(ui)
            action == "gog.logout" -> rustStore.logoutGog(ui)
            action.startsWith("gog.selectInstaller:") -> rustStore.gogSelectedInstallerId = action.removePrefix("gog.selectInstaller:")
            action == "gog.refreshInstallers" -> rustStore.loadGogInstallers(ui)
            action == "gog.download" -> if (rustStore.gogSelectedInstallerId.isNotBlank()) {
                ui.storeDownloads?.enqueue(
                    "store.gog.download",
                    params("id" to rustStore.gogSelectedInstallerId),
                    "Terraria",
                    "GOG · Linux 游戏资源",
                )
                ui.navigate("downloads")
            }

            // ---- Phase 4: Downloads Manager ----
            action.startsWith("downloads.limit:") -> {
                action.removePrefix("downloads.limit:").toIntOrNull()?.let { ui.storeDownloads?.changeDownloadLimit(it) }
            }
            action == "downloads.clearAll" -> ui.storeDownloads?.clearRecords()
            action.startsWith("downloads.cancel:") -> {
                val id = action.removePrefix("downloads.cancel:").toLongOrNull()
                if (id != null) {
                    lifecycleScope.launch {
                        ui.storeDownloads?.let { q -> q.tasks.find { it.id == id }?.let { q.cancel(it) } }
                    }
                }
            }
            action.startsWith("downloads.retry:") -> {
                val id = action.removePrefix("downloads.retry:").toLongOrNull()
                if (id != null) ui.storeDownloads?.let { q -> q.tasks.find { it.id == id }?.let { q.retry(it) } }
            }
            action.startsWith("downloads.remove:") -> {
                val id = action.removePrefix("downloads.remove:").toLongOrNull()
                if (id != null) ui.storeDownloads?.let { q -> q.tasks.find { it.id == id }?.let { q.remove(it) } }
            }
            action.startsWith("downloads.deps:") -> {
                val modId = action.removePrefix("downloads.deps:")
                val mod = ui.state.optJSONArray("mods").objects().find { it.optString("id") == modId }
                if (mod != null) {
                    val missingObj = JSONObject()
                    mod.optJSONArray("dependencies").objects()
                        .filter { it.optString("status") in setOf("missing", "outdated") }
                        .forEach { dep ->
                            val name = dep.optString("name")
                            if (name.isNotBlank()) missingObj.put(name, dep.optString("requiredVersion"))
                        }
                    if (missingObj.length() > 0) rustLib.overlayMissingDeps = missingObj
                }
            }

            // ---- Phase 4: Mod Source Projects ----
            action == "prompt:modproj.new" -> showNativeTextPrompt(
                title = ui.t("新建源码项目"),
                initial = "",
                hint = ui.t("模组内部名"),
                allowClear = false,
            ) { name -> rustStore.createModProject(ui, name) }
            action == "modproj.import" -> modProjectTreePicker.launch(null)
            action == "modproj.refresh" -> rustStore.reloadModProjects(ui)
            action.startsWith("modproj.open:") -> {
                val path = action.removePrefix("modproj.open:")
                studioLauncher.launch(Intent(this, StudioActivity::class.java).putExtra("sourceProject", path))
            }
            action == "modproj.openLegacy" -> {
                studioLauncher.launch(Intent(this, StudioActivity::class.java))
            }
        }
    }

    private fun resumeLauncher() {
        if (!ui.state.has("appVersion") && !ui.state.optBoolean("busy")) ui.action("state")
        controller.launcherResumed()
        controller.resumeStores()
        controller.refreshRendererCatalog()
        checkGameCrash()
        if (returningFromGame) {
            stopLaunchMusicNow()
            ui.finishLaunch()
        } else if (!ui.launching) {
            stopLaunchMusicNow()
        }
        returningFromGame = false
        refreshFileAccess()
        if (controller.settings.takeInitialFileAccessPrompt()) {
            try {
                requestFileAccess()
            } catch (error: ActivityNotFoundException) {
                Log.w("tMLPocketLauncher", "File access settings unavailable", error)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enterImmersiveMode()
            checkGameCrash()
        }
    }

    private fun checkGameCrash(retries: Int = 3) {
        if (isDestroyed || isFinishing || !noticeAccepted || !hasWindowFocus() ||
            crashCheckPending || pendingCrash != null) return
        crashCheckPending = true
        crashWorker.execute {
            val outcome = runCatching {
                if (!GameCrashReports.hasPendingSession(applicationContext)) {
                    GameCrashReports.CollectResult.NoPendingSession
                } else {
                    // ActivityManager publishes native exit details asynchronously.
                    Thread.sleep(1500)
                    GameCrashReports.collectResult(applicationContext)
                }
            }
                .onFailure { Log.e("tMLPocketLauncher", "Could not collect game crash report", it) }
                .getOrDefault(GameCrashReports.CollectResult.NoPendingSession)
            runOnUiThread {
                crashCheckPending = false
                if (isDestroyed || isFinishing || !hasWindowFocus()) return@runOnUiThread
                when (outcome) {
                    is GameCrashReports.CollectResult.Found -> pendingCrash = outcome.report
                    is GameCrashReports.CollectResult.PendingExitInfo -> {
                        if (retries > 0) window.decorView.postDelayed({ checkGameCrash(retries - 1) }, 1500)
                    }
                    GameCrashReports.CollectResult.NoPendingSession -> Unit
                }
            }
        }
    }

    private fun systemDark() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun launchProgressReceiver() = object : ResultReceiver(Handler(Looper.getMainLooper())) {
        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
            if (resultCode == GameHostActivity.RESULT_FADE_MUSIC) {
                fadeOutLaunchMusic(fast = resultData?.getBoolean("fast", false) == true)
                return
            }
            if (returningFromGame && resultCode == GameHostActivity.RESULT_FIRST_FRAME) {
                fadeOutLaunchMusic(fast = resultData?.getBoolean("fast", false) == true)
                ui.launchProgressPercent = 100
                ui.finishLaunch()
            }
            if (returningFromGame) {
                val modSnap = ModLoadSnapshot.fromBundle(resultData)
                if (modSnap != null) {
                    if (modSnap.active) {
                        ui.modLoad = modSnap
                    } else if (modSnap.error) {
                        ui.modLoad = null
                    }
                }
                if (modSnap == null || modSnap.active || modSnap.error) {
                    resultData?.getString("detail")?.let { ui.launchDetail = it }
                }
                val progress = resultData?.getInt("progress", -1) ?: -1
                if (progress in 0..100) {
                    ui.launchProgressPercent = maxOf(ui.launchProgressPercent, progress)
                }
            }
        }
    }

    private fun enterImmersiveMode() = applyLauncherImmersiveMode(window)

    override fun onStop() {
        if (launchMusicPlayer?.isFading != true) {
            launchMusicPlayer?.pause()
        }
        super.onStop()
    }
    override fun onDestroy() {
        if (::rustLib.isInitialized) rustLib.saves.closeDetails()
        if (::rustStore.isInitialized) {
            rustStore.clearSteamInput()
            rustStore.stopStatusPolling()
        }
        releaseGogBrowser()
        rustView?.release()
        rustView = null
        requests.values.toList().forEach { it.cancel() }
        requests.clear()
        wallpaperWorker.shutdown()
        crashWorker.shutdown()
        updateWorker.shutdownNow()
        if (::ui.isInitialized) session.detach(ui, isChangingConfigurations)
        super.onDestroy()
    }

    private suspend fun request(method: String, params: JSONObject): Any =
        suspendCancellableCoroutine { continuation ->
            val id = java.util.UUID.randomUUID().toString()
            requests[id] = continuation
            continuation.invokeOnCancellation { runOnUiThread { requests.remove(id) } }
            try {
                dispatch(id, method, params)
            } catch (failure: Exception) {
                respond(id, Result.failure(failure))
            }
        }

    private fun respond(id: String, result: Result<Any>) {
        requests.remove(id)?.resumeWith(result)
    }

    private fun dispatch(id: String, method: String, params: JSONObject) {
        if (method == "notice.accept") {
            val wasAccepted = controller.settings.hasAcceptedNotice()
            check(controller.settings.acceptNotice()) { "无法保存同意状态，请重试" }
            respond(id, Result.success(true))
            noticeAccepted = true
            if (!wasAccepted) resumeLauncher()
            return
        }
        if (!controller.settings.hasAcceptedNotice() && method != "finish") {
            error("请先阅读并同意启动器声明")
        }
        when (method) {
            "wallpaper.pickVideo" -> {
                check(wallpaperRequestId == null) { "视频选择器已经打开" }
                val gallery = Intent(Intent.ACTION_PICK).setDataAndType(
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/*"
                ).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val picker = if (Build.VERSION.SDK_INT >= 33) {
                    Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("video/*")
                } else gallery
                try {
                    startActivityForResult(picker, VIDEO_CHOOSER)
                } catch (unavailable: android.content.ActivityNotFoundException) {
                    if (picker === gallery) throw unavailable
                    startActivityForResult(gallery, VIDEO_CHOOSER)
                }
                wallpaperRequestId = id
            }
            "wallpaper.removeVideo" -> wallpaperWorker.execute {
                val result = runCatching { wallpaper.remove() }
                runOnUiThread { respond(id, result) }
            }
            "system.memoryInfo" -> {
                respond(id, Result.success(controller.systemMemoryJson()))
            }
            "system.childProcessLimit" -> {
                val status = if (Build.VERSION.SDK_INT < 31) "unsupported" else {
                    when (runCatching { Settings.Global.getString(contentResolver, "settings_enable_monitor_phantom_procs") }.getOrNull()) {
                        "0", "false" -> "unrestricted"
                        "1", "true" -> "restricted"
                        else -> "unknown"
                    }
                }
                respond(id, Result.success(status))
            }
            "system.developerOptions" -> {
                val direct = try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    true
                } catch (_: ActivityNotFoundException) { false }
                  catch (_: SecurityException) { false }
                if (!direct) startActivity(Intent(Settings.ACTION_SETTINGS))
                respond(id, Result.success(direct))
            }
            "renderDiagnostics.share", "gameDiagnostics.share", "crashReport.share", "crashReport.shareLatest", "crashReport.shareLauncher" -> {
                val session = if (method == "crashReport.share") requireNotNull(pendingCrash).session.also {
                    require(it == params.getString("session"))
                } else null
                crashWorker.execute {
                    val result = runCatching {
                        if (method == "renderDiagnostics.share") GameCrashReports.shareRendering(controller.settings.localizedContext())
                        else if (method == "gameDiagnostics.share") GameCrashReports.shareRun(applicationContext)
                        else if (method == "crashReport.shareLauncher") LauncherDiagnostics.archive(applicationContext)
                        else GameCrashReports.archive(applicationContext,
                            session ?: GameCrashReports.mostRecentReport(applicationContext))
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) respond(id, result.mapCatching { uri ->
                            startActivity(GameCrashReports.shareIntent(uri, controller.settings.localizedContext().getString(R.string.share)))
                            true
                        })
                    }
                }
            }
            "crashReport.copy", "crashReport.dismiss" -> {
                val report = pendingCrash
                if (report != null && report.session == params.getString("session")) {
                    if (method == "crashReport.copy") {
                        val label = controller.settings.localizedContext().getString(R.string.game_crash_report)
                        requireNotNull(getSystemService(ClipboardManager::class.java))
                            .setPrimaryClip(ClipData.newPlainText(label, report.text))
                    } else {
                        GameCrashReports.handled(applicationContext, report.session)
                        pendingCrash = null
                    }
                }
                respond(id, Result.success(true))
            }
            "store.gog.authorize" -> {
                require(gogRequestId == null) { "GOG 授权页面已经打开" }
                gogRequestId = id
                controller.request(
                    "store.gog.auth",
                    JSONObject().put("state", java.util.UUID.randomUUID().toString()),
                ) { result ->
                    if (isDestroyed || isFinishing) return@request
                    result.fold(
                        { value ->
                            runCatching {
                                    startActivityForResult(
                                        Intent(this, GogLoginActivity::class.java)
                                            .putExtra("url", (value as JSONObject).getString("url")),
                                        GOG_LOGIN,
                                    )
                                }
                                .onFailure {
                                    gogRequestId = null
                                    respond(id, Result.failure(it))
                                }
                        },
                        {
                            gogRequestId = null
                            respond(id, Result.failure(it))
                        },
                    )
                }
            }
            "appearance.system" ->
                respond(id, Result.success(JSONObject().put("dark", systemDark())))
            "storage.openFolder" -> {
                openStorageFolder(params.getString("folder"))
                respond(id, Result.success(true))
            }
            "files.permission" -> {
                requestFileAccess()
                respond(id, Result.success(true))
            }
            "launch" -> {
                Log.i("tMLPocketLauncher", "Game launch requested")
                if (launchPending || returningFromGame) {
                    respond(id, Result.failure(IllegalStateException("游戏启动正在进行")))
                    return
                }
                val editor = params.optString("editor").takeIf { it.isNotEmpty() }?.let {
                    GameLayoutEditor.valueOf(it.uppercase(java.util.Locale.ROOT))
                }
                launchPending = true
                fun launchChecked() {
                  startLaunchMusicIfNeeded()
                  controller.request("launch.check", params) { result ->
                    if (isDestroyed || isFinishing) {
                        stopLaunchMusicNow()
                        return@request
                    }
                    val launched =
                        result.mapCatching {
                            val plan = it as JSONObject
                            if (plan.optBoolean("missingTerrariaPe")) {
                                stopLaunchMusicNow()
                                return@mapCatching plan
                            }
                            val args =
                                plan.getJSONArray("arguments")
                                    .strings()
                                    .toTypedArray()
                            val crashSession = GameCrashReports.begin(
                                applicationContext,
                                it.optString("version"),
                                plan.getString("rendererPlugin"),
                                plan.getString("fna3dVersion"),
                            )
                            val modsDir = plan.optString("modsDir")
                            ui.launchModsDir = modsDir
                            val musicStartMs = launchMusicPlayer?.currentPositionMs() ?: 0
                            stopLaunchMusicNow()
                            try {
                                startActivity(
                                    Intent(this, GameActivity::class.java)
                                        .putExtra("launcherArguments", args)
                                        .putExtra("rendererPlugin", plan.getString("rendererPlugin"))
                                        .putExtra("fna3dVersion", plan.getString("fna3dVersion"))
                                        .putExtra("backgroundModLoading", plan.optBoolean("backgroundModLoading"))
                                        .putExtra("launchProgress", launchProgressReceiver())
                                        .putExtra("crashSession", crashSession)
                                        .putExtra("layoutEditor", editor?.code ?: 0)
                                        .putExtra("instance", plan.getString("instance"))
                                        .putExtra("packId", plan.getString("packId"))
                                        .putExtra("modsDir", modsDir)
                                        .putExtra("tmlVersion", it.optString("version"))
                                        .putExtra("musicStartMs", musicStartMs),
                                    ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle(),
                                )
                            } catch (failure: RuntimeException) {
                                stopLaunchMusicNow()
                                GameCrashReports.failed(applicationContext, crashSession, failure)
                                throw failure
                            }
                            returningFromGame = true
                            controller.gameHandedOff()
                            Log.i("tMLPocketLauncher", "Game handed off to ${packageName}:game")
                            JSONObject().put("handedOff", true)
                        }
                    if (launched.isFailure) stopLaunchMusicNow()
                    launchPending = false
                    respond(id, launched)
                  }
                }
                if (editor == null) launchChecked()
                else {
                    val request = Intent(GameHostActivity.EDITOR_REJOIN).setPackage(packageName)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                        .putExtra("instance", params.getString("instance"))
                        .putExtra("layoutEditor", editor.code)
                    if (params.has("packId")) request.putExtra("packId", params.getString("packId"))
                    sendOrderedBroadcast(request, null, object : BroadcastReceiver() {
                        @Suppress("DEPRECATION")
                        override fun onReceive(context: Context, intent: Intent) {
                            if (isFinishing || isDestroyed) return
                            if (resultCode == Activity.RESULT_CANCELED) {
                                launchChecked()
                                return
                            }
                            launchPending = false
                            respond(id, runCatching {
                                check(resultCode == Activity.RESULT_OK) { resultData ?: "无法返回游戏" }
                                val rejoin = requireNotNull(getResultExtras(false))
                                val game = requireNotNull(rejoin.getParcelable<Intent>("game"))
                                val task = requireNotNull(getSystemService(ActivityManager::class.java)).appTasks
                                    .firstOrNull { it.taskInfo?.id == rejoin.getInt("task") }
                                checkNotNull(task) { "游戏已退出，请重试" }
                                task.startActivity(this@MainActivity, game, ActivityOptions.makeCustomAnimation(this@MainActivity, 0, 0).toBundle())
                                returningFromGame = true
                                controller.gameHandedOff()
                                JSONObject().put("handedOff", true)
                            })
                        }
                    }, null, Activity.RESULT_CANCELED, null, null)
                }
            }
            "terraria.mobile.openStore" -> {
                openTerrariaStore()
                respond(id, Result.success(true))
            }
            "launcher.update" -> updateWorker.execute {
                val result = runCatching { LauncherRelease.latest(packageName) }
                runOnUiThread { if (!isDestroyed && !isFinishing) respond(id, result) }
            }
            "openExternal" -> {
                openExternal(params.getString("url"))
                respond(id, Result.success(true))
            }
            "controls.packs.copy" -> controller.controlPackShare(params.getString("id")) { result ->
                if (!isDestroyed && !isFinishing) respond(id, result.mapCatching { uri ->
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newUri(contentResolver, params.optString("name"), uri))
                    JSONObject().put("completed", true)
                })
            }
            "finish" -> {
                respond(id, Result.success(true))
                finish()
            }
            "share" -> {
                val text = params.getString("text")
                require(text.length <= 200_000) { "分享内容过长" }
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, text),
                        controller.settings.localizedContext().getString(R.string.share),
                    )
                )
                respond(id, Result.success(true))
            }
            else -> {
                if (method == "cancel" && params.optString("operation") == "launch.check") {
                    stopLaunchMusicNow()
                }
                controller.request(method, params) { result ->
                    if (method == "settings.save" && result.isSuccess) {
                        val patch = params.optJSONObject("preferences")
                        if (Build.VERSION.SDK_INT >= 31 && patch?.has("launcherIntro") == true) {
                            // Android draws the splash before MainActivity can read preferences.
                            val themeId = if (patch.getBoolean("launcherIntro")) R.style.Theme_MobileLauncher_Start
                                else R.style.Theme_MobileLauncher_StaticStart
                            runCatching { splashScreen.setSplashScreenTheme(themeId) }
                                .onFailure { Log.w("tMLPocketLauncher", "Unable to update the system splash theme", it) }
                        }
                        applyOrientation()
                    }
                    if (method == "store.gog.logout" && result.isSuccess) {
                        android.webkit.CookieManager.getInstance().removeAllCookies(null)
                        android.webkit.CookieManager.getInstance().flush()
                    }
                    respond(id, result)
                }
            }
        }
    }

    private fun applyOrientation() {
        requestedOrientation =
            if (controller.settings.read().optString("orientation", "landscape") == "portrait")
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }


    private fun openStorageFolder(folder: String) {
        val target = when (folder) {
            "games" -> gameStorage.packageRoot.resolve("games")
            "sharedRoot" -> gameStorage.sharedRoot.takeIf { gameStorage.sharedExists }
            "userdata" -> gameStorage.userData()
            "mods" -> gameStorage.userData().resolve("Mods")
            else -> null
        }
        require(target != null && target.isDirectory) { "目录尚未创建或无法访问" }
        val shared = target.toPath().startsWith(gameStorage.sharedRoot.toPath())
        val authority = if (shared) "com.android.externalstorage.documents" else "$packageName.folders"
        val documentId = if (shared) {
            @Suppress("DEPRECATION")
            "primary:" + target.relativeTo(Environment.getExternalStorageDirectory()).invariantSeparatorsPath
        } else if (folder == "games") "games"
        else "user-" + gameStorage.instances().activeId() + if (folder == "mods") "/Mods" else ""
        val uri = DocumentsContract.buildDocumentUri(authority, documentId)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
        if (!shared) {
            val tree = DocumentsContract.buildTreeDocumentUri(authority, documentId)
            view.clipData = ClipData.newRawUri(null, tree).apply { addItem(ClipData.Item(uri)) }
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }
        val folderView = Intent(view).setDataAndType(uri, "resource/folder")
        val alternatives = packageManager.queryIntentActivities(folderView,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_RESOLVED_FILTER)
            .filter { it.filter?.typesIterator()?.asSequence()?.contains("resource/folder") == true }
            .map { Intent(folderView).setComponent(ComponentName(it.activityInfo.packageName, it.activityInfo.name)) }
        if (view.resolveActivity(packageManager) != null || alternatives.isNotEmpty()) {
            val chooser = Intent.createChooser(view, null)
            if (alternatives.isNotEmpty()) {
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, alternatives.toTypedArray())
                val folderPackages = alternatives.map { it.component!!.packageName }
                val duplicates = packageManager.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
                    .filter { it.activityInfo.packageName in folderPackages }
                    .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
                    .filter { component -> alternatives.none { it.component == component } }
                chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, duplicates.toTypedArray())
            }
            startActivity(chooser)
        } else {
            val browse = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
            try { startActivity(browse) }
            catch (_: ActivityNotFoundException) { error("未找到可打开目录的文件管理器") }
        }
    }

    private fun openTerrariaStore() {
        val listing = "details?id=${MobileTerrariaChannel.GOOGLE_PLAY.packageName}"
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://$listing"))
            .setPackage("com.android.vending")
        try {
            startActivity(market)
        } catch (_: ActivityNotFoundException) {
            openExternal("https://play.google.com/store/apps/$listing")
        } catch (_: SecurityException) {
            openExternal("https://play.google.com/store/apps/$listing")
        }
    }

    private fun openExternal(address: String) {
        val uri = Uri.parse(address)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank()) { "只能打开 HTTPS 网页" }
        startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
    }

    private fun installDownloadedLauncherApk(apkFile: File) {
        if (!apkFile.isFile) {
            rustCfg.pendingInstallApk = null
            ui.notify("安装包校验失败，请重试下载。")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            rustCfg.pendingInstallApk = apkFile
            ui.rustLocalModal = "updatePermNeeded"
            return
        }
        rustCfg.pendingInstallApk = null
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.controlpacks", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (e: Exception) {
            ui.notify(e.localizedMessage ?: "安装失败，请重试。")
        }
    }

    private fun openInstallUnknownAppsSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
                )
                return
            }
        } catch (_: Exception) {
        }
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == FILE_ACCESS) refreshFileAccess()
    }

    private fun requestFileAccess() = FileBrowserAccess(this).requestPermission(this, FILE_ACCESS)

    private fun refreshFileAccess() {
        val granted = gameStorage.granted
        val changed = granted != hadFileAccess
        hadFileAccess = granted
        if (changed) controller.request("refresh", JSONObject()) {}
    }

    @Deprecated("GOG authorization Activity callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VIDEO_CHOOSER) {
            val id = wallpaperRequestId ?: return
            val uri = data?.data ?: data?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            if (resultCode != RESULT_OK || uri == null) {
                wallpaperRequestId = null
                respond(id, Result.success(false))
            } else wallpaperWorker.execute {
                val result = runCatching { wallpaper.importDocument(uri); true }
                runOnUiThread { wallpaperRequestId = null; respond(id, result) }
            }
            return
        }
        if (requestCode == GOG_LOGIN) {
            val id = gogRequestId
            gogRequestId = null
            if (id != null) {
                val code = data?.getStringExtra("code")
                if (resultCode != RESULT_OK || code == null) respond(id, Result.success(false))
                else
                    controller.request("store.gog.login", JSONObject().put("code", code)) {
                        respond(id, it)
                    }
            }
            return
        }
    }

    companion object {
        private const val GOG_LOGIN = 103
        private const val FILE_ACCESS = 104
        private const val VIDEO_CHOOSER = 108
    }
}
