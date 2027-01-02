package app.com.tmlpocket.feature.launcher.ui

import app.com.tmlpocket.core.localization.LocalizedInputs
import app.com.tmlpocket.feature.settings.launcherLanguage
import android.content.Context
import android.os.Build
import android.os.Process
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.R
import app.com.tmlpocket.core.config.DotnetRuntime
import app.com.tmlpocket.core.config.EngineEffectsConfig
import app.com.tmlpocket.core.config.PerfCustomConfig
import app.com.tmlpocket.core.runtime.GameRuntime
import app.com.tmlpocket.feature.launcher.LoadingArtwork
import app.com.tmlpocket.feature.launcher.PE_TEXTURES_UNAVAILABLE
import app.com.tmlpocket.feature.launcher.protocol.LauncherStateWriter
import app.com.tmlpocket.feature.settings.LauncherSettings
import app.com.tmlpocket.feature.settings.hideSystemMousePointer
import app.com.tmlpocket.feature.settings.launcherThemeMode
import app.com.tmlpocket.feature.settings.launcherThemeStyle
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Protocol v3 binary packers for all Phase 3 screens:
 * Settings (7 categories + search + standalone Storage & About), Controls, Logs, Activity, News.
 */
internal object RustSettingsPacker {

    private data class SearchHit(
        val section: String,
        val title: String,
        val desc: String,
        val keywords: String,
        val flag: String = "",
    )
    private val searchHits = listOf(
        SearchHit("Performance and runtime", "Load mods in the background", "Keep loading mods while using other apps. On some devices this can prevent the system FPS monitor from showing a reading. Takes effect on the next game launch.", "background mod loading system fps monitor"),
        SearchHit("Performance and runtime", "C# component runtime", "Steam, GOG, mod builds and C# analysis", "dotnet .net runtime 10 11 csharp", flag = "adv"),
        SearchHit("Game Rendering", "Display Upscale Filter", "CAS Sharpen (Crisp Details)", "upscale filter smooth crisp sharp pixel"),
        SearchHit("Game Rendering", "Low-Precision Shaders (mediump, Experimental)", "GLES offscreen rendering optimization (experimental)", "gles shader precision"),
        SearchHit("Appearance", "Launcher font", "Custom in-app icon", "launcher font icon ttf otf"),
        SearchHit("Appearance", "Loading screen customization", "Custom loading music", "loading audio music progress orbit timer colors"),
        SearchHit("Performance and runtime", "Performance Profile", "Power saver, Balanced, High, Max, Ultra and Custom (CPU, ADPF, thermal and GC)", "performance profile cpu adpf thermal gc power saving balanced high max ultra custom fps battery heat"),
        SearchHit("Game Rendering", "Internal Rendering Resolution", "Adjust render resolution (25%–100% staged slider, 2400×1080, 1600×720, custom)", "resolution 1600x720 720p 1080p scale custom 25% 40% 55% 70% 85% 100% slider"),
        SearchHit("Game Rendering", "Keep aspect ratio", "Center non-native custom resolutions (e.g. 800×600, 1280×720) with black bars instead of stretching", "aspect ratio letterbox pillarbox stretch fit 4:3 16:9 800x600 black bars"),
        SearchHit("Game Rendering", "Game frame rate cap", "Saved per instance and applied after restarting the game.", "fps cap frame rate 60 120 unlimited"),
        SearchHit("Game Rendering", "Unlock high refresh rate", "Request the highest display refresh rate supported", "refresh rate 90hz 120hz 120fps"),
        SearchHit("Game Rendering", "Rendering Mode", "OpenGL ES 3, SDL GPU Vulkan, or MobileGlues renderer plugins", "renderer fna3d sdl3 vulkan opengl gles mobileglues plugin"),
        SearchHit("Performance and runtime", ".NET Heap Limit", "Customize the CoreCLR managed heap limit (64-bit only)", "heap limit ram allocator memory xmx dotnet coreclr"),
        SearchHit("Performance and runtime", "Game Effects & Speed", "Choose Low-End, Mid-End, High-End, Flagship or Ultra, or customize particles, lighting and world caching.", "game effects speed preset low mid high flagship ultra particles dust 250 lighting 4x thermal cull custom perfconfig", flag = "effects"),
        SearchHit("Performance and runtime", "Device & Memory Info", "View device model, RAM, and mod load with suggested RAM settings", "device model specs ram memory mods recommended", flag = "adv"),
        SearchHit("Performance and runtime", ".NET memory reclamation", "Tune CoreCLR garbage collection frequency to reduce OOM crashes on low-RAM devices", "gc memory ram oom dotnet managed", flag = "adv"),
        SearchHit("Performance and runtime", "ADPF performance hints", "Reports frame timing and game state; disable to use system scheduling", "adpf performance hint game state clock cpu throttle", flag = "adv"),
        SearchHit("Performance and runtime", "Swappy frame pacing", "Controls VSync pacing; disable to present directly", "swappy frame pacing vsync fps stutter", flag = "adv"),
        SearchHit("Performance and runtime", "Audio driver", "Choose AAudio or OpenSL ES for game sound output", "audio driver sound bluetooth delay latency aaudio opensles", flag = "adv"),
        SearchHit("Performance and runtime", "Faster Mod Loading", "Accelerates mod compilation and asset loading for faster modpack startup (enabled by default)", "faster mod loading fast mod load parallel lazy jit preload startup boot speed", flag = "adv"),
        SearchHit("Performance and runtime", ".NET runtime", "Choose .NET 10 / .NET 11 runtime per instance", "dotnet runtime 10 11", flag = "adv"),
        SearchHit("Game Rendering", "Save texture memory (Experimental)", "ASTC texture compression to reduce GPU and RAM usage", "astc texture compression memory"),
        SearchHit("Game Rendering", "Store texture backups on disk (Experimental)", "Store texture backups on disk to reduce resident RAM", "texture originals disk cache"),
        SearchHit("Performance and runtime", "Disable child process restrictions", "Check Android Developer options child process restrictions", "child process phantom developer options", flag = "adv"),
        SearchHit("Performance and runtime", "Discord Rich Presence", "Display live biome, boss HP, and multiplayer status on Discord", "discord rpc rich presence", flag = "adv"),
        SearchHit("Performance and runtime", "Launch arguments", "Advanced command-line launch arguments", "launch args arguments", flag = "adv"),
        SearchHit("Language", "System language", "Change the launcher language", "language locale i18n"),
        SearchHit("Language", "Offline translation", "Import translation package", "Automatic translation"),
        SearchHit("Appearance", "Theme Mode & Style", "Light/Dark mode, Terraria, Glass, and Liquid Glass styles", "theme dark light tml liquid glass skin"),
        SearchHit("Appearance", "Launcher Orientation", "Display launcher in landscape or portrait orientation", "orientation landscape portrait"),
        SearchHit("Appearance", "Custom Background", "Solid color, custom tint, image, or local video background", "wallpaper background tint video image"),
        SearchHit("Appearance", "Game loading animation", "Custom loading animation (GIF / WebP / MP4)", "loading animation gif webp mp4"),
        SearchHit("Appearance", "Game loading background", "PNG / JPEG / GIF / WebP / MP4", "loading background wallpaper"),
        SearchHit("Controls", "Auto-hide touch controls (KBM)", "Auto-hide touch controls and use desktop hotbar with KBM", "kbm keyboard mouse auto hide hotbar"),
        SearchHit("Controls", "Hide system mouse pointer", "Hide the Android pointer when using a physical mouse or trackpad in-game, keeping Terraria's own pointer. Applies on the next game launch.", "kbm mouse cursor pointer Android hide trackpad"),
        SearchHit("Controls", "Mod Hotkey Wheel", "4-way touch wheel for Rage, Adrenaline, Dash, etc.", "hotkey wheel calamity rage adrenaline dash"),
        SearchHit("Controls", "Game patches", "Built-in patches are updated with the launcher.", "patch perfconfig optimization suite", flag = "patches"),
        SearchHit("Storage", "Steam settings", "Steam downloads and storage", "deck steam update repair cache"),
        SearchHit("Storage", "Storage & Downloads", "Save backups, Wi-Fi-only downloads, and cache cleanup", "storage folder backup wifi cache downloads"),
        SearchHit("Storage", "Reset game settings", "If menu buttons light up but don't respond, try resetting input first.", "reset controls keybinds input mouse profiles.json config.json"),
        SearchHit("Storage", "Reset mod settings", "Mod settings are kept by default. Resetting them keeps your enabled mods.", "mods modconfigs json reset clear"),
        SearchHit("Storage", "Game & User Data", "View the locations of game assets, saves, and mods.", "paths directory root userdata mods", flag = "paths"),
        SearchHit("About", "About the Launcher", "Updates, diagnostic logs, community links, and open-source licenses", "about version update logs license qq discord github"),
        SearchHit("About", "tML Pocket Hoster", "Host Terraria and tModLoader dedicated servers on another phone or PC", "host hoster server multiplayer dedicated frp companion"),
        SearchHit("Performance and runtime", "Settings preset", "Export or import performance and rendering settings", "import export settings preset json performance rendering dotnet angle low mid high custom"),
    )

    private data class PanelOut(
        val title: String,
        val subtitle: String = "",
        val collapsible: Boolean = false,
        val expanded: Boolean = true,
        val expandAction: String = "",
        val hasMasterToggle: Boolean = false,
        val masterChecked: Boolean = false,
        val masterLabel: String = "",
        val masterAction: String = "",
        val blocks: MutableList<BlockOut> = mutableListOf(),
    )

    private data class BtnOut(val label: String, val action: String, val style: Int = 0, val enabled: Boolean = true)
    private data class ChipOut(val label: String, val action: String, val selected: Boolean = false, val enabled: Boolean = true, val progress: Int = -1)
    private data class CardOut(val title: String, val tag: String, val summary: String, val selected: Boolean, val highlightedTag: Boolean, val action: String)
    private data class MetricOut(val label: String, val level: Int, val warnHigh: Boolean = false)

    private sealed class BlockOut {
        class Banner(val text: String, val tone: Int = 0, val btnLabel: String = "", val btnAction: String = "") : BlockOut()
        class ActionRow(val title: String, val detail: String = "", val icon: Int = 255, val badge: String = "", val buttons: List<BtnOut> = emptyList()) : BlockOut()
        class ToggleRow(val title: String, val detail: String = "", val checked: Boolean, val enabled: Boolean = true, val action: String, val warning: String = "") : BlockOut()
        class ChipsRow(val title: String = "", val detail: String = "", val warning: String = "", val chips: List<ChipOut>) : BlockOut()
        class OptionCards(val colsWide: Int = 4, val cards: List<CardOut>) : BlockOut()
        class MeterBar(val metrics: List<MetricOut>, val toggleLabel: String = "", val toggleAction: String = "") : BlockOut()
        class KeyValueGrid(val pairs: List<Pair<String, String>>) : BlockOut()
        class SliderBlock(
            val id: Int,
            val title: String,
            val detail: String = "",
            val value: Int,
            val min: Int,
            val max: Int,
            val step: Int = 1,
            val valueText: String = "",
            val unit: String = "",
            val actionPrefix: String,
            val editAction: String = "",
            val presets: List<ChipOut> = emptyList(),
            val warning: String = "",
        ) : BlockOut()
        class RamBar(val usedPct: Float, val allocPct: Float, val overAvail: Boolean, val leftText: String, val rightText: String) : BlockOut()
        class HeroHeader(val icon: Int, val thumbId: Long = 0L, val title: String, val subtitle: String, val badge: String) : BlockOut()
        class Divider(val label: String = "") : BlockOut()
    }

    private fun writeChip(w: LauncherStateWriter, ch: ChipOut) {
        w.str(ch.label)
        w.str(ch.action)
        w.bool(ch.selected)
        w.bool(ch.enabled)
        w.i32(ch.progress)
    }

    private fun writePanel(w: LauncherStateWriter, p: PanelOut) {
        w.str(p.title)
        w.str(p.subtitle)
        w.bool(p.collapsible)
        w.bool(p.expanded)
        w.str(p.expandAction)
        w.bool(p.hasMasterToggle)
        w.bool(p.masterChecked)
        w.str(p.masterLabel)
        w.str(p.masterAction)
        w.i32(p.blocks.size)
        for (b in p.blocks) {
            when (b) {
                is BlockOut.Banner -> {
                    w.u8(0); w.str(b.text); w.u8(b.tone); w.str(b.btnLabel); w.str(b.btnAction)
                }
                is BlockOut.ActionRow -> {
                    w.u8(1); w.str(b.title); w.str(b.detail); w.u8(b.icon); w.str(b.badge)
                    w.i32(b.buttons.size)
                    for (btn in b.buttons) {
                        w.str(btn.label); w.str(btn.action); w.u8(btn.style); w.bool(btn.enabled)
                    }
                }
                is BlockOut.ToggleRow -> {
                    w.u8(2); w.str(b.title); w.str(b.detail); w.bool(b.checked); w.bool(b.enabled); w.str(b.action); w.str(b.warning)
                }
                is BlockOut.ChipsRow -> {
                    w.u8(3); w.str(b.title); w.str(b.detail); w.str(b.warning)
                    w.i32(b.chips.size)
                    for (ch in b.chips) writeChip(w, ch)
                }
                is BlockOut.OptionCards -> {
                    w.u8(4); w.u8(b.colsWide)
                    w.i32(b.cards.size)
                    for (c in b.cards) {
                        w.str(c.title); w.str(c.tag); w.str(c.summary); w.bool(c.selected); w.bool(c.highlightedTag); w.str(c.action)
                    }
                }
                is BlockOut.MeterBar -> {
                    w.u8(5)
                    w.i32(b.metrics.size)
                    for (m in b.metrics) {
                        w.str(m.label); w.u8(m.level); w.bool(m.warnHigh)
                    }
                    w.str(b.toggleLabel); w.str(b.toggleAction)
                }
                is BlockOut.KeyValueGrid -> {
                    w.u8(6)
                    w.i32(b.pairs.size)
                    for ((k, v) in b.pairs) { w.str(k); w.str(v) }
                }
                is BlockOut.SliderBlock -> {
                    w.u8(7); w.i32(b.id); w.str(b.title); w.str(b.detail)
                    w.i32(b.value); w.i32(b.min); w.i32(b.max); w.i32(b.step)
                    w.str(b.valueText); w.str(b.unit); w.str(b.actionPrefix); w.str(b.editAction)
                    w.i32(b.presets.size)
                    for (pr in b.presets) writeChip(w, pr)
                    w.str(b.warning)
                }
                is BlockOut.RamBar -> {
                    w.u8(8); w.f32(b.usedPct); w.f32(b.allocPct); w.bool(b.overAvail); w.str(b.leftText); w.str(b.rightText)
                }
                is BlockOut.HeroHeader -> {
                    w.u8(9); w.u8(b.icon); w.u64(b.thumbId); w.str(b.title); w.str(b.subtitle); w.str(b.badge)
                }
                is BlockOut.Divider -> {
                    w.u8(10); w.str(b.label)
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // 1. Settings Workspace (+ Standalone Storage / About)
    // -----------------------------------------------------------------------

    private fun LauncherUi.settingsText(key: String): String = when (key) {
        "Language" -> localizedString(R.string.settings_language)
        "System language" -> localizedString(R.string.settings_system_language)
        else -> t(key)
    }

    fun packSettings(
        w: LauncherStateWriter,
        context: Context,
        ui: LauncherUi,
        lib: RustLibraryState,
        cfg: RustSettingsState,
    ) {
        val page = ui.page
        val standalone = page == "storage" || page == "about"
        val query = if (standalone) "" else cfg.settingsQuery.trim()
        val activeSection = when (page) {
            "storage" -> "Storage"
            "about" -> "About"
            else -> when (ui.settingSection) {
                "Game Rendering" -> "Game Rendering"
                "Language" -> "Language"
                "Controls", "Touch & Input", "Game patches" -> "Controls"
                "Appearance" -> "Appearance"
                "Storage" -> "Storage"
                "About" -> "About"
                else -> "Performance and runtime"
            }
        }
        val cats = if (standalone) emptyList() else listOf(
            Triple("Performance and runtime", 31, ""),
            Triple("Game Rendering", 17, ""),
            Triple("Language", 39, ""),
            Triple("Appearance", 4, ""),
            Triple("Controls", 32, ""),
            Triple("Storage", 12, ""),
            Triple("About", 10, ""),
        )

        w.bool(standalone)
        w.str(query)
        w.str(ui.t("Search settings…"))
        w.i32(cats.size)
        for ((id, ico, bdg) in cats) {
            w.str(id)
            w.str(ui.settingsText(id))
            w.u8(ico)
            w.str(bdg)
            w.bool(query.isEmpty() && activeSection == id)
        }

        // Patch settings are integrated into Controls.
        w.bool(false)

        val panels = mutableListOf<PanelOut>()
        if (query.isNotEmpty()) {
            buildSearchResults(ui, query, panels)
        } else {
            when (activeSection) {
                "Performance and runtime" -> buildPerformance(ui, cfg, panels)
                "Game Rendering" -> buildRendering(context, ui, panels)
                "Language" -> buildLanguage(ui, cfg, panels)
                "Appearance" -> buildAppearance(context, ui, cfg, panels)
                "Controls" -> buildControlsAndPatches(ui, cfg, panels)
                "Storage" -> buildStorage(ui, cfg, panels)
                "About" -> buildAbout(ui, panels)
            }
        }

        w.i32(panels.size)
        for (p in panels) writePanel(w, p)
    }

    private fun buildSearchResults(ui: LauncherUi, keyword: String, out: MutableList<PanelOut>) {
        val matched = searchHits.filter { hit ->
            if (hit.title == "Steam settings" && !BuildConfig.DECK_POCKET) return@filter false
            if (hit.title == "Load mods in the background" && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@filter false
            if (hit.title == "C# component runtime" && (ui.state.optJSONArray("dotnetRuntimes")?.length() ?: 0) <= 1) return@filter false
            // Keep the former localized row label searchable after moving it out of Appearance.
            if (hit.title == "System language" && ui.t("Language").contains(keyword, true)) return@filter true
            listOf(
                hit.title, hit.desc, hit.keywords,
                ui.settingsText(hit.title), ui.settingsText(hit.desc), ui.settingsText(hit.keywords),
            ).any { it.contains(keyword, true) }
        }
        val p = PanelOut(title = ui.t("Search results"))
        if (matched.isEmpty()) {
            p.blocks.add(BlockOut.Banner(ui.t("No matching settings found."), btnLabel = ui.t("Empty"), btnAction = "settings.clearSearch"))
        } else {
            for (hit in matched) {
                val target = if (hit.flag.isEmpty()) "settings.cat:${hit.section}" else "settings.cat:${hit.section}|${hit.flag}"
                p.blocks.add(
                    BlockOut.ActionRow(
                        title = ui.settingsText(hit.title),
                        detail = ui.settingsText(hit.desc),
                        buttons = listOf(BtnOut(ui.settingsText(hit.section), target, style = 2)),
                    ),
                )
            }
        }
        out.add(p)
    }

    private fun fmtMiB(mib: Int): String =
        if (mib >= 1024) String.format(Locale.ROOT, "%.1f GB", mib / 1024.0) else "$mib MB"

    private fun buildRendering(context: Context, ui: LauncherUi, out: MutableList<PanelOut>) {
        val p = ui.preferences
        // --- Panel 2: Display & Graphics (Resolution, FPS, High Refresh, Renderer) ---
        val rendererOpts = ui.state.optJSONArray("renderers").objects()
        val renderers = rendererOpts.associate { it.getString("identity") to it.getString("displayName") }
            .ifEmpty { linkedMapOf("native" to "Native OpenGL ES 3", "vulkan" to "SDL GPU · Vulkan") }
        val renderer = p.optString("rendererPlugin", "native").takeIf { it in renderers } ?: "native"
        val isAngle = rendererOpts.any { it.optString("identity") == renderer && it.optString("backend") == "angle" }
        val dxvk = rendererOpts.any { it.optString("identity") == renderer && it.optString("backend") == "dxvk" }
        val supportsAstc = renderer == "native" || isAngle || renderer == "vulkan"

        val dispPanel = PanelOut(title = ui.t("Display"))
        val customEn = p.optBoolean("customResolutionEnabled")
        val fixed1080 = p.optBoolean("fixed1080p")
        val pct = p.optInt("renderResolutionPercent", 100).coerceIn(25, 100)
        val cw = p.optInt("customResolutionWidth").takeIf { it in LauncherSettings.MIN_CUSTOM_RESOLUTION_WIDTH..LauncherSettings.MAX_CUSTOM_RESOLUTION_WIDTH } ?: LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH
        val ch = p.optInt("customResolutionHeight").takeIf { it in LauncherSettings.MIN_CUSTOM_RESOLUTION_HEIGHT..LauncherSettings.MAX_CUSTOM_RESOLUTION_HEIGHT } ?: LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT
        val dm = context.resources.displayMetrics
        val (effW, effH) = computeEffectiveResolution(dm.widthPixels, dm.heightPixels, pct, fixed1080, customEn, cw, ch)
        val is1600 = customEn && cw == LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH && ch == LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT
        val stagePct = listOf(25, 40, 55, 70, 85, 100)
        val resPresets = stagePct.map { v -> ChipOut("$v%", "res.percent:$v", !customEn && !fixed1080 && nearestResolutionStageIndex(pct) == stagePct.indexOf(v)) } +
            listOf(
                ChipOut("1600×720", "res.1600", is1600),
                ChipOut("2400×1080", "res.1080p", !customEn && fixed1080),
                ChipOut(if (customEn && !is1600) "${cw}×${ch}" else ui.t("Custom"), "res.custom", customEn && !is1600),
            )
        dispPanel.blocks.add(
            BlockOut.SliderBlock(
                id = 103,
                title = ui.t("Internal Rendering Resolution"),
                value = pct,
                min = 25,
                max = 100,
                step = 15,
                valueText = "${effW}×${effH}",
                unit = "%",
                actionPrefix = "slider:res",
                editAction = "res.custom",
                presets = resPresets,
            ),
        )
        val keepAspect = p.optBoolean("keepAspectRatio", false)
        dispPanel.blocks.add(
            BlockOut.ToggleRow(
                ui.t("Keep aspect ratio (no stretch)"),
                ui.t("Letterbox/pillarbox non-native custom resolutions (e.g. 800×600, 1280×720) with black bars instead of stretching. Inactive in percentage or Decoupled UI modes."),
                keepAspect,
                action = "pref.bool:keepAspectRatio=${if (keepAspect) 0 else 1}",
            ),
        )
        val decoupled = p.optBoolean("decoupledWorldScale", false)
        dispPanel.blocks.add(
            BlockOut.ToggleRow(
                ui.t("Keep UI sharp (scale world only)"),
                ui.t("Menus, chat and HUD use native resolution at 100%. Lower values reduce GPU load and zoom out. The world uses the resolution above."),
                decoupled,
                action = "pref.bool:decoupledWorldScale=${if (decoupled) 0 else 1}",
            ),
        )
        if (decoupled) {
            val uiPct = p.optInt("uiResolutionPercent", 100).coerceIn(25, 100)
            val uiPresets = listOf(25, 50, 75, 100).map { v ->
                ChipOut("$v%", "pref.int:uiResolutionPercent=$v", uiPct == v)
            }
            dispPanel.blocks.add(
                BlockOut.SliderBlock(
                    id = 107,
                    title = ui.t("UI resolution"),
                    value = uiPct,
                    min = 25,
                    max = 100,
                    step = 5,
                    valueText = "$uiPct%",
                    unit = "%",
                    actionPrefix = "slider:uires",
                    presets = uiPresets,
                ),
            )
        }
        val drs = p.optBoolean("dynamicResolutionScale", false)
        dispPanel.blocks.add(
            BlockOut.ToggleRow(
                ui.t("Dynamic resolution scaling (experimental, world only)"),
                checked = drs,
                action = "pref.bool:dynamicResolutionScale=${if (drs) 0 else 1}",
            ),
        )
        val filters = linkedMapOf("smooth" to "Smooth (Bilinear)", "crisp" to "Crisp Pixels (Nearest)")
        if (supportsAstc) {
            filters["cas"] = "CAS Sharpen (Crisp Details)"
        }
        val filter = p.optString("worldUpscaleFilter").takeIf { it in filters } ?: "smooth"
        dispPanel.blocks.add(BlockOut.ChipsRow(ui.t("Display Upscale Filter"), chips = filters.map { (id, label) ->
            ChipOut(ui.t(label), "pref.set:worldUpscaleFilter=$id", filter == id)
        }))
        val fpsCap = p.optInt("gameFrameRateCap", 60)
            .let { if (LauncherSettings.isValidFrameRateCap(it)) it else 60 }
        val isUnlimitedCap = fpsCap == LauncherSettings.UNLIMITED_FRAME_RATE_CAP
        val fpsPresets = LauncherSettings.FRAME_RATE_CAP_PRESETS.map { preset ->
            val label = if (preset == LauncherSettings.UNLIMITED_FRAME_RATE_CAP) ui.t("Unlimited") else "$preset FPS"
            ChipOut(label, "pref.int:gameFrameRateCap=$preset", fpsCap == preset)
        }
        dispPanel.blocks.add(
            BlockOut.SliderBlock(
                id = 108,
                title = ui.t("Game frame rate cap"),
                value = if (isUnlimitedCap) LauncherSettings.MAX_FRAME_RATE_CAP else fpsCap,
                min = LauncherSettings.MIN_FRAME_RATE_CAP,
                max = LauncherSettings.MAX_FRAME_RATE_CAP,
                step = 5,
                valueText = if (isUnlimitedCap) ui.t("Unlimited") else "$fpsCap FPS",
                unit = " FPS",
                actionPrefix = "slider:fpsCap",
                editAction = "prompt:settings.fpsCap:$fpsCap|${LauncherSettings.MIN_FRAME_RATE_CAP}|${LauncherSettings.MAX_FRAME_RATE_CAP}",
                presets = fpsPresets,
            ),
        )
        val highHz = p.optBoolean("highRefreshRate", true)
        dispPanel.blocks.add(BlockOut.ToggleRow(ui.t("Unlock high refresh rate"), ui.t("Request the highest display refresh rate supported"), highHz, action = "pref.bool:highRefreshRate=${if (highHz) 0 else 1}"))

        val plugins = ui.state.optJSONArray("rendererPlugins").objects()
        val rendererChips = renderers.map { (id, lbl) -> ChipOut(ui.t(lbl), "pref.set:rendererPlugin=$id", renderer == id) }
        val selectedVulkanDriver = p.optString("vulkanDriver", "system")
        val hasSystemVulkan13 = android.os.Build.VERSION.SDK_INT >= 33 &&
            context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x00403000)
        val dxvkWarning = if (dxvk && selectedVulkanDriver == "system" && !hasSystemVulkan13) {
            ui.t("DXVK requires Vulkan 1.3. This device will use OpenGL ES 3 instead. Adreno users can switch to Turnip.")
        } else {
            ""
        }
        dispPanel.blocks.add(BlockOut.ChipsRow(title = ui.t("Rendering Mode"), warning = dxvkWarning, chips = rendererChips))
        if (plugins.isNotEmpty()) {
            dispPanel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("Renderer Plugins"),
                    buttons = listOf(BtnOut(ui.t("Manage"), "settings.rendererPlugins")),
                ),
            )
        }
        out.add(dispPanel)

        val driversPanel = PanelOut(title = ui.t("Game Rendering"))
        if (supportsAstc) {
            val deviceInfo = ui.state.optJSONObject("deviceInfo")
            val totalRamMiB = (deviceInfo?.optInt("totalRamMiB", ui.state.optInt("deviceTotalRamMiB", 0)) ?: ui.state.optInt("deviceTotalRamMiB", 0)).toLong()
            val recTier = deviceInfo?.optString("recommendedEngineTier").orEmpty().ifBlank { "mid" }
            val astc = GameRuntime.resolveTextureMemorySaving(
                preferences = p,
                supportsAstc = supportsAstc,
                recommendedTier = recTier,
                totalRamMiB = totalRamMiB,
                is64Bit = Process.is64Bit(),
            ).enabled
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Save texture memory (Experimental)"), ui.t("Compresses game and mod textures on devices that support ASTC. First launch may be slower and some texture detail may change. Applies after restarting the game."), astc, action = "pref.bool:textureMemorySaving=${if (astc) 0 else 1}"))
            val disk = p.optBoolean("textureOriginalsOnDisk", true)
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Store texture backups on disk (Experimental)"), checked = disk, action = "pref.bool:textureOriginalsOnDisk=${if (disk) 0 else 1}"))
        }
        if (renderer == "native" || isAngle) {
            val low = p.optBoolean("shaderLowPrecision", false)
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Low-Precision Shaders (mediump, Experimental)"),
                checked = low, action = "pref.bool:shaderLowPrecision=${if (low) 0 else 1}"))
            val gles = p.optBoolean("glesDiscardTargets", false)
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("GLES offscreen rendering optimization (experimental)"), checked = gles, action = "pref.bool:glesDiscardTargets=${if (gles) 0 else 1}"))
        }
        if (renderer == "vulkan" || dxvk || isAngle) {
            val compat = ui.state.optBoolean("customVulkanSupported")
            val adrenoTurnip = ui.state.optBoolean("bundledTurnipSupported")
            val drivers = linkedMapOf("system" to ui.t("System driver (default)"))
            if (compat && adrenoTurnip) drivers["turnip"] = ui.t("Turnip (experimental, Adreno only)")
            if (compat) ui.state.optJSONArray("customVulkanDrivers").objects().forEach { drivers[it.getString("id")] = it.getString("name") }
            val selDrv = p.optString("vulkanDriver", "system").takeIf { it in drivers } ?: "system"
            driversPanel.blocks.add(BlockOut.ChipsRow(ui.t("Vulkan driver"), chips = drivers.map { (id, lbl) -> ChipOut(lbl, "pref.set:vulkanDriver=$id", selDrv == id) }))
            if (compat && adrenoTurnip && selDrv != "system") {
                val sysmem = p.optBoolean("turnipSysmem", false)
                driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Turnip system memory rendering (experimental)"), checked = sysmem, action = "pref.bool:turnipSysmem=${if (sysmem) 0 else 1}"))
            }
            if (compat) {
                val btns = mutableListOf(BtnOut(ui.t("Import driver ZIP"), "import:vulkan-driver", enabled = !ui.state.optBoolean("busy")))
                if (selDrv != "system" && selDrv != "turnip") btns.add(BtnOut(ui.t("Delete"), "turnip.delete:$selDrv", style = 3))
                driversPanel.blocks.add(BlockOut.ActionRow(ui.t("Custom Vulkan drivers"), buttons = btns))
            }
            if (renderer == "vulkan") {
                val vdiag = p.optBoolean("vulkanDiagnostics", false)
                driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Vulkan performance logging"), checked = vdiag, action = "pref.bool:vulkanDiagnostics=${if (vdiag) 0 else 1}"))
            }
        }
        val armed = ui.state.optBoolean("renderDiagnosticsArmed")
        driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Diagnose next game launch only"), checked = armed, action = "renderDiag.arm:${if (armed) 0 else 1}"))
        if (ui.state.optBoolean("hasRenderReport")) {
            driversPanel.blocks.add(BlockOut.ActionRow(ui.t("Latest rendering diagnostics"), buttons = listOf(BtnOut(ui.t("Export report"), "renderDiag.share"))))
        }

        out.add(driversPanel)
    }

    private fun buildPerformance(ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val p = ui.preferences
        val deviceInfo = ui.state.optJSONObject("deviceInfo")

        // --- Panel 1: Quick Performance Profile ---
        data class Prof(
            val id: String, val name: String, val tag: String, val summary: String,
            val fps: Int, val bat: Int, val heat: Int,
            val cpu: String, val adpf: String, val thermal: String, val gc: String, val warn: String = "",
        )
        val profiles = listOf(
            Prof("power-saving", "Power Saving", "Cool", "Longest battery, lowest heat", 2, 4, 1, "OS default (efficiency friendly)", "Relaxed (115% frame target)", "Early step-down (light warmth)", "Gentle heap compaction to save power"),
            Prof("balanced", "Balanced mode", "Recommended", "Smooth play & steady thermals", 3, 3, 2, "OS default scheduler", "Standard (100% frame target)", "Standard step-down (throttling)", "Sustained low-latency GC"),
            Prof("high", "High performance", "Powerful", "Big-core pinning for boss fights & heavy mods", 4, 2, 3, "Main thread on performance cores (nice=-2)", "Proactive (92% frame target)", "Late step-down (severe warmth)", "Low-latency GC + larger Gen0 budget"),
            Prof("max", "Max", "Peak", "Higher frame rates and performance-core priority, with faster heat and battery use", 4, 1, 4, "Performance-core affinity + main-thread priority boost (nice=-4)", "Aggressive (85% frame target)", "No launcher step-down (OS safety only)", "Max Gen0 headroom, minimal GC pauses", "Peak performance pushes CPU and ADPF targets hardest for maximum FPS. Your device will warm up faster and drain battery sooner."),
            Prof("ultra", "Extreme performance", "Extreme", "78% ADPF target + extreme Gen0 + high GPU clock + MAILBOX", 4, 1, 4, "Performance-core affinity + extreme main-thread priority (nice=-6)", "Extreme target (78% frame budget)", "Extreme thermal policy (system hardware emergency protection only)", "Extreme Gen0 headroom + 99% high-memory threshold", "Extreme performance maximizes CPU priority, ADPF frame targets, GPU clocks, and GC headroom. A cooling fan is recommended."),
        )
        val rawProfile = p.optString("performanceProfile", "balanced")
        val isCustom = rawProfile == PerfCustomConfig.PROFILE_CUSTOM
        val activeId = if (isCustom) PerfCustomConfig.PROFILE_CUSTOM else PerfCustomConfig.normalizeBase(rawProfile)
        val curProf = profiles.find { it.id == activeId } ?: profiles[1]
        val effCpu = PerfCustomConfig.effectiveCpu(p, activeId)
        val effAdpf = PerfCustomConfig.effectiveAdpf(p, activeId)
        val effThermal = PerfCustomConfig.effectiveThermal(p, activeId)
        val effGc = PerfCustomConfig.effectiveGc(p, activeId)
        val perfPanel = PanelOut(title = ui.t("Performance Profile"))
        perfPanel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("Recommended profile: Balanced"),
                badge = if (isCustom) ui.t("Custom performance") else "",
                buttons = if (activeId != "balanced") listOf(BtnOut(ui.t("Restore recommended"), "pref.set:performanceProfile=balanced")) else emptyList(),
            ),
        )
        perfPanel.blocks.add(
            BlockOut.OptionCards(
                colsWide = 5,
                cards = profiles.map {
                    CardOut(ui.t(it.name), ui.t(it.tag), ui.t(it.summary), !isCustom && it.id == activeId, it.id == "balanced", "pref.set:performanceProfile=${it.id}")
                },
            ),
        )
        val (fpsDots, batDots, heatDots) = if (!isCustom) {
            Triple(curProf.fps, curProf.bat, curProf.heat)
        } else {
            fun scoreOf(v: String) = when (v) { "power-saving" -> 1; "high" -> 3; "max", "ultra" -> 4; else -> 2 }
            val scCpu = scoreOf(effCpu)
            val scAdpf = if (effAdpf == "off") 2 else scoreOf(effAdpf)
            val scTh = scoreOf(effThermal)
            val scGc = scoreOf(effGc)
            val fps = ((((scCpu * 2 + scAdpf * 2 + scTh + scGc) + 3) / 6) + 1).coerceIn(1, 4)
            val heat = (((scCpu * 2 + scAdpf + scTh * 2) + 2) / 5).coerceIn(1, 4)
            Triple(fps, (5 - heat).coerceIn(1, 4), heat)
        }
        perfPanel.blocks.add(
            BlockOut.MeterBar(
                metrics = listOf(
                    MetricOut(ui.t("FPS"), fpsDots),
                    MetricOut(ui.t("Battery"), batDots),
                    MetricOut(ui.t("Heat"), heatDots, warnHigh = true),
                ),
                toggleLabel = ui.t(if (cfg.perfDetailsExpanded) "Hide policy details" else "Engine details"),
                toggleAction = "settings.togglePerfDetails",
            ),
        )
        if (cfg.perfDetailsExpanded) {
            perfPanel.blocks.add(
                BlockOut.KeyValueGrid(
                    listOf(
                        ui.t("CPU scheduling") to ui.t(PerfCustomConfig.cpuDesc(effCpu, activeId == "power-saving")),
                        ui.t("ADPF Frame Target") to ui.t(PerfCustomConfig.adpfDesc(effAdpf)),
                        ui.t("Thermal Policy") to ui.t(PerfCustomConfig.thermalDesc(effThermal)),
                        ui.t(".NET GC Budget") to ui.t(PerfCustomConfig.gcDesc(effGc)),
                    ),
                ),
            )
        }
        perfPanel.blocks.add(
            BlockOut.ActionRow(
                title = "CPU ${ui.t(PerfCustomConfig.cpuShort(effCpu))} · ADPF ${ui.t(PerfCustomConfig.adpfShort(effAdpf))} · ${ui.t("Cooling")} ${ui.t(PerfCustomConfig.thermalShort(effThermal))} · GC ${ui.t(PerfCustomConfig.gcShort(effGc))}",
                buttons = listOf(BtnOut(ui.t(if (cfg.perfCustomExpanded) "Hide settings" else "Custom performance"), "settings.togglePerfCustom", style = 2)),
            ),
        )
        if (cfg.perfCustomExpanded) {
            perfPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("CPU scheduling"),
                    detail = ui.t("Controls game-main-thread core affinity and scheduling priority."),
                    chips = listOf(
                        ChipOut(ui.t("System default"), "perf.custom:cpu=balanced", effCpu == "balanced"),
                        ChipOut(ui.t("Performance-core affinity"), "perf.custom:cpu=high", effCpu == "high"),
                        ChipOut(ui.t("Performance cores + boost"), "perf.custom:cpu=max", effCpu == "max"),
                        ChipOut(ui.t("Extreme priority boost"), "perf.custom:cpu=ultra", effCpu == "ultra"),
                    ),
                ),
            )
            perfPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("ADPF Frame Target"),
                    detail = ui.t("Frame-time budget reported to the system power manager. Lower values are more aggressive."),
                    chips = listOf(
                        ChipOut(ui.t("115% relaxed"), "perf.custom:adpf=power-saving", effAdpf == "power-saving"),
                        ChipOut(ui.t("100% standard"), "perf.custom:adpf=balanced", effAdpf == "balanced"),
                        ChipOut(ui.t("92% active"), "perf.custom:adpf=high", effAdpf == "high"),
                        ChipOut(ui.t("85% aggressive"), "perf.custom:adpf=max", effAdpf == "max"),
                        ChipOut(ui.t("78% extreme"), "perf.custom:adpf=ultra", effAdpf == "ultra"),
                        ChipOut(ui.t("Close"), "perf.custom:adpf=off", effAdpf == "off"),
                    ),
                ),
            )
            perfPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Thermal Policy"),
                    detail = ui.t("Controls the launcher threshold for reducing load as the device heats up."),
                    chips = listOf(
                        ChipOut(ui.t("Earlier load reduction"), "perf.custom:thermal=power-saving", effThermal == "power-saving"),
                        ChipOut(ui.t("Standard steps"), "perf.custom:thermal=balanced", effThermal == "balanced"),
                        ChipOut(ui.t("Delayed load reduction"), "perf.custom:thermal=high", effThermal == "high"),
                        ChipOut(ui.t("System protection only"), "perf.custom:thermal=max", effThermal == "max"),
                        ChipOut(ui.t("Extreme protection"), "perf.custom:thermal=ultra", effThermal == "ultra"),
                    ),
                ),
            )
            perfPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t(".NET GC Budget"),
                    detail = ui.t("Adjusts CoreCLR managed-heap compaction and Gen0 memory budget."),
                    chips = listOf(
                        ChipOut(ui.t("Gentle compaction"), "perf.custom:gc=power-saving", effGc == "power-saving"),
                        ChipOut(ui.t("Low latency"), "perf.custom:gc=balanced", effGc == "balanced"),
                        ChipOut(ui.t("Large Gen0"), "perf.custom:gc=high", effGc == "high"),
                        ChipOut(ui.t("Maximum Gen0"), "perf.custom:gc=max", effGc == "max"),
                        ChipOut(ui.t("Extreme Gen0"), "perf.custom:gc=ultra", effGc == "ultra"),
                    ),
                ),
            )
        }
        val isExtremeSelected = activeId == "max" || activeId == "ultra" || (isCustom && (effCpu in setOf("max", "ultra") || effAdpf in setOf("max", "ultra") || effThermal in setOf("max", "ultra")))
        if (isExtremeSelected) {
            val warnMsg = when {
                activeId == "ultra" -> "Extreme performance maximizes CPU priority, ADPF frame targets, GPU clocks, and GC headroom. A cooling fan is recommended."
                isCustom -> "This custom profile includes aggressive max/ultra settings. The device may heat up faster and use more power."
                else -> "Peak performance pushes CPU and ADPF targets hardest for maximum FPS. Your device will warm up faster and drain battery sooner."
            }
            perfPanel.blocks.add(BlockOut.Banner(ui.t(warnMsg), tone = 2))
        } else {
            perfPanel.blocks.add(BlockOut.Banner(ui.t("Performance Profile only tunes CPU scheduling, ADPF hints, thermal policy, and GC budgets. Resolution, refresh rate, ASTC, and renderer stay independent. Saved per instance; applies on next launch.")))
        }
        out.add(perfPanel)

        // --- Panel 3: Memory & Game Effects (Essential everyday controls) ---
        val mobilePerfOn = ui.state.optJSONArray("patches").objects().any { it.optString("id") == "mobile-perf" && it.optBoolean("enabled") }
        buildEngineEffectsPanel(ui, cfg, deviceInfo, mobilePerfOn, out)

        val memPanel = PanelOut(title = ui.t("Game & Runtime"))
        val model = deviceInfo?.optString("model").orEmpty().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
        val soc = deviceInfo?.optString("soc").orEmpty()
        val gpu = deviceInfo?.optString("gpu").orEmpty()
        val cpuCores = deviceInfo?.optInt("cpuCores", Runtime.getRuntime().availableProcessors()) ?: Runtime.getRuntime().availableProcessors()
        val androidVer = deviceInfo?.optString("androidVersion").orEmpty().ifBlank { Build.VERSION.RELEASE.orEmpty() }
        val is64 = deviceInfo?.optBoolean("is64Bit", Process.is64Bit()) ?: Process.is64Bit()
        val totalRamMiB = cfg.liveTotalRamMiB.takeIf { it > 0 }
            ?: deviceInfo?.optInt("totalRamMiB", ui.state.optInt("deviceTotalRamMiB", 0))
            ?: ui.state.optInt("deviceTotalRamMiB", 0)
        val availRamMiB = if (cfg.liveTotalRamMiB > 0) cfg.liveAvailRamMiB else deviceInfo?.optInt("availableRamMiB", 0) ?: 0
        val autoHeapMiB = deviceInfo?.optInt("autoHeapLimitMiB", 0) ?: 0
        val safeMaxHeapMiB = (deviceInfo?.optInt("safeMaxHeapLimitMiB", LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB)
            ?: LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB).coerceAtLeast(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB)

        val enabledMods = ui.state.optJSONArray("mods").objects().filter { it.optBoolean("enabled") && !it.optBoolean("builtin") }
        val heavyDetected = enabledMods.filter { it.optString("id").lowercase(Locale.ROOT) in heavyMods }
        val heavyNames = heavyDetected.take(3).map { it.optString("title").ifBlank { it.optString("id") } }

        val recGcMode = when {
            !is64 || totalRamMiB in 1..4608 -> if (heavyDetected.isNotEmpty() || enabledMods.size >= 8) "aggressive" else "balanced"
            totalRamMiB in 4609..6656 -> when {
                heavyDetected.size >= 3 || enabledMods.size >= 20 -> "aggressive"
                heavyDetected.size >= 2 || enabledMods.size >= 12 -> "balanced"
                else -> "default"
            }
            else -> if (enabledMods.size >= 40) "balanced" else "default"
        }
        val recHeapMiB = if (is64 && totalRamMiB > 6656 && (heavyDetected.size >= 3 || enabledMods.size >= 25)) {
            val t = (((totalRamMiB * 65L) / 100L) / 1024L * 1024L).toInt().coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxHeapMiB)
            if (t > autoHeapMiB) t else 0
        } else 0
        val gcLabels = linkedMapOf("default" to "Follow profile", "balanced" to "Balanced", "aggressive" to "Save more memory")
        val curGc = p.optString("managedMemoryMode", "default")
        val savedHeapMiB = p.optInt("managedHeapLimitMiB", 0).let { if (it == 0) 0 else it.coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxHeapMiB) }
        val matchesRec = curGc == recGcMode && (!is64 || savedHeapMiB == recHeapMiB)
        val recDetail = ui.t("Suggested: GC={gc} · Heap={heap}")
            .replace("{gc}", ui.t(gcLabels[recGcMode] ?: recGcMode))
            .replace("{heap}", if (recHeapMiB > 0) fmtMiB(recHeapMiB) else ui.t("Auto (Recommended)"))

        memPanel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("Suggested RAM Setup"),
                detail = recDetail,
                badge = if (matchesRec) ui.t("Already optimal") else "",
                buttons = if (matchesRec) emptyList() else listOf(BtnOut(ui.t("Apply all"), "settings.applyRamRec:$recGcMode|$recHeapMiB", style = 1)),
            ),
        )

        if (!is64) {
            memPanel.blocks.add(BlockOut.ActionRow(title = ui.t(".NET Heap Limit"), badge = ui.t("64-bit only")))
        } else {
            val sMin = LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB
            val sMax = safeMaxHeapMiB.coerceAtLeast(sMin)
            val liveAuto = GameRuntime.autoManagedHeapLimitMiB(totalRamMiB.toLong() * 1024L * 1024L, availRamMiB.toLong() * 1024L * 1024L)
            val defMiB = (if (liveAuto > 0) liveAuto else autoHeapMiB).coerceIn(sMin, sMax)
            val effMiB = (if (savedHeapMiB > 0) savedHeapMiB else defMiB).coerceIn(sMin, sMax)
            val gbPresets = (1..12).map { it * 1024 }.filter { it in sMin..sMax }
                .map { mib -> ChipOut("${mib / 1024} GB", "pref.int:managedHeapLimitMiB=$mib", effMiB == mib) }
            val usedMiB = (totalRamMiB - availRamMiB).coerceAtLeast(0)
            val usedPct = (usedMiB.toFloat() / totalRamMiB.coerceAtLeast(1)).coerceIn(0f, 1f)
            val allocPct = (effMiB.toFloat() / totalRamMiB.coerceAtLeast(1)).coerceIn(0f, (1f - usedPct).coerceAtLeast(0f))
            val overAvail = availRamMiB > 0 && effMiB > availRamMiB
            val highWarn = savedHeapMiB > 0 && totalRamMiB > 0 && effMiB > (totalRamMiB * 65) / 100
            val heapWarn = when {
                overAvail -> ui.t("Allocation exceeds currently available memory and may cause the OS to terminate the game.")
                highWarn -> ui.t("Above 65% of device RAM may cause Android to terminate the game without a crash log.")
                else -> ""
            }
            memPanel.blocks.add(
                BlockOut.SliderBlock(
                    id = 101,
                    title = ui.t(".NET Heap Limit"),
                    value = effMiB,
                    min = sMin,
                    max = sMax,
                    step = 64,
                    valueText = "${effMiB}MB",
                    unit = "MB",
                    actionPrefix = "slider:heap",
                    editAction = "prompt:settings.heap:$effMiB|$sMin|$sMax",
                    presets = gbPresets,
                    warning = heapWarn,
                ),
            )
            if (totalRamMiB > 0) {
                memPanel.blocks.add(
                    BlockOut.RamBar(
                        usedPct = usedPct,
                        allocPct = allocPct,
                        overAvail = overAvail,
                        leftText = "${ui.t("Used")}: ${usedMiB}MB / ${totalRamMiB}MB",
                        rightText = "${ui.t("Allocated")}: ${effMiB}MB",
                    ),
                )
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val background = p.optBoolean("backgroundModLoading", false)
            memPanel.blocks.add(BlockOut.ToggleRow(
                ui.t("Load mods in the background"),
                ui.t("Keep loading mods while using other apps. On some devices this can prevent the system FPS monitor from showing a reading. Takes effect on the next game launch."),
                background, action = "pref.bool:backgroundModLoading=${if (background) 0 else 1}",
            ))
        }
        val presetBusy = ui.state.optBoolean("busy")
        memPanel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("Settings preset"),
                detail = ui.t("Export or import performance and rendering settings."),
                buttons = listOf(
                    BtnOut(ui.t("Export"), "settings.exportPreset", enabled = !presetBusy),
                    BtnOut(ui.t("Import"), "settings.importPreset", enabled = !presetBusy),
                ),
            ),
        )
        out.add(memPanel)

        // --- Panel 4: Advanced & Power-User Settings (Collapsed by default for normal users!) ---
        val advPanel = PanelOut(
            title = ui.t("Advanced"),
            collapsible = true,
            expanded = cfg.advancedSettingsExpanded,
            expandAction = "settings.toggleAdvanced",
        )
        if (cfg.advancedSettingsExpanded) {
            // Runtime & GC
            val supported = ui.state.optJSONArray("dotnetRuntimes") ?: JSONArray()
            if (supported.length() == 1) {
                advPanel.blocks.add(BlockOut.ActionRow(ui.t(".NET runtime"), ".NET ${supported.getString(0)}"))
            } else if (supported.length() > 1) {
                fun runtimeChoice(component: Boolean) {
                    val key = if (component) "componentRuntime" else "dotnetRuntime"
                    val selected = p.optString(key, if (component) DotnetRuntime.FOLLOW_GAME else supported.getString(0))
                    val chips = buildList {
                        if (component) add(ChipOut(ui.t("Match game"), "pref.set:$key=${DotnetRuntime.FOLLOW_GAME}", selected == DotnetRuntime.FOLLOW_GAME))
                        for (i in 0 until supported.length()) {
                            val version = supported.getString(i)
                            val installed = ui.state.optBoolean("net${version}Installed")
                            add(ChipOut(if (installed) ".NET $version ✓" else ".NET $version", "pref.set:$key=$version", selected == version))
                        }
                    }
                    advPanel.blocks.add(BlockOut.ChipsRow(
                        ui.t(if (component) "C# component runtime" else ".NET runtime"),
                        detail = if (component) ui.t("Used across all instances for Steam, GOG, mod builds and C# analysis. Fully close and reopen the launcher after switching.") else "",
                        chips = chips,
                    ))
                    if (selected != DotnetRuntime.FOLLOW_GAME && ui.state.optBoolean("net${selected}DownloadSupported") &&
                        !ui.state.optBoolean("net${selected}Installed")) {
                        val action = if (component) "runtime.component:$selected" else "runtime.download:$selected"
                        val active = ui.state.optString("operation") == "runtime.download$selected" && ui.state.optBoolean("busy")
                        advPanel.blocks.add(BlockOut.ActionRow(".NET $selected", buttons = listOf(
                            BtnOut(ui.t(if (active) "Downloading" else "Download runtime"), action, style = 1, enabled = !ui.state.optBoolean("busy")),
                        )))
                    }
                }
                runtimeChoice(false)
                runtimeChoice(true)
            }
            advPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t(".NET memory reclamation"),
                    chips = gcLabels.map { (id, lbl) -> ChipOut(ui.t(lbl), "pref.set:managedMemoryMode=$id", curGc == id) },
                ),
            )

            // Engine & Scheduler toggles
            val fastLoad = p.optBoolean("modLoadFastPath", true)
            advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Faster Mod Loading"), ui.t("Accelerates mod compilation and asset loading to cut startup time and heat. Turn off when troubleshooting mod crashes. Applies on the next launch."), fastLoad, action = "pref.bool:modLoadFastPath=${if (fastLoad) 0 else 1}"))
            val adpf = p.optBoolean("adpfEnabled", true)
            advPanel.blocks.add(BlockOut.ToggleRow(ui.t("ADPF performance hints"), ui.t("Reports frame timing and game state to Android PowerHAL. Turn off if FPS decays over time on newer devices to use system scheduling. Applies on next launch."), adpf, action = "pref.bool:adpfEnabled=${if (adpf) 0 else 1}"))
            val swappy = p.optBoolean("swappyEnabled", true)
            advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Swappy frame pacing"), ui.t("Uses Android Game SDK for VSync pacing. Turn off if FPS is unexpectedly low or uneven to present directly. Applies on next launch."), swappy, action = "pref.bool:swappyEnabled=${if (swappy) 0 else 1}"))
            val curAudio = p.optString("audioDriver", "auto").takeIf { it in LauncherSettings.AUDIO_DRIVERS } ?: "auto"
            val audioChips = listOf(
                ChipOut(ui.t("Auto"), "pref.set:audioDriver=auto", curAudio == "auto"),
                ChipOut("AAudio", "pref.set:audioDriver=aaudio", curAudio == "aaudio"),
                ChipOut("OpenSL ES", "pref.set:audioDriver=openslES", curAudio == "openslES"),
            )
            advPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Audio driver"),
                    detail = ui.t("Try OpenSL ES if Bluetooth headphones have severe audio delay on your device. Applies on next launch."),
                    chips = audioChips,
                ),
            )

            val gameCores = p.optString("gameCores", "profile")
            val idsArr = deviceInfo?.optJSONArray("cpuIds")
            val availCpus = List(idsArr?.length() ?: 0) { idsArr!!.getInt(it) }
            val selectedCpus = gameCores.split(',').mapNotNull(String::toIntOrNull).toSet()
            val coreMode = if (selectedCpus.isEmpty()) gameCores else "custom"
            val coreChips = mutableListOf(
                ChipOut(ui.t("Follow profile"), "pref.set:gameCores=profile", coreMode == "profile"),
                ChipOut(ui.t("System scheduling"), "pref.set:gameCores=system", coreMode == "system"),
            )
            if (availCpus.isNotEmpty()) {
                coreChips.add(ChipOut(ui.t("Custom cores"), "pref.set:gameCores=${availCpus.joinToString(",")}", coreMode == "custom"))
            }
            advPanel.blocks.add(BlockOut.ChipsRow(title = ui.t("Game thread CPU cores"), chips = coreChips))
            if (selectedCpus.isNotEmpty()) {
                advPanel.blocks.add(
                    BlockOut.ChipsRow(
                        chips = availCpus.map { id ->
                            val active = id in selectedCpus
                            val next = (if (active) selectedCpus - id else selectedCpus + id).sorted().joinToString(",")
                            ChipOut("CPU $id", "pref.set:gameCores=$next", active, enabled = selectedCpus != setOf(id))
                        },
                    ),
                )
            }
            if (p.optInt("gameFrameRateCap", 60) > 0) {
                val st = p.optBoolean("steadyCores", false)
                advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Save CPU power at a steady frame cap"), checked = st, action = "pref.bool:steadyCores=${if (st) 0 else 1}"))
            }
            if (deviceInfo?.optBoolean("kgslAvailable") == true) {
                val gh = p.optBoolean("gpuHighClock", false)
                advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Adreno GPU high clock (experimental)"), checked = gh, action = "pref.bool:gpuHighClock=${if (gh) 0 else 1}"))
            }

            // System, Extras & Device Info
            if (ui.state.optBoolean("discordPresenceAvailable")) {
                val dpOn = p.optBoolean("discordPresence", true)
                advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Discord Rich Presence"), checked = dpOn, action = "pref.bool:discordPresence=${if (dpOn) 0 else 1}"))
            }
            val modDevInst = ui.state.optBoolean("modDevelopmentInstalled")
            advPanel.blocks.add(
                BlockOut.ActionRow(
                    ui.t("Mod development environment"),
                    badge = if (modDevInst) ui.t("Installed") else "",
                    buttons = if (modDevInst) emptyList() else listOf(BtnOut(ui.t("Download development environment"), "settings.downloadModDev", enabled = !ui.state.optBoolean("busy"))),
                ),
            )
            if (cfg.childProcessStatus != "unsupported") {
                val cDetail = when (cfg.childProcessStatus) {
                    "unrestricted" -> "Child process restrictions are disabled."
                    "restricted" -> "Android is restricting child processes."
                    else -> "Check the switch in system settings."
                }
                advPanel.blocks.add(BlockOut.ActionRow(ui.t("Disable child process restrictions"), ui.t(cDetail), buttons = listOf(BtnOut(ui.t("Open Developer options"), "settings.devOptions"))))
            }
            advPanel.blocks.add(BlockOut.ActionRow(ui.t("Launch arguments"), buttons = listOf(BtnOut(ui.t("Edit Arguments"), "prompt:settings.launchArgs"))))

            val deviceLine = buildString {
                append(model)
                val arch = if (is64) "64-bit" else "32-bit"
                if (androidVer.isNotEmpty()) append(" · Android $androidVer ($arch)") else append(" ($arch)")
                if (soc.isNotEmpty()) append(" · $soc (${cpuCores}C)") else append(" · ${cpuCores}C")
                if (gpu.isNotEmpty()) append(" · $gpu")
            }
            val ramLine = if (totalRamMiB > 0) ui.t("RAM {total} ({avail} free)").replace("{total}", fmtMiB(totalRamMiB)).replace("{avail}", fmtMiB(availRamMiB)) else ""
            val modsLine = if (heavyDetected.isNotEmpty()) {
                ui.t("{count} enabled mods ({heavy} heavy: {names})")
                    .replace("{count}", enabledMods.size.toString())
                    .replace("{heavy}", heavyDetected.size.toString())
                    .replace("{names}", heavyNames.joinToString(ui.t(", ")))
            } else ui.t("{count} enabled mods").replace("{count}", enabledMods.size.toString())
            advPanel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("Device & Memory Info"),
                    detail = listOf(deviceLine, ramLine, modsLine).filter(String::isNotEmpty).joinToString("\n"),
                    buttons = listOf(BtnOut(ui.t("Copy Specs"), "settings.copyDeviceSpecs")),
                ),
            )
        }
        out.add(advPanel)
    }

    private fun buildEngineEffectsPanel(
        ui: LauncherUi,
        cfg: RustSettingsState,
        deviceInfo: JSONObject?,
        mobilePerfOn: Boolean,
        out: MutableList<PanelOut>,
    ) {
        val recTier = deviceInfo?.optString("recommendedEngineTier")?.takeIf { it in EngineEffectsConfig.TIERS } ?: "mid"
        val saved = ui.state.optJSONObject("engineEffects") ?: EngineEffectsConfig.preset(recTier).put("tier", recTier)
        val activeTier = saved.optString("tier").ifBlank { EngineEffectsConfig.detectTier(saved) }
        val dust = saved.optInt("MaxActiveDustBudget", 2000).coerceIn(EngineEffectsConfig.MIN_DUST_BUDGET, EngineEffectsConfig.MAX_DUST_BUDGET)
        val lighting = saved.optInt("LightingUpdateBudget", 1).coerceIn(EngineEffectsConfig.MIN_LIGHTING_BUDGET, EngineEffectsConfig.MAX_LIGHTING_BUDGET)
        val rtCadence = saved.optInt("RenderTargetCadence", 2).coerceIn(EngineEffectsConfig.MIN_RT_CADENCE, EngineEffectsConfig.MAX_RT_CADENCE)
        val lowMargins = saved.optBoolean("LowEndCullMargins", false)
        val thermalMode = EngineEffectsConfig.normalizeThermalMode(
            if (saved.has("ThermalStepDownMode")) saved.opt("ThermalStepDownMode") else saved.opt("ThermalAutoStepDown"),
            "on",
        )
        val tierNames = mapOf("low" to "Low-End", "mid" to "Mid-End", "high" to "High-End", "flagship" to "Flagship", "ultra" to "Ultra")
        val dustCeiling = when (recTier) { "low" -> 1200; "mid" -> 2500; "high" -> 4500; else -> 6000 }

        val panel = PanelOut(
            title = ui.t("Game Effects & Speed"),
            collapsible = true,
            expanded = cfg.engineEffectsExpanded,
            expandAction = "settings.toggleEffectsExpand",
            hasMasterToggle = true,
            masterChecked = mobilePerfOn,
            masterLabel = ui.t(if (mobilePerfOn) "On" else "Off"),
            masterAction = "effects.masterToggle:${if (mobilePerfOn) 0 else 1}|$recTier",
        )
        if (!cfg.engineEffectsExpanded) {
            out.add(panel)
            return
        }

        val recBadge = ui.t("Best for your phone: {tier}").replace("{tier}", ui.t(tierNames[recTier] ?: "Mid-End"))
        val topButtons = buildList {
            add(BtnOut(ui.t(if (cfg.engineEffectsCustomOpen) "Hide settings" else "Custom configuration"),
                "settings.toggleEffectsCustom", style = if (activeTier == "custom") 1 else 2))
            if (mobilePerfOn && activeTier != recTier) {
                add(BtnOut(ui.t("Restore recommended"), "effects.tier:$recTier"))
            }
        }
        panel.blocks.add(
            BlockOut.ActionRow(
                title = recBadge,
                badge = if (mobilePerfOn && activeTier == "custom") ui.t("Custom configuration") else "",
                buttons = topButtons,
            ),
        )
        if (!mobilePerfOn) {
            panel.blocks.add(BlockOut.Banner(ui.t("Currently Off (using vanilla game effects). Flip the switch above or tap any preset below to turn it on.")))
        }
        evaluatePerfFixesConflict(ui.state)?.let { conflict ->
            panel.blocks.add(
                BlockOut.Banner(
                    text = ui.t("⚠ \"{mods}\" mod is enabled and conflicts with the launcher's local performance fixes.").replace("{mods}", conflict.modNames.joinToString(ui.t(", "))),
                    tone = 1,
                    btnLabel = ui.t("Disable Mod"),
                    btnAction = "perfFixes.disableBanner",
                ),
            )
        }
        val knownOpt = setOf("toptimization", "highfpssupport")
        val detectedOpt = ui.state.optJSONArray("mods").objects()
            .filter { it.optBoolean("enabled") && !it.optBoolean("builtin") }
            .filter { it.optString("id").lowercase() in knownOpt || it.optString("title").lowercase().replace(" ", "") in knownOpt }
            .map { it.optString("title").ifBlank { it.optString("id") } }.distinct()
        if (detectedOpt.isNotEmpty()) {
            val names = detectedOpt.joinToString(", ")
            panel.blocks.add(
                BlockOut.Banner(
                    text = ui.t(
                        if (mobilePerfOn) "⚠ Optimization mod detected ({mods}). Stacking it with Game Effects & Speed can lower FPS — turn one off if FPS drops."
                        else "Optimization mod detected ({mods}) — keeping this off avoids double-optimization conflicts.",
                    ).replace("{mods}", names),
                    tone = if (mobilePerfOn) 1 else 0,
                ),
            )
        }

        val tiers = listOf(
            Triple("low", "Low-End", "Best FPS" to "Fewer particles, best FPS"),
            Triple("mid", "Mid-End", "Balanced" to "Smooth & balanced"),
            Triple("high", "High-End", "Pretty" to "More effects, light cooling"),
            Triple("flagship", "Flagship", "Max FX" to "Full effects, max detail"),
            Triple("ultra", "Ultra", "Extreme" to "250 particles · 4× cache · thermal scaling off"),
        )
        panel.blocks.add(
            BlockOut.OptionCards(
                colsWide = tiers.size,
                cards = tiers.map { (id, name, pair) ->
                    val isRec = recTier == id
                    CardOut(
                        title = ui.t(name),
                        tag = if (isRec) ui.t("Best") else ui.t(pair.first),
                        summary = ui.t(pair.second),
                        selected = mobilePerfOn && activeTier == id,
                        highlightedTag = isRec,
                        action = "effects.tier:$id",
                    )
                },
            ),
        )

        val lLbl = when (lighting) { 1 -> "Smooth"; 2 -> "Fast"; 3 -> "Faster"; else -> "Fastest" }
        val rLbl = when (rtCadence) { 0 -> "Off"; 1 -> "Empty Skip"; 2 -> "2x Balanced"; 3 -> "3x Faster"; else -> "4x Max" }
        val tLbl = when (thermalMode) { "on" -> "On"; "light" -> "Mild"; else -> "Off" }
        panel.blocks.add(
            BlockOut.ActionRow(
                title = "${ui.t("Particles")} $dust · ${ui.t("Lighting")} ${ui.t(lLbl)} · ${ui.t("World Cache")} ${ui.t(rLbl)} · ${ui.t("Cooling")} ${ui.t(tLbl)}",
                buttons = listOf(BtnOut(ui.t(if (cfg.engineEffectsCustomOpen) "Hide settings" else "Customize settings"), "settings.toggleEffectsCustom", style = 2)),
            ),
        )

        if (cfg.engineEffectsCustomOpen) {
            panel.blocks.add(
                BlockOut.SliderBlock(
                    id = 102,
                    title = ui.t("Particle Limit"),
                    detail = ui.t("How many sparks, dust, and spell effects show on screen at once."),
                    value = dust,
                    min = EngineEffectsConfig.MIN_DUST_BUDGET,
                    max = EngineEffectsConfig.MAX_DUST_BUDGET,
                    step = 50,
                    valueText = dust.toString(),
                    actionPrefix = "slider:dust",
                    presets = listOf(250 to "250", 600 to "${ui.t("Low")} · 600", 1500 to "1500", 2000 to "${ui.t("Medium")} · 2000", 3500 to "${ui.t("High")} · 3500", 6000 to "${ui.t("Maximum")} · 6000")
                        .map { (v, lbl) -> ChipOut(lbl, "effects.int:MaxActiveDustBudget=$v", dust == v) },
                    warning = if (dust > dustCeiling) ui.t("⚠ Above your phone's comfort range — this option may result in lower performance in big fights.") else "",
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Cool Down When Hot"),
                    detail = ui.t("Lowers some effects automatically if your phone gets hot to prevent lag."),
                    chips = listOf("on" to "On", "light" to "Mild", "off" to "Off").map { (id, lbl) ->
                        ChipOut(ui.t(lbl), "effects.str:ThermalStepDownMode=$id", thermalMode == id)
                    },
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Lighting Smoothness"),
                    detail = ui.t("How often torches and glow update. Slower updates give better FPS."),
                    chips = listOf(1 to "Smooth", 2 to "Fast", 3 to "Faster", 4 to "Fastest").map { (v, lbl) ->
                        ChipOut(ui.t(lbl), "effects.int:LightingUpdateBudget=$v", lighting == v)
                    },
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Smart World Layer Cache"),
                    detail = ui.t("Skips rebuilding empty or unchanged tile, wall, and water layers. Huge FPS boost on every phone with no visual loss."),
                    chips = listOf(0 to "Off", 1 to "Empty Skip", 2 to "2x Balanced", 3 to "3x Faster", 4 to "4x Max").map { (v, lbl) ->
                        ChipOut(ui.t(lbl), "effects.int:RenderTargetCadence=$v", rtCadence == v)
                    },
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Off-Screen Effect Range"),
                    detail = ui.t("How far outside your screen particles stay active."),
                    chips = listOf(
                        ChipOut(ui.t("Close (Less Lag)"), "effects.bool:LowEndCullMargins=1", lowMargins),
                        ChipOut(ui.t("Regular"), "effects.bool:LowEndCullMargins=0", !lowMargins),
                    ),
                ),
            )

            fun addBoolToggle(title: String, sub: String, key: String, default: Boolean = true) {
                val cur = saved.optBoolean(key, default)
                panel.blocks.add(BlockOut.ToggleRow(ui.t(title), ui.t(sub), cur, action = "effects.bool:$key=${if (cur) 0 else 1}"))
            }
            fun addPairToggle(title: String, sub: String, k1: String, k2: String) {
                val cur = saved.optBoolean(k1, true) && saved.optBoolean(k2, true)
                panel.blocks.add(BlockOut.ToggleRow(ui.t(title), ui.t(sub), cur, action = "effects.pair:$k1,$k2=${if (cur) 0 else 1}"))
            }

            panel.blocks.add(BlockOut.Divider(ui.t("Core Speed Boosts")))
            addPairToggle("Skip Off-Screen Particles", "Stops running sparks and debris you can't see on screen.", "OffscreenDustCulling", "OffscreenGoreCulling")
            addBoolToggle("Skip Off-Screen Visuals", "Skips drawing visual-only effects outside your screen (no visual change).", "OffscreenVisualDrawCulling")
            addBoolToggle("Faster Block Drawing", "Draws blocks and walls faster (no visual change).", "TileBatching")
            addPairToggle("Reduce Mini-Freezes", "Smooths out sudden stutter spikes while exploring (no visual change).", "GcSustainedLowLatency", "HotLoopPooling")
            addPairToggle("Faster Glow & Lighting", "Speeds up torch glow and game asset loading (no visual change).", "SimdLightBlur", "AssetLookupCache")
            addBoolToggle("Multi-Core Boost", "Helps your phone's fast CPU cores share work better (no visual change).", "BigLittleParallelTuning")

            panel.blocks.add(BlockOut.Divider(ui.t("Memory & Asset Loading")))
            addBoolToggle("Compact Memory & Pool Trimming", "Deduplicates bestiary entries, trims shared array pools, and clears unloaded mod references to cut RAM usage in heavy modpacks.", "CompactMemory")
            addBoolToggle("Pool Asset Buffers", "Reuses large raw-image and XNB decompression buffers to reduce RAM spikes and loading hitches.", "PoolAssetBuffers")
            addBoolToggle("Lazy Music Decoding", "Opens modded music streams only when played and closes idle tracks automatically, saving significant RAM in music packs.", "LazyMusic")
            addBoolToggle("Trim Hook IL Memory", "Releases redundant MonoMod IL clone caches after mod load to save tens of MB of RAM (restored automatically before unload).", "TrimHookMemory")
            addBoolToggle("Lazy Texture Loading (Experimental)", "Defers loading mod textures until first drawn to sharply cut RAM/VRAM usage; may cause a brief first-frame hitch on some mod sprites.", "LazyTextures")
            addBoolToggle("Background Vanilla Texture Preload (Experimental)", "Pre-decompresses nearby vanilla XNB textures in the background (24 MB cap) to reduce first-frame hitches when entering new areas.", "BackgroundXnbPreload")

            panel.blocks.add(BlockOut.Divider(ui.t("Rendering, UI & Modpack Fixes")))
            addBoolToggle("Heavy Modpack Optimizations", "Built-in targeted fixes for high-overhead hot paths in Calamity, Luminance, Calamity Entropy, Calamity Overhaul, InnoVault, Fargo's, Magic Storage, Recipe Browser, Realistic Sky, and more.", "ModPackFixes")
            addBoolToggle("Reuse & Cache UI Layer List", "Reuses the per-frame UI layer list and caches mod layer edits per tick while keeping mobile touch controls responsive.", "InterfaceListPerTick")
            addBoolToggle("Pre-frame World Sections", "Pre-frames nearby unfinished tile sections along camera movement under a small per-tick budget to prevent exploration stutters.", "PreframeSections")

            panel.blocks.add(BlockOut.Divider(ui.t("High-FPS Optimizations (>60 FPS)")))
            addBoolToggle("Spread Singleplayer World Update (Experimental)", "Spreads singleplayer world updates into half-tick intervals above 60 FPS for smoother frame pacing.", "SpreadWorldUpdate")
            addBoolToggle("Background Light Blur (Experimental)", "Runs lighting blur passes on a background thread to reduce main-thread frame time.", "BlurLightInBackground")
            addBoolToggle("Replay Entity Draws Between Ticks (Experimental)", "Reuses unchanged NPC, projectile, player, and dust draw vertices between render frames above 60 FPS.", "ReplayEntityDraws")
            addBoolToggle("Split Tick Updates (HighFPSSupport)", "Splits singleplayer world updates into 4 sub-stages when HighFPSSupport motion interpolation is active.", "SplitTicks")

            panel.blocks.add(BlockOut.Divider(ui.t("Multiplayer Optimizations")))
            addBoolToggle("Block Client Ghost Spawns", "Blocks stray client-side NPC spawns triggered when mining modded tiles in multiplayer, preventing ghost enemies.", "BlockClientTileSpawns")
            addBoolToggle("Multiplayer Tile Streaming", "Holds velocity smoothly at unloaded section edges on clients and streams upcoming sections ahead of player velocity on hosts.", "TileStreaming")
            addBoolToggle("Smooth Remote Players", "Smoothly blends server position corrections for other players in multiplayer so movement looks less jittery.", "SmoothOtherPlayers")
            addBoolToggle("Multiplayer Low-End Throttle", "Throttles far off-screen non-boss entities to 1/6 update rate in multiplayer to reduce client lag on lower-end phones.", "WeakPcMode", default = false)
            addBoolToggle("Hide Other Players' Attacks", "Skips updating and drawing other players' friendly attack projectiles in multiplayer while keeping healing, enemy, and PvP projectiles.", "HideOtherPlayersAttacks", default = false)
        }

        panel.blocks.add(BlockOut.Banner(ui.t("Adjusts in-game particles, lighting, and speed tricks only — never changes resolution, RAM, or Performance Profile. Saved per instance to userdata/PerfConfig.json; applies on next launch.")))
        out.add(panel)
    }

    private fun buildLanguage(ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val current = ui.preferences.launcherLanguage
        val languages = listOf(
            "system" to ui.t("Follow system"),
            "zh-CN" to LocalizedInputs.chineseName,
            "en" to "English",
            "ru" to "Русский",
            "es" to "Español",
            "pt" to "Português",
        )
        val panel = PanelOut(title = "")
        panel.blocks.add(
            BlockOut.ChipsRow(
                title = ui.localizedString(R.string.settings_system_language),
                chips = languages.map { (code, name) -> ChipOut(name, "pref.set:language=$code", current == code) },
            ),
        )
        out.add(panel)
        out.add(offlineTranslationPanel(ui, cfg))
    }

    private fun offlineTranslationPanel(ui: LauncherUi, cfg: RustSettingsState): PanelOut {
        val pack = cfg.translationPackage
        val translationReady = !cfg.translationBusy
        val languageName: (String) -> String = { code ->
            ui.t(when (code) {
                "zh-Hans" -> "Simplified Chinese"
                "ru" -> "Russian"
                "es" -> "Spanish"
                "pt" -> "Portuguese"
                "en" -> "English"
                else -> code
            })
        }
        val managed = pack.managedLanguage.ifBlank { "zh-Hans" }
        val installed = pack.installedLanguages.sorted().joinToString("  /  ", transform = languageName)
            .ifBlank { ui.t("None") }
        val count = pack.counts.values.sum()
        val correctionStats = listOf(
            "title" to "Names", "full" to "Full descriptions", "segment" to "Passages", "global" to "Global",
        ).joinToString("  ·  ") { (key, label) -> "${ui.t(label)} ${pack.counts[key] ?: 0}" }
        val target = when {
            pack.targetChoice.isNotEmpty() -> languageName(pack.targetChoice)
            ui.language == "zh" -> "${ui.t("Follow launcher")}  ·  ${languageName("zh-Hans")}"
            else -> "${ui.t("Follow launcher")}  ·  ${languageName(ui.language)}"
        }
        val offline = PanelOut(title = ui.t("Offline translation"))
        offline.blocks.add(BlockOut.ToggleRow(
            ui.t("Automatic translation"), "",
            pack.enabled, enabled = translationReady,
            action = if (pack.enabled) "translation.off" else "translation.on",
        ))
        offline.blocks.add(BlockOut.ActionRow(ui.t("Target language"), buttons = listOf(
            BtnOut(target, "translation.target", enabled = translationReady),
        )))
        offline.blocks.add(BlockOut.ActionRow(ui.t("Currently managing"), icon = if (pack.installed) 1 else 255,
            badge = ui.t(if (pack.installed) "Imported" else "Not imported"), buttons = listOf(
                BtnOut(languageName(managed), "translation.manage", enabled = translationReady),
            )))
        offline.blocks.add(BlockOut.ActionRow(ui.t("Installed languages"), installed))
        offline.blocks.add(BlockOut.ActionRow(ui.t("Translation package"), ui.t("Models, dictionaries, rules, and corrections"), buttons = listOf(
            BtnOut(ui.t("Import translation package"), "translation.import", enabled = translationReady),
            BtnOut(ui.t("Export translation package"), "translation.exportPack", enabled = translationReady && pack.installed),
        )))
        offline.blocks.add(BlockOut.ActionRow(ui.t("Corrections"),
            if (count == 0) ui.t("No saved corrections") else correctionStats,
            badge = ui.t("{count} entries").replace("{count}", count.toString()), buttons = listOf(
                BtnOut(ui.t("Import corrections"), "translation.importCorrections", enabled = translationReady && pack.installed),
                BtnOut(ui.t("Export corrections"), "translation.export", enabled = translationReady && count > 0),
            )))
        offline.blocks.add(BlockOut.ActionRow("", buttons = listOf(
            BtnOut(ui.t("Clear translation cache"), "translation.clear", enabled = translationReady),
            BtnOut(ui.t("Delete current language package…"), "translation.delete", style = 3, enabled = translationReady && pack.installed),
        )))
        if (pack.enabled && pack.effectiveTargetLanguage != "en" && !pack.activeFor(ui.language)) {
            offline.blocks.add(BlockOut.Banner(ui.t("No translation package is installed for this language. Showing original text."), tone = 1))
        }
        if (pack.error.isNotBlank()) offline.blocks.add(BlockOut.Banner(ui.t(pack.error), tone = 2))
        return offline
    }

    private fun buildControlsAndPatches(ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val prof = cfg.controlsProfile
        val ready = prof != null && !cfg.controlsSaving
        val panel = PanelOut(title = ui.t("Touch & Input"))
        panel.blocks.add(
            BlockOut.ActionRow(
                ui.t("Control layout packs"),
                ui.t("Controls and input"),
                buttons = listOf(BtnOut(ui.t("Manage"), "nav:controls", style = 2)),
            ),
        )
        val hidePointer = ui.preferences.hideSystemMousePointer
        panel.blocks.add(
            BlockOut.ToggleRow(
                ui.t("Hide system mouse pointer"),
                ui.t("Hide the Android pointer when using a physical mouse or trackpad in-game, keeping Terraria's own pointer. Applies on the next game launch."),
                hidePointer,
                action = "pref.bool:hideSystemMousePointer=${if (hidePointer) 0 else 1}",
            ),
        )
        for ((field, title, desc) in listOf(
            Triple("AutoHideControlsForKeyboardMouse", "Auto-hide touch controls (KBM)", "Automatically hide touch controls and switch to the desktop hotbar when using a physical keyboard or mouse. Tap the screen to restore touch."),
            Triple("ShowModHotkeyWheel", "Mod Hotkey Wheel", "Show a 4-way in-game touch wheel auto-populated with popular mod hotkeys (Rage, Adrenaline, Dash, Rod of Harmony)."),
        )) {
            val cur = prof?.optBoolean(field, true) ?: true
            panel.blocks.add(BlockOut.ToggleRow(ui.t(title), ui.t(desc), cur, enabled = ready, action = "input.toggle:$field=${if (cur) 0 else 1}"))
        }
        out.add(panel)

        // Built-in & Optional Game Patches (cleanly collapsible right under Controls)
        val patches = ui.state.optJSONArray("patches").objects()
        val patchPanel = PanelOut(
            title = if (patches.isNotEmpty()) "${ui.t("Game patches")} (${patches.size})" else ui.t("Game patches"),
            collapsible = true,
            expanded = cfg.patchesExpanded,
            expandAction = "settings.togglePatches",
        )
        if (cfg.patchesExpanded) {
            patchPanel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("Built-in compatibility patches"),
                    buttons = listOf(
                        BtnOut(ui.t("Manage"), "nav:patches", style = 2),
                        BtnOut(ui.t("Import patch"), "import:patch"),
                    ),
                ),
            )
            for (pt in patches) {
                val id = pt.optString("id")
                val localize = pt.hasLocalizedPatchText()
                val name = pt.optString("name").let { if (localize) ui.t(it) else it }
                val desc = pt.libraryString("description").let { if (localize) ui.t(it) else it }
                val required = pt.optBoolean("required")
                val enabled = pt.optBoolean("enabled")
                if (required) {
                    patchPanel.blocks.add(BlockOut.ActionRow(name, desc, badge = ui.t("Required")))
                } else {
                    patchPanel.blocks.add(
                        BlockOut.ToggleRow(
                            title = name,
                            detail = desc,
                            checked = enabled,
                            action = "patches.toggle:$id=${if (enabled) 0 else 1}",
                        ),
                    )
                }
            }
        }
        out.add(patchPanel)
    }

    private fun buildAppearance(context: Context, ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val p = ui.preferences
        val skin = p.launcherThemeStyle
        val liquid = skin == "liquid"
        val panel = PanelOut(title = ui.t("Interface Appearance"))

        val curTheme = p.launcherThemeMode
        panel.blocks.add(
            BlockOut.ChipsRow(
                ui.t("Theme Mode"),
                chips = listOf("light" to "☼ ${ui.t("Light")}", "dark" to "☾ ${ui.t("Dark")}", "system" to ui.t("Follow system")).map { (k, v) ->
                    ChipOut(v, "pref.set:theme=$k", curTheme == k)
                },
            ),
        )

        val styleChips = listOf("liquid" to "Liquid Glass", "tml" to "Terraria Style", "default" to "Glass Style").map { (k, v) ->
            ChipOut(ui.t(v), "pref.set:themeStyle=$k", skin == k)
        }
        panel.blocks.add(BlockOut.ChipsRow(ui.t("Theme Style"), chips = styleChips))
        if (liquid) {
            panel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("Liquid Glass Feel"),
                    buttons = listOf(
                        BtnOut(
                            ui.t(if (cfg.liquidControlsExpanded) "Hide Liquid Glass Settings" else "Adjust Liquid Glass"),
                            "settings.toggleLiquidControls",
                            style = if (cfg.liquidControlsExpanded) 2 else 0,
                        ),
                    ),
                ),
            )
        }

        if (liquid && cfg.liquidControlsExpanded) {
            val lVar = p.optString("liquidVariant", "clear")
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("Liquid Glass Feel"),
                    chips = listOf(
                        ChipOut(ui.t("Clear Glass"), "pref.set:liquidVariant=clear", lVar == "clear"),
                        ChipOut(ui.t("Regular Glass"), "pref.set:liquidVariant=regular", lVar == "regular"),
                    ),
                ),
            )
            val blur = p.optInt("liquidBlur", 18).coerceIn(0, 32)
            panel.blocks.add(BlockOut.SliderBlock(104, ui.t("Background blur"), value = blur, min = 0, max = 32, step = 1, valueText = "${blur}px", unit = "px", actionPrefix = "slider:liquidBlur"))
            val trans = p.optInt("liquidTransparency", 48).coerceIn(0, 100)
            panel.blocks.add(BlockOut.SliderBlock(105, ui.t("Transparency"), value = trans, min = 0, max = 100, step = 2, valueText = "$trans%", unit = "%", actionPrefix = "slider:liquidTransparency"))
            val hl = p.optInt("liquidHighlight", 65).coerceIn(0, 100)
            panel.blocks.add(BlockOut.SliderBlock(106, ui.t("Highlight Intensity"), value = hl, min = 0, max = 100, step = 5, valueText = "$hl%", unit = "%", actionPrefix = "slider:liquidHighlight"))
        }

        panel.blocks.add(BlockOut.ActionRow(ui.t("Interface Appearance"), buttons = listOf(
            BtnOut(ui.t("Launcher font"), "settings.font"), BtnOut(ui.t("TMLP Icon"), "settings.icon"),
        )))
        val intro = p.optBoolean("launcherIntro", true)
        panel.blocks.add(BlockOut.ToggleRow(ui.t("Launcher startup animation"), checked = intro, action = "pref.bool:launcherIntro=${if (intro) 0 else 1}"))
        val curOrient = p.optString("orientation", "landscape")
        panel.blocks.add(
            BlockOut.ChipsRow(
                ui.t("Launcher Orientation"),
                chips = listOf("landscape" to "Landscape", "portrait" to "Portrait").map { (k, v) -> ChipOut(ui.t(v), "pref.set:orientation=$k", curOrient == k) },
            ),
        )
        val motion = p.optBoolean("motion", true)
        panel.blocks.add(BlockOut.ToggleRow(ui.t("Interface Animations"), ui.t("Reduce motion while keeping feedback for your actions."), motion, action = "pref.bool:motion=${if (motion) 0 else 1}"))
        out.add(panel)

        // Panel 2: Background & Loading Screen (combined cleanly!)
        val bgPanel = PanelOut(title = ui.t("Custom Background"))
        val bgMode = p.optString("background", "none")
        val effBg = if (liquid && bgMode == "diy") "none" else bgMode
        val bgChips = mutableListOf(ChipOut(ui.t("Solid Color"), "wallpaper.mode:none", effBg == "none"))
        if (!liquid) bgChips.add(ChipOut(ui.t("Custom Color"), "wallpaper.mode:diy", effBg == "diy"))
        bgChips.add(ChipOut(ui.t("Background Image"), "wallpaper.mode:custom", effBg == "custom"))
        bgChips.add(ChipOut(ui.t(if (cfg.wallpaperVideoBusy) "Processing video…" else "Video background"), "wallpaper.mode:video", effBg == "video", enabled = !cfg.wallpaperVideoBusy))
        bgPanel.blocks.add(BlockOut.ChipsRow(ui.t("Background Style"), chips = bgChips))

        val bgExtraBtns = mutableListOf<BtnOut>()
        if (bgMode == "custom") bgExtraBtns.add(BtnOut(ui.t("Remove Image"), "wallpaper.removeImage", style = 3))
        if (bgMode == "video") bgExtraBtns.add(BtnOut(ui.t("Remove Video"), "wallpaper.removeVideo", style = 3, enabled = !cfg.wallpaperVideoBusy))
        if (liquid && bgMode !in listOf("custom", "video")) {
            bgExtraBtns.add(BtnOut(ui.t("Customize Gradient"), "settings.flowDialog", style = 2))
        }
        if (bgExtraBtns.isNotEmpty()) {
            bgPanel.blocks.add(BlockOut.ActionRow(ui.t("Background Actions"), buttons = bgExtraBtns))
        }

        // Game Loading Animation (with Remove Animation + Restore Default Animation)
        val animInfo = LoadingArtwork.inspect(context, false)
        val animCustom = animInfo.kind != LoadingArtwork.ArtworkKind.DEFAULT
        val animRemoved = !p.optBoolean("loadingAnimationEnabled", true)
        val animDetail = when {
            animRemoved -> ui.t("Game loading animation removed")
            animInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET && animInfo.spec.isSpritesheet ->
                "${ui.t("Spritesheet")} ${animInfo.spec.columns}×${animInfo.spec.rows} · ${animInfo.spec.frameCount} ${ui.t("frames")} · ${animInfo.spec.fps} FPS"
            else -> ui.t("Custom loading animation (GIF / WebP / PNG / MP4)")
        }
        val animBtns = mutableListOf<BtnOut>()
        if (!animRemoved && animInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET) {
            animBtns.add(BtnOut(ui.t("Spritesheet settings"), "artwork.spritesheet:0", enabled = !cfg.loadingArtworkBusy))
        }
        animBtns.add(BtnOut(ui.t("Choose animation"), "artwork.pick:0", enabled = !cfg.loadingArtworkBusy))
        if (!animRemoved) {
            animBtns.add(BtnOut(ui.t("Remove animation"), "artwork.removeAnim", style = 3, enabled = !cfg.loadingArtworkBusy))
        }
        if (animCustom || animRemoved) {
            animBtns.add(BtnOut(ui.t("Restore default animation"), "artwork.restore:0", style = 2, enabled = !cfg.loadingArtworkBusy))
        }
        bgPanel.blocks.add(BlockOut.ActionRow(ui.t("Game loading animation"), animDetail, buttons = animBtns))

        // Game Loading Background
        val bgInfo = LoadingArtwork.inspect(context, true)
        val bgCustom = bgInfo.kind != LoadingArtwork.ArtworkKind.DEFAULT
        val bgDetail = if (bgInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET && bgInfo.spec.isSpritesheet) {
            "${ui.t("Spritesheet")} ${bgInfo.spec.columns}×${bgInfo.spec.rows} · ${bgInfo.spec.frameCount} ${ui.t("frames")} · ${bgInfo.spec.fps} FPS"
        } else "PNG / JPEG / GIF / WebP / MP4"
        val bgBtns = mutableListOf<BtnOut>()
        if (bgInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET) {
            bgBtns.add(BtnOut(ui.t("Spritesheet settings"), "artwork.spritesheet:1", enabled = !cfg.loadingArtworkBusy))
        }
        bgBtns.add(BtnOut(ui.t("Choose background file"), "artwork.pick:1", enabled = !cfg.loadingArtworkBusy))
        if (bgCustom) {
            bgBtns.add(BtnOut(ui.t("Restore theme background"), "artwork.restore:1", style = 2, enabled = !cfg.loadingArtworkBusy))
        }
        bgPanel.blocks.add(BlockOut.ActionRow(ui.t("Game loading background"), bgDetail, buttons = bgBtns))
        if (LoadingArtwork.isCustomVideo(context, background = true)) {
            val audio = p.optBoolean("loadingBackgroundVideoAudio", false)
            bgPanel.blocks.add(BlockOut.ToggleRow(ui.t("Play loading background video audio"), checked = audio,
                action = "pref.bool:loadingBackgroundVideoAudio=${if (audio) 0 else 1}"))
        }
        bgPanel.blocks.add(BlockOut.ActionRow(ui.t("Loading screen customization"), buttons = listOf(
            BtnOut(ui.t("Settings"), "settings.loading", style = 1),
        )))
        out.add(bgPanel)
    }

    private fun buildStorage(ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val info = cfg.storageInfo
        val p = ui.preferences
        val panel = PanelOut(title = ui.t("Storage & Downloads"))
        val wifi = p.optBoolean("wifiOnly", false)
        panel.blocks.add(BlockOut.ToggleRow(ui.t("Download Only on Wi-Fi"), ui.t("Prevent downloads over metered networks."), wifi, action = "pref.bool:wifiOnly=${if (wifi) 0 else 1}"))
        panel.blocks.add(BlockOut.ActionRow(ui.t("Save backups"), ui.t("Back up or restore characters and worlds in this instance."), buttons = listOf(BtnOut(ui.t("Manage backups"), "nav:backups"))))
        val instance = ui.state.optString("activeInstance")
        val running = ui.state.optBoolean("gameRunning")
        if (BuildConfig.DECK_POCKET) {
            panel.blocks.add(BlockOut.ActionRow(ui.t("Steam settings"), buttons = listOf(
                BtnOut(ui.t("Manage"), "steam.manage", enabled = !running && !ui.state.optBoolean("busy")),
            )))
        }
        val canReset = instance.isNotBlank() && !running && !ui.state.optBoolean("busy")
        fun resetButton(label: String, action: String, message: String, style: Int, button: String = label): BtnOut {
            val title = ui.t(label)
            val body = ui.t(message) + "\n" + ui.t("Original files will move to userdata/ConfigBackups. Saves, mods and touch layouts will stay intact.")
            return BtnOut(ui.t(button), "confirm:$action:$instance\u001f$title\u001f$body\u001f${ui.t("Reset")}\u001f1", style, canReset)
        }
        panel.blocks.add(
            BlockOut.ActionRow(
                ui.t("Reset game settings"),
                ui.t(if (running) "Close the game and server before resetting settings." else "If menu buttons light up but don't respond, try resetting input first."),
                buttons = listOf(
                    resetButton("Reset input only", "storage.resetInput", "Reset only the key bindings for this instance (input profiles.json).", 2),
                    resetButton("Reset settings & input", "storage.resetGame", "Reset game settings and key bindings for this instance (config.json and input profiles.json).", 3),
                ),
            ),
        )
        panel.blocks.add(
            BlockOut.ActionRow(
                ui.t("Reset mod settings"),
                ui.t(if (running) "Close the game and server before resetting settings." else "Mod settings are kept by default. Resetting them keeps your enabled mods."),
                buttons = listOf(
                    resetButton(
                        "Reset mod settings", "storage.resetMods",
                        "Reset all mod settings in this instance's ModConfigs folder? The enabled mod list will stay unchanged.",
                        style = 3, button = "Reset",
                    ),
                ),
            ),
        )
        panel.blocks.add(
            BlockOut.ActionRow(
                ui.t("Manage cache"),
                ui.t("Clear only temporary launcher download files."),
                badge = if (info.has("cacheBytes")) librarySize(info.optLong("cacheBytes")) else "",
                buttons = listOf(
                    BtnOut(
                        ui.t("Clear cache"),
                        "confirm:storage.clearCache\u001f${ui.t("Clear cache")}\u001f${ui.t("Clear only temporary launcher download files.")}\u001f${ui.t("Clean up")}\u001f1",
                        style = 3,
                    ),
                ),
            ),
        )
        val actBtns = mutableListOf<BtnOut>()
        if (!ui.state.optBoolean("storageGranted")) {
            actBtns.add(BtnOut(ui.t("Grant file access"), "files.permission", style = 1))
        } else if (!info.optBoolean("shared") || !info.optBoolean("sharedExists")) {
            actBtns.add(BtnOut(ui.t("Use shared game folder"), "storage.enableShared", style = 1))
        }
        actBtns.add(BtnOut(ui.t("File browser"), "nav:files"))
        panel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("Storage Mode"),
                badge = if (ui.state.optBoolean("storageGranted") && info.optBoolean("shared") && info.optBoolean("sharedExists")) ui.t("Using the shared game folder") else "",
                buttons = actBtns,
            ),
        )
        out.add(panel)

        // Collapsible Folder Locations panel (hides verbose raw file paths by default)
        val dirPanel = PanelOut(
            title = ui.t("Game & User Data"),
            collapsible = true,
            expanded = cfg.storagePathsExpanded,
            expandAction = "settings.toggleStoragePaths",
        )
        if (cfg.storagePathsExpanded) {
            for ((key, label) in listOf(
                "sharedRoot" to "Shared game folder",
                "games" to "Release packages",
                "userdata" to "User data",
                "mods" to "Mods",
                "cache" to "Download cache",
                "availableBytes" to "Available space",
            )) {
                if (!info.has(key)) continue
                val value = if (key.endsWith("Bytes")) librarySize(info.optLong(key)) else info.optString(key)
                val canOpen = key in setOf("games", "userdata", "mods") || (key == "sharedRoot" && info.optBoolean("sharedExists"))
                dirPanel.blocks.add(
                    BlockOut.ActionRow(
                        title = ui.t(label),
                        detail = value,
                        buttons = if (canOpen) listOf(BtnOut(ui.t("Open"), "storage.open:$key")) else emptyList(),
                    ),
                )
            }
        }
        out.add(dirPanel)
    }

    private fun buildAbout(ui: LauncherUi, out: MutableList<PanelOut>) {
        val p1 = PanelOut(title = ui.t("About the Launcher"))
        p1.blocks.add(
            BlockOut.HeroHeader(
                icon = 35,
                title = "tML Pocket Launcher",
                subtitle = ui.t("Play tModLoader on Android with your own Terraria assets. Create separate instances for different playthroughs, each with its own characters, worlds, mods and touch layout."),
                badge = "Android · ${BuildConfig.VERSION_NAME}",
            ),
        )
        p1.blocks.add(
            BlockOut.ActionRow(
                ui.t("Releases and updates"),
                buttons = listOf(
                    BtnOut(ui.t("Check Updates"), "about.checkUpdate", style = 1),
                    BtnOut(ui.t("News"), "nav:news"),
                ),
            ),
        )
        p1.blocks.add(
            BlockOut.ActionRow(
                ui.t("Diagnostic logs"),
                buttons = listOf(
                    BtnOut(ui.t("View logs"), "nav:logs"),
                    BtnOut(ui.t("Activity"), "nav:activity"),
                ),
            ),
        )
        p1.blocks.add(
            BlockOut.ActionRow(
                ui.t("Project repository"),
                buttons = listOf(
                    BtnOut("GitHub", "openUrl:$projectSite"),
                    BtnOut(ui.t("Read the guide"), "openUrl:$projectSite/blob/HEAD/docs/getting-started.md"),
                    BtnOut(ui.t("View GitHub Issues"), "openUrl:$projectSite/issues"),
                ),
            ),
        )
        out.add(p1)

        val licenseText = listOf(
            "SteamKit2: LGPL-2.1-only. The unmodified standalone assembly comes from SteamRE/SteamKit.",
            "RotatingartLauncher adaptations for touch, display, frame rate, console, and multiplayer are licensed under GPL-3.0. Source is available in external/tML-Pocket-Patches. MobileJoystick is by yu. See managed/MobileLauncher.Gameplay for game patch source and asset credits.",
            "The APK includes the full license files.",
        ).joinToString("\n\n") { ui.t(it) }

        val p2 = PanelOut(title = ui.t("Community"))
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("Community"),
                buttons = listOf(
                    BtnOut("Discord", "openUrl:https://discord.gg/EzChN5tDW"),
                    BtnOut(ui.t("QQ group"), "openUrl:https://qm.qq.com/q/260HNI4rsU"),
                    BtnOut("YouTube", "openUrl:https://www.youtube.com/@tMLPocketLauncher"),
                ),
            ),
        )
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("Companion apps"),
                buttons = listOf(
                    BtnOut(ui.t("tML Pocket Hoster"), "openUrl:$hosterSite"),
                ),
            ),
        )
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("Support us"),
                buttons = listOf(
                    BtnOut(ui.t("Support on Afdian"), "openUrl:https://ifdian.net/a/FireworkSky"),
                    BtnOut(ui.t("Support on Patreon"), "openUrl:https://www.patreon.com/cw/tMLPocketLauncher"),
                ),
            ),
        )
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("Logs and licenses"),
                buttons = listOf(
                    BtnOut(ui.t("Open source and licenses"), "info:${ui.t("Open source and licenses")}\u001f$licenseText"),
                    BtnOut(ui.t("View Details"), "about.notice"),
                ) + if (app.com.tmlpocket.BuildConfig.DECK_POCKET) listOf(
                    BtnOut(ui.t("MaliBridge by ASEbrahim"), "openUrl:https://github.com/ASEbrahim/MaliBridge"),
                ) else emptyList(),
            ),
        )
        out.add(p2)
    }

    // -----------------------------------------------------------------------
    // 2. Controls Pack Library & 16:9 Live Canvas Preview
    // -----------------------------------------------------------------------

    fun packControls(w: LauncherStateWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val listing = cfg.controlListing
        val packs = listing?.optJSONArray("packs").objects()
        val activeId = listing?.optString("activeId").orEmpty()
        val selId = cfg.controlSelectedId
        val selected = packs.find { it.optString("id") == selId }
        val busy = cfg.controlBusy || ui.state.optBoolean("busy")
        val canPe = cfg.hasPeTextures(ui)
        val preview = cfg.controlPreview
        val missingPe = !canPe && (preview?.optString("textureSource") == "pe" || selected?.optString("textureSource") == "pe")

        fun packName(pack: JSONObject) = if (pack.optBoolean("bundled")) ui.t(pack.optString("name")) else pack.optString("name")

        val title = selected?.let(::packName).orEmpty()
        val author = selected?.optString("author")?.ifBlank { ui.t("Uncredited") }.orEmpty()
        val version = selected?.optString("layoutVersion")?.ifBlank { ui.t("Unspecified") }.orEmpty()
        val desc = selected?.optString("description")?.let {
            if (it.isBlank()) ui.t("No description provided.") else if (selected.optBoolean("bundled")) ui.t(it) else it
        }.orEmpty()
        val notesFull = if (selected != null) {
            listOfNotNull(
                title,
                "${ui.t("Creator")} · $author",
                "${ui.t("Version")} · $version",
                desc,
                ui.t("Select a control in the in-game custom layout editor and tap More properties."),
                selected.optInt("skippedControls").takeIf { it > 0 }?.let {
                    ui.t("Unsupported controls skipped during import: {count}.").replace("{count}", it.toString())
                },
                DateFormat.getDateInstance().format(Date(selected.optLong("createdAt"))) + " · " + maxOf(1, (selected.optLong("sizeBytes") + 1023) / 1024) + " KiB",
            ).joinToString("\n\n")
        } else ""

        w.bool(busy)
        w.bool(cfg.controlLoading || cfg.controlArtworkLoading || (selected != null && preview == null && cfg.controlError.isEmpty()))
        w.str(cfg.controlError)
        w.str(if (missingPe) ui.t(PE_TEXTURES_UNAVAILABLE) else "")
        w.bool(selected?.optBoolean("classic") != true)
        w.bool(cfg.controlShowBg)
        w.u64(cfg.controlBgThumbId)
        w.str(selId)
        w.str(activeId)
        w.str(title)
        w.str(if (selected?.optBoolean("classic") == true) desc else "$author  ·  $version")
        w.str(notesFull)
        w.str(ui.t("Choose a layout pack"))
        w.str(ui.t("New"))
        w.str(ui.t("Import"))
        w.str(ui.t("Apply"))
        w.str(ui.t("Applied"))
        w.str(ui.t("Export"))
        w.str(ui.t("Copy file"))
        w.str(ui.t("Delete"))
        w.str(ui.t("More"))
        w.str(ui.t("Preview background"))
        w.str(ui.t("Layout description"))
        w.str(ui.t("Loading…"))
        w.str(ui.t(if (listing == null) "Loading layout packs…" else "No layout packs yet. Save your current layout or import a shared ZIP."))
        w.str(ui.t("Refresh"))
        w.str(ui.t("Apply this pack’s controls and interface style together?"))
        w.str(ui.t("Delete this layout pack?"))

        w.i32(packs.size)
        for (pk in packs) {
            val id = pk.optString("id")
            w.str(id)
            w.str(packName(pk))
            w.bool(id == activeId)
            w.bool(id == selId)
            w.bool(!canPe && pk.optString("textureSource") == "pe")
        }

        // Compute real control layout positions for 16:9 canvas
        val nodes = if (preview != null && !cfg.controlArtworkLoading && !missingPe && !preview.optBoolean("HideGameControls")) {
            val aspect = 16f / 9f
            val uiScale = preview.previewHudRatio
            val baseOpacity = if (cfg.controlShowBg) preview.num("Opacity", 0.78f) else 1f
            preview.previewControls()
                .map { c ->
                    val bounds = controlBounds(c, preview, aspect, uiScale)
                    val compact = c.compactPaint(preview.optString("textureSource"))
                    val data = c.paint ?: compact
                    val pad = data?.takeIf { it.optString("type") == "touchpad" }
                    val b = if (pad == null) bounds else bounds.thumbnailFrame(pad).let {
                        bounds.copy(width = it.spanX / 1920, height = it.spanY / 1080)
                    }
                    val k = c.kind
                    val act = c.index("Action", gameActions)
                    val toolbar = k == 1 && act in listOf(13, 14, 16, 37, 48)
                    val shapeStr = data?.optString("shape", if (k == 4 || toolbar) "RECTANGLE" else "CIRCLE") ?: if (k == 4 || toolbar) "RECTANGLE" else "CIRCLE"
                    val defaultFill = when {
                        k == 0 -> 0xB8243648L
                        toolbar -> 0xCC1E2D40L
                        act in listOf(0, 7, 8, 9, 19, 36, 38, 39, 40, 41, 42, 46, 47) -> 0xCC1B5C6BL
                        act in listOf(1, 5, 25) -> 0xCC216342L
                        else -> 0xCC4B2E6BL
                    }
                    val bgArgb = (data?.optLong("bgColor", defaultFill) ?: defaultFill).toInt()
                    val strokeArgb = (data?.optLong("strokeColor", 0xAAD8E6FFL) ?: 0xAAD8E6FFL).toInt()
                    // The touchpad and compact faces bake each layer's alpha into the thumbnail.
                    val op = if (pad != null || compact != null) baseOpacity else
                        (baseOpacity * (data?.num("opacity", 0.85f) ?: 0.85f)).coerceIn(0.15f, 1f)
                    val knob = (data?.num("stickKnobSize", 0.42f) ?: 0.42f).coerceIn(0.2f, 0.75f)
                    val label = if (k == 0 || pad != null) "" else c.controlName(ui).take(8)
                    Triple(b, Triple(k, shapeStr == "RECTANGLE", label), Triple(bgArgb, strokeArgb, Pair(op, knob)))
                }
        } else emptyList()

        w.i32(nodes.size)
        for ((index, node) in nodes.withIndex()) {
            val (b, mid, style) = node
            w.f32(b.x)
            w.f32(b.y)
            w.f32(b.width)
            w.f32(b.height)
            w.u8(mid.first)
            w.bool(mid.second)
            w.str(mid.third)
            w.i32(style.first)
            w.i32(style.second)
            w.f32(style.third.first)
            w.f32(style.third.second)
            w.u64(cfg.controlThumbs[index] ?: 0L)
        }
    }

    // -----------------------------------------------------------------------
    // 3. Diagnostic Logs
    // -----------------------------------------------------------------------

    private val errRegex = Regex("""(\[(Error|Fatal|Assert)]|\s[EF]\s|\[SDL error]|\[.NET error]|\[stderr]|\[crash]|Exception)""", RegexOption.IGNORE_CASE)
    private val warnRegex = Regex("""(\[(Warn|Warning)]|\sW\s|\[SDL warning])""", RegexOption.IGNORE_CASE)
    private val infoRegex = Regex("""(\[Info]|\sI\s|\[SDL]|\[.NET]|\[stdout]|\[startup])""", RegexOption.IGNORE_CASE)
    private val dbgRegex = Regex("""(\[(Debug|Trace|Verbose)]|\s[DV]\s)""", RegexOption.IGNORE_CASE)

    fun packLogs(w: LauncherStateWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val raw = cfg.logsRawText
        val allLines = if (raw.isEmpty()) emptyList() else raw.lines().takeLast(600).map { line ->
            val lvl = when {
                errRegex.containsMatchIn(line) -> 3
                warnRegex.containsMatchIn(line) -> 2
                infoRegex.containsMatchIn(line) -> 1
                dbgRegex.containsMatchIn(line) -> 4
                else -> 0
            }
            lvl to line.take(240)
        }
        val filtered = when (cfg.logsFilter) {
            1 -> allLines.filter { it.first == 3 }
            2 -> allLines.filter { it.first == 2 || it.first == 3 }
            3 -> allLines.filter { it.first == 1 }
            else -> allLines
        }

        w.bool(cfg.logsLoading)
        w.u8(cfg.logsFilter)
        w.str(ui.t("Refresh"))
        w.str(ui.t("Copy"))
        w.str(ui.t("Export game logs"))
        w.str(ui.t("Share latest crash diagnostic ZIP"))
        w.str(ui.t("Export launcher logs"))
        w.str(ui.t("All"))
        w.str(ui.t("Error"))
        w.str(ui.t("Warning"))
        w.str(ui.t("Info"))
        w.str(ui.t(if (cfg.logsLoading) "Reading…" else "No log entries yet."))

        w.i32(filtered.size)
        for ((lvl, text) in filtered) {
            w.u8(lvl)
            w.str(text)
        }
    }

    // -----------------------------------------------------------------------
    // 4. Session Activity Timeline
    // -----------------------------------------------------------------------

    fun packActivity(w: LauncherStateWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val filterName = when (cfg.activityFilter) { 1 -> "Setup"; 2 -> "Tasks"; 3 -> "Notices"; else -> "All" }
        val entries = ui.history.asReversed().filter { filterName == "All" || it.kind == filterName }
        val fmt = DateFormat.getTimeInstance(DateFormat.SHORT, Locale.forLanguageTag(ui.language))

        w.u8(cfg.activityFilter)
        w.str(ui.t("All"))
        w.str(ui.t("Setup"))
        w.str(ui.t("Tasks"))
        w.str(ui.t("Notices"))
        w.str(ui.t("Clear history"))
        w.str(ui.t("Clear this session’s activity?"))
        w.str(ui.t("This clears the activity history for this session."))
        w.str(ui.t("Clear activity"))
        w.str(ui.t("This session"))
        w.str(if (filterName == "All") ui.t("No activity yet") else ui.t("No entries for {filter}").replace("{filter}", ui.t(filterName)))
        w.str(ui.t("Activity from this session appears here."))

        w.i32(entries.size)
        for (e in entries) {
            val ico = when (e.kind) { "Setup" -> 4; "Tasks" -> 9; else -> 10 }
            w.u8(ico)
            w.str(ui.t(e.text))
            w.str("${ui.t(e.kind)} · ${fmt.format(Date(e.time))}")
        }
    }

    // -----------------------------------------------------------------------
    // 5. News & Release Announcements
    // -----------------------------------------------------------------------

    fun packNews(w: LauncherStateWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val entries = cfg.newsEntries
        val errBanner = when {
            cfg.newsFailed -> ui.t(if (entries == null) "Could not load updates. Check your connection and retry." else "Offline · showing saved updates.")
            entries == null -> ui.t("Loading updates…")
            else -> ""
        }
        val items = mutableListOf<Triple<String, String, Pair<String, List<Pair<String, String>>>>>()
        items.add(
            Triple(
                ui.t("Frosted control changes"),
                "2026-12-03",
                (ui.t("Standard controls use 10% transparency and 35% of the background blur, up to 8 px. The sidebar keeps its glass selection effect. Switches use solid colors.")) to emptyList(),
            ),
        )
        for (obj in entries.orEmpty()) {
            val links = obj.optJSONArray("links").objects().map { it.optString("label") to it.optString("url") }
            items.add(
                Triple(
                    obj.optString("title"),
                    "${obj.optString("date")} · ${obj.optString("category")}",
                    obj.optString("body") to links,
                ),
            )
        }

        w.bool(cfg.newsLoading)
        w.str(errBanner)
        w.str(ui.t("Refresh news"))
        w.str(ui.t("No updates yet."))
        w.i32(items.size)
        for ((t, m, b) in items) {
            w.str(t)
            w.str(m)
            w.str(b.first)
            w.i32(b.second.size)
            for ((lbl, url) in b.second) {
                w.str(lbl)
                w.str(url)
            }
        }
    }
}
