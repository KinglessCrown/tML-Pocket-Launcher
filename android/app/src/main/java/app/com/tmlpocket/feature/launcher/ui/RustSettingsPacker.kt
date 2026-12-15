package app.com.tmlpocket.feature.launcher.ui

import android.content.Context
import android.os.Build
import android.os.Process
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.feature.launcher.EngineEffectsConfig
import app.com.tmlpocket.feature.launcher.LauncherSettings
import app.com.tmlpocket.feature.launcher.LoadingArtwork
import app.com.tmlpocket.feature.launcher.launcherThemeStyle
import app.com.tmlpocket.feature.launcher.launcherThemeMode
import app.com.tmlpocket.core.runtime.DotnetRuntime
import app.com.tmlpocket.feature.renderers.Fna3dVersion
import app.com.tmlpocket.core.runtime.GameRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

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
        SearchHit("性能与运行", "后台加载模组", "切到其他应用时继续加载模组。开启后，部分设备的系统帧率监测可能无法显示。下次启动游戏时生效。", "background mod loading system fps monitor"),
        SearchHit("性能与运行", "C# 组件运行时", "Steam、GOG、模组编译和 C# 分析", "dotnet .net runtime 10 11 csharp", flag = "adv"),
        SearchHit("游戏渲染", "画面放大滤镜", "CAS 锐化（清晰边缘）", "upscale filter smooth crisp sharp pixel"),
        SearchHit("游戏渲染", "低精度着色器 mediump（实验，省 GPU）", "GLES 离屏渲染优化（实验）", "gles shader precision"),
        SearchHit("外观", "启动器字体", "自定义应用内图标", "launcher font icon ttf otf 图标"),
        SearchHit("外观", "加载界面自定义", "加载背景音乐", "loading audio music progress orbit timer 进度条 颜色 环绕 计时器"),
        SearchHit("性能与运行", "性能模式", "省电、均衡、高性能、极致性能（CPU 调度、ADPF 与温控）", "performance profile cpu adpf thermal power saving balanced high max fps battery heat"),
        SearchHit("游戏渲染", "内部渲染分辨率", "独立调节渲染分辨率（25%–100% 档位滑块、2400×1080、1600×720、自定义）", "resolution 1600x720 720p 1080p scale custom 25% 40% 55% 70% 85% 100% slider"),
        SearchHit("游戏渲染", "游戏帧率上限", "按实例保存，重启游戏后生效。", "fps cap frame rate 60 120 unlimited"),
        SearchHit("游戏渲染", "解锁高刷新率", "请求屏幕支持的最高刷新率", "refresh rate 90hz 120hz 120fps"),
        SearchHit("游戏渲染", "渲染模式", "OpenGL ES 3、SDL GPU Vulkan 或 MobileGlues 渲染插件", "renderer fna3d sdl3 vulkan opengl gles mobileglues plugin"),
        SearchHit("性能与运行", ".NET 堆内存上限", "自定义 CoreCLR 托管堆内存上限（仅 64 位）", "heap limit ram allocator memory xmx dotnet coreclr"),
        SearchHit("性能与运行", "游戏特效与流畅度", "按手机配置选择低配、中配、高配或旗舰，自定义粒子上限、光照速度与流畅度开关", "game effects speed preset low mid high flagship particles dust lighting thermal cull custom perfconfig", flag = "effects"),
        SearchHit("性能与运行", "导入 / 导出性能与渲染配置", "导出或导入性能模式、.NET、游戏渲染与特效预设（自动下载缺失渲染器与 .NET，仅自定义包含 CPU 核心）", "import export settings preset json performance rendering dotnet angle low mid high flagship custom backup share"),
        SearchHit("性能与运行", "设备与内存信息", "查看机型、内存与模组负载，并提供建议内存配置", "device model specs ram memory mods recommended", flag = "adv"),
        SearchHit("性能与运行", ".NET 内存回收", "调整 CoreCLR 垃圾回收频率，缓解低内存设备闪退", "gc memory ram oom dotnet managed", flag = "adv"),
        SearchHit("性能与运行", "ADPF 性能提示", "向系统报告帧耗时与游戏状态，关闭可恢复系统默认调度", "adpf performance hint game state clock cpu throttle", flag = "adv"),
        SearchHit("性能与运行", "Swappy 帧步调控制", "控制垂直同步与呈现节奏，关闭可直出渲染", "swappy frame pacing vsync fps stutter", flag = "adv"),
        SearchHit("性能与运行", "模组加速加载", "加速模组预编译与资源加载，缩短大型模组启动时间（默认开启）", "faster mod loading fast mod load parallel lazy jit preload startup boot speed", flag = "adv"),
        SearchHit("性能与运行", ".NET 运行时", "按实例选择 .NET 10 / .NET 11 运行时", "dotnet runtime 10 11", flag = "adv"),
        SearchHit("游戏渲染", "FNA3D 渲染引擎版本", "按实例保存，重启游戏后生效。版本号对应启动器版本。", "fna3d engine version 0.1.16 0.1.17"),
        SearchHit("游戏渲染", "节省纹理内存（实验）", "ASTC 纹理压缩以减少显存和内存占用", "astc texture compression memory"),
        SearchHit("游戏渲染", "纹理备份存到磁盘（实验）", "将纹理备份写入磁盘缓存以节省常驻内存", "texture originals disk cache"),
        SearchHit("性能与运行", "停止限制子进程", "Android 开发者选项子进程限制检查", "child process phantom developer options", flag = "adv"),
        SearchHit("性能与运行", "Discord 游戏状态", "游玩时在 Discord 显示当前生态、Boss 与联机状态", "discord rpc rich presence", flag = "adv"),
        SearchHit("性能与运行", "启动参数", "高级命令行启动参数", "launch args arguments", flag = "adv"),
        SearchHit("外观", "界面语言", "切换启动器显示语言", "language locale i18n"),
        SearchHit("外观", "主题模式与样式", "浅色/深色、泰拉风、玻璃风与液态玻璃效果", "theme dark light tml liquid glass skin"),
        SearchHit("外观", "启动器方向", "横屏或竖屏显示启动器", "orientation landscape portrait"),
        SearchHit("外观", "自定义背景", "纯色、自定义色调、图片或本地视频背景", "wallpaper background tint video image"),
        SearchHit("外观", "游戏加载动画", "自定义启动动画（GIF / WebP / MP4）", "loading animation gif webp mp4"),
        SearchHit("外观", "游戏加载背景", "PNG / JPEG / GIF / WebP / MP4", "loading background wallpaper"),
        SearchHit("控制", "单指点按映射为鼠标左键", "直接触控单指轻点映射为左键点击", "tap click touch mouse"),
        SearchHit("控制", "键鼠自动隐藏触控", "使用实体键盘鼠标时自动隐藏触控并切换桌面快捷栏", "kbm keyboard mouse auto hide hotbar"),
        SearchHit("控制", "模组快捷键轮盘", "4 向模组快捷轮盘（怒气、肾上腺素、冲刺等）", "hotkey wheel calamity rage adrenaline dash"),
        SearchHit("控制", "游戏补丁", "内置适配随启动器更新。", "patch perfconfig optimization suite", flag = "patches"),
        SearchHit("存储", "存储与下载", "存档备份、仅 Wi-Fi 下载与缓存清理", "storage folder backup wifi cache downloads"),
        SearchHit("存储", "游戏与用户数据", "查看游戏资源、存档和模组的位置。", "paths directory root userdata mods", flag = "paths"),
        SearchHit("关于", "关于启动器", "版本检查更新、诊断日志、社区链接与开源许可", "about version update logs license qq discord github"),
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

    private fun writeChip(w: RustUiBridge.BinWriter, ch: ChipOut) {
        w.str(ch.label)
        w.str(ch.action)
        w.bool(ch.selected)
        w.bool(ch.enabled)
        w.i32(ch.progress)
    }

    private fun writePanel(w: RustUiBridge.BinWriter, p: PanelOut) {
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

    fun packSettings(
        w: RustUiBridge.BinWriter,
        context: Context,
        ui: LauncherUi,
        lib: RustLibraryState,
        cfg: RustSettingsState,
    ) {
        val page = ui.page
        val standalone = page == "storage" || page == "about"
        val query = if (standalone) "" else cfg.settingsQuery.trim()
        val activeSection = when (page) {
            "storage" -> "存储"
            "about" -> "关于"
            else -> when (ui.settingSection) {
                "游戏渲染" -> "游戏渲染"
                "控制", "触控与输入", "游戏补丁" -> "控制"
                "外观" -> "外观"
                "存储" -> "存储"
                "关于" -> "关于"
                else -> "性能与运行"
            }
        }
        val cats = if (standalone) emptyList() else listOf(
            Triple("性能与运行", 31, ""),
            Triple("游戏渲染", 17, ""),
            Triple("外观", 4, ""),
            Triple("控制", 32, ""),
            Triple("存储", 12, ""),
            Triple("关于", 10, ""),
        )

        w.bool(standalone)
        w.str(query)
        w.str(ui.t("搜索设置…"))
        w.i32(cats.size)
        for ((id, ico, bdg) in cats) {
            w.str(id)
            w.str(ui.t(id))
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
                "性能与运行" -> buildPerformance(ui, cfg, panels)
                "游戏渲染" -> buildRendering(context, ui, panels)
                "外观" -> buildAppearance(context, ui, cfg, panels)
                "控制" -> buildControlsAndPatches(ui, cfg, panels)
                "存储" -> buildStorage(ui, cfg, panels)
                "关于" -> buildAbout(ui, panels)
            }
        }

        w.i32(panels.size)
        for (p in panels) writePanel(w, p)
    }

    private fun buildSearchResults(ui: LauncherUi, keyword: String, out: MutableList<PanelOut>) {
        val matched = searchHits.filter { hit ->
            if (hit.title == "后台加载模组" && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@filter false
            if (hit.title == "C# 组件运行时" && (ui.state.optJSONArray("dotnetRuntimes")?.length() ?: 0) <= 1) return@filter false
            listOf(hit.title, hit.desc, ui.t(hit.title), ui.t(hit.desc), hit.keywords).any { it.contains(keyword, true) }
        }
        val p = PanelOut(title = ui.t("搜索结果"))
        if (matched.isEmpty()) {
            p.blocks.add(BlockOut.Banner(ui.t("未找到匹配的设置项。"), btnLabel = ui.t("清空"), btnAction = "settings.clearSearch"))
        } else {
            for (hit in matched) {
                val target = if (hit.flag.isEmpty()) "settings.cat:${hit.section}" else "settings.cat:${hit.section}|${hit.flag}"
                p.blocks.add(
                    BlockOut.ActionRow(
                        title = ui.t(hit.title),
                        detail = ui.t(hit.desc),
                        buttons = listOf(BtnOut(ui.t(hit.section), target, style = 2)),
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
            .ifEmpty { linkedMapOf("native" to "系统原生 OpenGL ES 3", "vulkan" to "SDL GPU · Vulkan") }
        val renderer = p.optString("rendererPlugin", "native").takeIf { it in renderers } ?: "native"
        val isAngle = rendererOpts.any { it.optString("identity") == renderer && it.optString("backend") == "angle" }
        val dxvk = rendererOpts.any { it.optString("identity") == renderer && it.optString("backend") == "dxvk" }
        val engine = Fna3dVersion.find(p.optString("fna3dVersion")) ?: Fna3dVersion.CURRENT
        val supportsAstc = renderer == "native" || isAngle || (renderer == "vulkan" && engine.supportsVulkanAstc)

        val dispPanel = PanelOut(title = ui.t("显示"))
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
                ChipOut(if (customEn && !is1600) "${cw}×${ch}" else ui.t("自定义"), "res.custom", customEn && !is1600),
            )
        dispPanel.blocks.add(
            BlockOut.SliderBlock(
                id = 103,
                title = ui.t("内部渲染分辨率"),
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
        val filters = linkedMapOf("smooth" to "平滑（柔和）", "crisp" to "锐利像素（点采样）")
        if (engine == Fna3dVersion.CURRENT && (renderer == "native" || renderer == "vulkan" || isAngle)) {
            filters["cas"] = "CAS 锐化（清晰边缘）"
        }
        val filter = p.optString("worldUpscaleFilter").takeIf { it in filters } ?: "smooth"
        dispPanel.blocks.add(BlockOut.ChipsRow(ui.t("画面放大滤镜"), chips = filters.map { (id, label) ->
            ChipOut(ui.t(label), "pref.set:worldUpscaleFilter=$id", filter == id)
        }))
        val fpsCap = p.optString("gameFrameRateCap", "60")
        dispPanel.blocks.add(
            BlockOut.ChipsRow(
                title = ui.t("游戏帧率上限"),
                chips = listOf("60" to "60 FPS", "120" to "120 FPS", "0" to ui.t("无限制")).map { (id, lbl) ->
                    ChipOut(lbl, "pref.int:gameFrameRateCap=$id", fpsCap == id)
                },
            ),
        )
        val highHz = p.optBoolean("highRefreshRate", true)
        dispPanel.blocks.add(BlockOut.ToggleRow(ui.t("解锁高刷新率"), ui.t("请求屏幕支持的最高刷新率"), highHz, action = "pref.bool:highRefreshRate=${if (highHz) 0 else 1}"))

        val plugins = ui.state.optJSONArray("rendererPlugins").objects()
        val rendererChips = renderers.map { (id, lbl) -> ChipOut(ui.t(lbl), "pref.set:rendererPlugin=$id", renderer == id) }
        dispPanel.blocks.add(BlockOut.ChipsRow(title = ui.t("渲染模式"), chips = rendererChips))
        if (plugins.isNotEmpty()) {
            dispPanel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("渲染器插件"),
                    buttons = listOf(BtnOut(ui.t("管理"), "settings.rendererPlugins")),
                ),
            )
        }
        out.add(dispPanel)

        val driversPanel = PanelOut(title = ui.t("游戏渲染"))
        // Advanced Rendering & Drivers
        if (!dxvk) {
            driversPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("FNA3D 渲染引擎版本"),
                    chips = Fna3dVersion.entries.map { v ->
                        ChipOut(if (v == Fna3dVersion.CURRENT) ui.t("当前版本") else "v${v.id}", "pref.set:fna3dVersion=${v.id}", engine == v)
                    },
                ),
            )
        }
        if (supportsAstc) {
            val astc = p.optBoolean("textureMemorySaving", false)
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("节省纹理内存（实验）"), ui.t("支持 ASTC 的设备可压缩游戏和模组纹理。首次启动可能较慢，贴图细节可能略有变化。重启游戏后生效。"), astc, action = "pref.bool:textureMemorySaving=${if (astc) 0 else 1}"))
            val disk = p.optBoolean("textureOriginalsOnDisk", true)
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("纹理备份存到磁盘（实验）"), checked = disk, action = "pref.bool:textureOriginalsOnDisk=${if (disk) 0 else 1}"))
        }
        if (renderer == "native" || isAngle) {
            if (engine == Fna3dVersion.CURRENT) {
                val low = p.optBoolean("shaderLowPrecision", false)
                driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("低精度着色器 mediump（实验，省 GPU）"),
                    checked = low, action = "pref.bool:shaderLowPrecision=${if (low) 0 else 1}"))
            }
            val gles = p.optBoolean("glesDiscardTargets", false)
            driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("GLES 离屏渲染优化（实验）"), checked = gles, action = "pref.bool:glesDiscardTargets=${if (gles) 0 else 1}"))
        }
        if (renderer == "vulkan" || dxvk) {
            val compat = ui.state.optBoolean("customVulkanSupported")
            val drivers = linkedMapOf("system" to ui.t("系统驱动（默认）"))
            if (compat) drivers["turnip"] = ui.t("Turnip（实验性，仅兼容 Adreno）")
            if (compat) ui.state.optJSONArray("customVulkanDrivers").objects().forEach { drivers[it.getString("id")] = it.getString("name") }
            val selDrv = p.optString("vulkanDriver", "system").takeIf { it in drivers } ?: "system"
            driversPanel.blocks.add(BlockOut.ChipsRow(ui.t("Vulkan 驱动"), chips = drivers.map { (id, lbl) -> ChipOut(lbl, "pref.set:vulkanDriver=$id", selDrv == id) }))
            if (compat && selDrv != "system") {
                val sysmem = p.optBoolean("turnipSysmem", false)
                driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Turnip 系统内存渲染（实验）"), checked = sysmem, action = "pref.bool:turnipSysmem=${if (sysmem) 0 else 1}"))
            }
            if (compat) {
                val btns = mutableListOf(BtnOut(ui.t("导入驱动 ZIP"), "import:vulkan-driver", enabled = !ui.state.optBoolean("busy")))
                if (selDrv != "system" && selDrv != "turnip") btns.add(BtnOut(ui.t("删除"), "turnip.delete:$selDrv", style = 3))
                driversPanel.blocks.add(BlockOut.ActionRow(ui.t("自定义 Vulkan 驱动"), buttons = btns))
            }
            if (renderer == "vulkan") {
                val vdiag = p.optBoolean("vulkanDiagnostics", false)
                driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("Vulkan 性能日志"), checked = vdiag, action = "pref.bool:vulkanDiagnostics=${if (vdiag) 0 else 1}"))
            }
        }
        val armed = ui.state.optBoolean("renderDiagnosticsArmed")
        driversPanel.blocks.add(BlockOut.ToggleRow(ui.t("仅诊断下次游戏启动"), checked = armed, action = "renderDiag.arm:${if (armed) 0 else 1}"))
        if (ui.state.optBoolean("hasRenderReport")) {
            driversPanel.blocks.add(BlockOut.ActionRow(ui.t("最近一次渲染诊断"), buttons = listOf(BtnOut(ui.t("导出报告"), "renderDiag.share"))))
        }

        out.add(driversPanel)
        buildSettingsTransferPanel(ui, out)
    }

    private fun buildSettingsTransferPanel(ui: LauncherUi, out: MutableList<PanelOut>) {
        val busy = ui.state.optBoolean("busy")
        val deviceInfo = ui.state.optJSONObject("deviceInfo")
        val recTier = deviceInfo?.optString("recommendedEngineTier")?.takeIf { it in EngineEffectsConfig.TIERS } ?: "mid"
        val saved = ui.state.optJSONObject("engineEffects") ?: EngineEffectsConfig.preset(recTier).put("tier", recTier)
        val activeTier = saved.optString("tier").ifBlank { EngineEffectsConfig.detectTier(saved) }
        val tierLabel = when (activeTier) {
            "low" -> ui.t("低配")
            "mid" -> ui.t("中配")
            "high" -> ui.t("高配")
            "flagship" -> ui.t("旗舰")
            else -> ui.t("自定义配置")
        }
        val transferPanel = PanelOut(title = ui.t("配置导入与导出"))
        transferPanel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("性能与游戏渲染预设"),
                detail = ui.t("导入或导出性能模式、.NET、渲染与特效预设（低配 / 中配 / 高配不改动 CPU 核心，缺失的渲染器与 .NET 将自动下载）。"),
                icon = 30,
                badge = tierLabel,
                buttons = listOf(
                    BtnOut(ui.t("导出配置"), "settings.exportPreset", style = 1, enabled = !busy),
                    BtnOut(ui.t("导入配置"), "settings.importPreset", style = 2, enabled = !busy),
                ),
            ),
        )
        out.add(transferPanel)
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
            Prof("power-saving", "省电模式", "低温", "更长续航，机身更凉爽", 2, 4, 1, "系统默认调度（优先能效）", "宽松目标（115% 帧预算）", "较早降负载（轻度升温即触发）", "温和压缩托管堆，降低功耗"),
            Prof("balanced", "均衡模式", "推荐", "流畅游玩与温控兼顾", 3, 3, 2, "系统默认调度", "标准目标（100% 帧预算）", "常规温控步进（过热时降负载）", "持续低延迟 GC"),
            Prof("high", "高性能", "强劲", "性能核绑定，适合 Boss 战与大型模组", 4, 2, 3, "主线程绑定大核与超大核", "主动目标（92% 帧预算）", "延后降负载（重度升温时触发）", "低延迟 GC + 更大 Gen0 预算"),
            Prof("max", "极致性能", "满血", "最高帧率，发热与耗电更快", 4, 1, 4, "性能核绑定 + 主线程优先级提升", "激进目标（85% 帧预算）", "关闭启动器侧降负载（仅保留系统保护）", "最大 Gen0 裕量，减少 GC 停顿", "极致性能会持续拉高 CPU 与 ADPF 目标以换取最高帧率，设备会更快发热并增加耗电。"),
        )
        val curProf = profiles.find { it.id == p.optString("performanceProfile") } ?: profiles[1]
        val perfPanel = PanelOut(title = ui.t("性能模式"))
        perfPanel.blocks.add(
            BlockOut.OptionCards(
                colsWide = 4,
                cards = profiles.map {
                    CardOut(ui.t(it.name), ui.t(it.tag), ui.t(it.summary), it.id == curProf.id, it.id == "balanced", "pref.set:performanceProfile=${it.id}")
                },
            ),
        )
        perfPanel.blocks.add(
            BlockOut.MeterBar(
                metrics = listOf(
                    MetricOut(ui.t("帧率"), curProf.fps),
                    MetricOut(ui.t("续航"), curProf.bat),
                    MetricOut(ui.t("发热"), curProf.heat, warnHigh = true),
                ),
                toggleLabel = ui.t(if (cfg.perfDetailsExpanded) "收起策略详情" else "查看策略详情"),
                toggleAction = "settings.togglePerfDetails",
            ),
        )
        if (cfg.perfDetailsExpanded) {
            perfPanel.blocks.add(
                BlockOut.KeyValueGrid(
                    listOf(
                        ui.t("CPU 调度") to ui.t(curProf.cpu),
                        ui.t("ADPF 帧目标") to ui.t(curProf.adpf),
                        ui.t("温控策略") to ui.t(curProf.thermal),
                        ui.t(".NET 垃圾回收") to ui.t(curProf.gc),
                    ),
                ),
            )
        }
        if (curProf.warn.isNotEmpty()) perfPanel.blocks.add(BlockOut.Banner(ui.t(curProf.warn), tone = 2))
        out.add(perfPanel)

        // --- Panel 3: Memory & Game Effects (Essential everyday controls) ---
        val mobilePerfOn = ui.state.optJSONArray("patches").objects().any { it.optString("id") == "mobile-perf" && it.optBoolean("enabled") }
        buildEngineEffectsPanel(ui, cfg, deviceInfo, mobilePerfOn, out)

        val memPanel = PanelOut(title = ui.t("游戏与运行"))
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
        val gcLabels = linkedMapOf("default" to "跟随性能模式", "balanced" to "均衡", "aggressive" to "更省内存")
        val curGc = p.optString("managedMemoryMode", "default")
        val savedHeapMiB = p.optInt("managedHeapLimitMiB", 0).let { if (it == 0) 0 else it.coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxHeapMiB) }
        val matchesRec = curGc == recGcMode && (!is64 || savedHeapMiB == recHeapMiB)
        val recDetail = ui.t("建议：回收={gc} · 堆上限={heap}")
            .replace("{gc}", ui.t(gcLabels[recGcMode] ?: recGcMode))
            .replace("{heap}", if (recHeapMiB > 0) fmtMiB(recHeapMiB) else ui.t("自动（推荐）"))

        memPanel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("内存建议配置"),
                detail = recDetail,
                badge = if (matchesRec) ui.t("已是建议配置") else "",
                buttons = if (matchesRec) emptyList() else listOf(BtnOut(ui.t("一键应用"), "settings.applyRamRec:$recGcMode|$recHeapMiB", style = 1)),
            ),
        )

        if (!is64) {
            memPanel.blocks.add(BlockOut.ActionRow(title = ui.t(".NET 堆内存上限"), badge = ui.t("仅 64 位支持")))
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
                overAvail -> ui.t("当前分配已超过设备可用内存，过高设置可能导致系统强制结束游戏进程。")
                highWarn -> ui.t("高于 65% 设备内存可能导致 Android 在无崩溃日志的情况下直接终止游戏。")
                else -> ""
            }
            memPanel.blocks.add(
                BlockOut.SliderBlock(
                    id = 101,
                    title = ui.t(".NET 堆内存上限"),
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
                        leftText = "${ui.t("已用")}: ${usedMiB}MB / ${totalRamMiB}MB",
                        rightText = "${ui.t("已分配")}: ${effMiB}MB",
                    ),
                )
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val background = p.optBoolean("backgroundModLoading", false)
            memPanel.blocks.add(BlockOut.ToggleRow(
                ui.t("后台加载模组"),
                ui.t("切到其他应用时继续加载模组。开启后，部分设备的系统帧率监测可能无法显示。下次启动游戏时生效。"),
                background, action = "pref.bool:backgroundModLoading=${if (background) 0 else 1}",
            ))
        }
        out.add(memPanel)
        buildSettingsTransferPanel(ui, out)

        // --- Panel 4: Advanced & Power-User Settings (Collapsed by default for normal users!) ---
        val advPanel = PanelOut(
            title = ui.t("高级"),
            collapsible = true,
            expanded = cfg.advancedSettingsExpanded,
            expandAction = "settings.toggleAdvanced",
        )
        if (cfg.advancedSettingsExpanded) {
            // Runtime & GC
            val supported = ui.state.optJSONArray("dotnetRuntimes") ?: JSONArray()
            if (supported.length() == 1) {
                advPanel.blocks.add(BlockOut.ActionRow(ui.t(".NET 运行时"), ".NET ${supported.getString(0)}"))
            } else if (supported.length() > 1) {
                fun runtimeChoice(component: Boolean) {
                    val key = if (component) "componentRuntime" else "dotnetRuntime"
                    val selected = p.optString(key, if (component) DotnetRuntime.FOLLOW_GAME else supported.getString(0))
                    val chips = buildList {
                        if (component) add(ChipOut(ui.t("跟随游戏"), "pref.set:$key=${DotnetRuntime.FOLLOW_GAME}", selected == DotnetRuntime.FOLLOW_GAME))
                        for (i in 0 until supported.length()) {
                            val version = supported.getString(i)
                            val installed = ui.state.optBoolean("net${version}Installed")
                            add(ChipOut(if (installed) ".NET $version ✓" else ".NET $version", "pref.set:$key=$version", selected == version))
                        }
                    }
                    advPanel.blocks.add(BlockOut.ChipsRow(
                        ui.t(if (component) "C# 组件运行时" else ".NET 运行时"),
                        detail = if (component) ui.t("所有实例共用，适用于 Steam、GOG、模组编译和 C# 分析。切换后请完全退出并重新打开启动器。") else "",
                        chips = chips,
                    ))
                    if (selected != DotnetRuntime.FOLLOW_GAME && ui.state.optBoolean("net${selected}DownloadSupported") &&
                        !ui.state.optBoolean("net${selected}Installed")) {
                        val action = if (component) "runtime.component:$selected" else "runtime.download:$selected"
                        val active = ui.state.optString("operation") == "runtime.download$selected" && ui.state.optBoolean("busy")
                        advPanel.blocks.add(BlockOut.ActionRow(".NET $selected", buttons = listOf(
                            BtnOut(ui.t(if (active) "下载中" else "下载运行时"), action, style = 1, enabled = !ui.state.optBoolean("busy")),
                        )))
                    }
                }
                runtimeChoice(false)
                runtimeChoice(true)
            }
            advPanel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t(".NET 内存回收"),
                    chips = gcLabels.map { (id, lbl) -> ChipOut(ui.t(lbl), "pref.set:managedMemoryMode=$id", curGc == id) },
                ),
            )

            // Engine & Scheduler toggles
            val fastLoad = p.optBoolean("modLoadFastPath", true)
            advPanel.blocks.add(BlockOut.ToggleRow(ui.t("模组加速加载"), ui.t("加速模组预编译与资源加载，缩短启动时间并降低加载发热。排查模组崩溃时可关闭。下次启动生效。"), fastLoad, action = "pref.bool:modLoadFastPath=${if (fastLoad) 0 else 1}"))
            val adpf = p.optBoolean("adpfEnabled", true)
            advPanel.blocks.add(BlockOut.ToggleRow(ui.t("ADPF 性能提示"), ui.t("向系统电源管理器报告帧耗时与游戏状态。部分新机型若出现帧率随时间衰减，可关闭此项以恢复系统默认调度。下次启动生效。"), adpf, action = "pref.bool:adpfEnabled=${if (adpf) 0 else 1}"))
            val swappy = p.optBoolean("swappyEnabled", true)
            advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Swappy 帧步调控制"), ui.t("使用 Android Game SDK 控制垂直同步与呈现节奏。若帧率异常偏低或卡顿，可关闭此项以直出渲染。下次启动生效。"), swappy, action = "pref.bool:swappyEnabled=${if (swappy) 0 else 1}"))

            val gameCores = p.optString("gameCores", "profile")
            val idsArr = deviceInfo?.optJSONArray("cpuIds")
            val availCpus = List(idsArr?.length() ?: 0) { idsArr!!.getInt(it) }
            val selectedCpus = gameCores.split(',').mapNotNull(String::toIntOrNull).toSet()
            val coreMode = if (selectedCpus.isEmpty()) gameCores else "custom"
            val coreChips = mutableListOf(
                ChipOut(ui.t("跟随性能模式"), "pref.set:gameCores=profile", coreMode == "profile"),
                ChipOut(ui.t("系统调度"), "pref.set:gameCores=system", coreMode == "system"),
            )
            if (availCpus.isNotEmpty()) {
                coreChips.add(ChipOut(ui.t("自定义核心"), "pref.set:gameCores=${availCpus.joinToString(",")}", coreMode == "custom"))
            }
            advPanel.blocks.add(BlockOut.ChipsRow(title = ui.t("游戏主线程核心"), chips = coreChips))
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
                advPanel.blocks.add(BlockOut.ToggleRow(ui.t("限帧稳定时节省 CPU 功耗"), checked = st, action = "pref.bool:steadyCores=${if (st) 0 else 1}"))
            }
            if (deviceInfo?.optBoolean("kgslAvailable") == true) {
                val gh = p.optBoolean("gpuHighClock", false)
                advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Adreno GPU 高频（实验）"), checked = gh, action = "pref.bool:gpuHighClock=${if (gh) 0 else 1}"))
            }

            // System, Extras & Device Info
            if (ui.state.optBoolean("discordPresenceAvailable")) {
                val dpOn = p.optBoolean("discordPresence", true)
                advPanel.blocks.add(BlockOut.ToggleRow(ui.t("Discord 游戏状态"), checked = dpOn, action = "pref.bool:discordPresence=${if (dpOn) 0 else 1}"))
            }
            val modDevInst = ui.state.optBoolean("modDevelopmentInstalled")
            advPanel.blocks.add(
                BlockOut.ActionRow(
                    ui.t("模组开发环境"),
                    badge = if (modDevInst) ui.t("已安装") else "",
                    buttons = if (modDevInst) emptyList() else listOf(BtnOut(ui.t("下载开发环境"), "settings.downloadModDev", enabled = !ui.state.optBoolean("busy"))),
                ),
            )
            if (cfg.childProcessStatus != "unsupported") {
                val cDetail = when (cfg.childProcessStatus) {
                    "unrestricted" -> "已停止限制。"
                    "restricted" -> "系统仍在限制子进程。"
                    else -> "请在系统设置中确认开关状态。"
                }
                advPanel.blocks.add(BlockOut.ActionRow(ui.t("停止限制子进程"), ui.t(cDetail), buttons = listOf(BtnOut(ui.t("打开开发者选项"), "settings.devOptions"))))
            }
            advPanel.blocks.add(BlockOut.ActionRow(ui.t("启动参数"), buttons = listOf(BtnOut(ui.t("编辑参数"), "prompt:settings.launchArgs"))))

            val deviceLine = buildString {
                append(model)
                val arch = if (is64) "64-bit" else "32-bit"
                if (androidVer.isNotEmpty()) append(" · Android $androidVer ($arch)") else append(" ($arch)")
                if (soc.isNotEmpty()) append(" · $soc (${cpuCores}C)") else append(" · ${cpuCores}C")
                if (gpu.isNotEmpty()) append(" · $gpu")
            }
            val ramLine = if (totalRamMiB > 0) ui.t("内存 {total}（可用 {avail}）").replace("{total}", fmtMiB(totalRamMiB)).replace("{avail}", fmtMiB(availRamMiB)) else ""
            val modsLine = if (heavyDetected.isNotEmpty()) {
                ui.t("已启用 {count} 个模组（含 {heavy} 个大型模组：{names}）")
                    .replace("{count}", enabledMods.size.toString())
                    .replace("{heavy}", heavyDetected.size.toString())
                    .replace("{names}", heavyNames.joinToString("、"))
            } else ui.t("已启用 {count} 个模组").replace("{count}", enabledMods.size.toString())
            advPanel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("设备与内存信息"),
                    detail = listOf(deviceLine, ramLine, modsLine).filter(String::isNotEmpty).joinToString("\n"),
                    buttons = listOf(BtnOut(ui.t("复制配置"), "settings.copyDeviceSpecs")),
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
        val tierNames = mapOf("low" to "低配", "mid" to "中配", "high" to "高配", "flagship" to "旗舰")
        val dustCeiling = when (recTier) { "low" -> 1200; "mid" -> 2500; "high" -> 4500; else -> 6000 }

        val panel = PanelOut(
            title = ui.t("游戏特效与流畅度"),
            collapsible = true,
            expanded = cfg.engineEffectsExpanded,
            expandAction = "settings.toggleEffectsExpand",
            hasMasterToggle = true,
            masterChecked = mobilePerfOn,
            masterLabel = ui.t(if (mobilePerfOn) "开启" else "关"),
            masterAction = "effects.masterToggle:${if (mobilePerfOn) 0 else 1}|$recTier",
        )
        if (!cfg.engineEffectsExpanded) {
            out.add(panel)
            return
        }

        val recBadge = ui.t("最适合本机：{tier}").replace("{tier}", ui.t(tierNames[recTier] ?: "中配"))
        panel.blocks.add(
            BlockOut.ActionRow(
                title = recBadge,
                badge = if (mobilePerfOn && activeTier == "custom") ui.t("自定义配置") else "",
                buttons = if (mobilePerfOn && activeTier != recTier) listOf(BtnOut(ui.t("恢复推荐"), "effects.tier:$recTier")) else emptyList(),
            ),
        )
        if (!mobilePerfOn) {
            panel.blocks.add(BlockOut.Banner(ui.t("当前已关闭（使用原版游戏特效）。打开右上角开关或点击下方任意档位即可启用。")))
        }
        evaluatePerfFixesConflict(ui.state)?.let { conflict ->
            panel.blocks.add(
                BlockOut.Banner(
                    text = ui.t("⚠ 检测到已启用「{mods}」模组，会与启动器内置的本地性能优化冲突。").replace("{mods}", conflict.modNames.joinToString("、")),
                    tone = 1,
                    btnLabel = ui.t("禁用模组"),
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
                        if (mobilePerfOn) "⚠ 检测到已启用性能优化模组（{mods}）。同时开启本项可能导致重复挂钩并降低帧率，建议关闭本项或停用冲突模组。"
                        else "已检测到性能优化模组（{mods}），保持关闭可避免重复优化冲突。",
                    ).replace("{mods}", names),
                    tone = if (mobilePerfOn) 1 else 0,
                ),
            )
        }

        val tiers = listOf(
            Triple("low", "低配", "最流畅" to "粒子更少，画面更流畅"),
            Triple("mid", "中配", "均衡" to "画面与流畅度兼顾"),
            Triple("high", "高配", "好看" to "粒子更多，发热轻度保护"),
            Triple("flagship", "旗舰", "最高画质" to "粒子与特效拉满"),
        )
        panel.blocks.add(
            BlockOut.OptionCards(
                colsWide = 4,
                cards = tiers.map { (id, name, pair) ->
                    val isRec = recTier == id
                    CardOut(
                        title = ui.t(name),
                        tag = if (isRec) ui.t("最适合") else ui.t(pair.first),
                        summary = ui.t(pair.second),
                        selected = mobilePerfOn && activeTier == id,
                        highlightedTag = isRec,
                        action = "effects.tier:$id",
                    )
                },
            ),
        )

        val lLbl = when (lighting) { 1 -> "最顺滑"; 2 -> "较快"; 3 -> "更快"; else -> "最快" }
        val rLbl = when (rtCadence) { 0 -> "关"; 1 -> "仅空图层"; 2 -> "2x 均衡"; 3 -> "3x 更快"; else -> "4x 极限" }
        val tLbl = when (thermalMode) { "on" -> "开启"; "light" -> "轻度"; else -> "关" }
        panel.blocks.add(
            BlockOut.ActionRow(
                title = "${ui.t("粒子")} $dust · ${ui.t("光照")} ${ui.t(lLbl)} · ${ui.t("图层缓存")} ${ui.t(rLbl)} · ${ui.t("温控")} ${ui.t(tLbl)}",
                buttons = listOf(BtnOut(ui.t(if (cfg.engineEffectsCustomOpen) "收起自定义" else "自定义细节"), "settings.toggleEffectsCustom", style = 2)),
            ),
        )

        if (cfg.engineEffectsCustomOpen) {
            panel.blocks.add(
                BlockOut.SliderBlock(
                    id = 102,
                    title = ui.t("粒子数量上限"),
                    detail = ui.t("屏幕上同时能显示的火花、尘土与爆炸特效数量。"),
                    value = dust,
                    min = EngineEffectsConfig.MIN_DUST_BUDGET,
                    max = EngineEffectsConfig.MAX_DUST_BUDGET,
                    step = 50,
                    valueText = dust.toString(),
                    actionPrefix = "slider:dust",
                    presets = listOf(600 to "${ui.t("低")} · 600", 1500 to "1500", 2000 to "${ui.t("中")} · 2000", 3500 to "${ui.t("高")} · 3500", 6000 to "${ui.t("最高")} · 6000")
                        .map { (v, lbl) -> ChipOut(lbl, "effects.int:MaxActiveDustBudget=$v", dust == v) },
                    warning = if (dust > dustCeiling) ui.t("⚠ 粒子上限超过本机建议范围，战斗特效多时可能导致掉帧。") else "",
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("发烫自动降负载"),
                    detail = ui.t("手机变热时自动减少部分特效，防止掉帧卡顿。"),
                    chips = listOf("on" to "开启", "light" to "轻度", "off" to "关").map { (id, lbl) ->
                        ChipOut(ui.t(lbl), "effects.str:ThermalStepDownMode=$id", thermalMode == id)
                    },
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("光照更新速度"),
                    detail = ui.t("灯光和火把的刷新频率；更新越慢越省性能。"),
                    chips = listOf(1 to "最顺滑", 2 to "较快", 3 to "更快", 4 to "最快").map { (v, lbl) ->
                        ChipOut(ui.t(lbl), "effects.int:LightingUpdateBudget=$v", lighting == v)
                    },
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("智能世界图层缓存"),
                    detail = ui.t("跳过重绘空白或未变化的方块、背景墙与水面图层；所有手机大幅提速且无画面损失。"),
                    chips = listOf(0 to "关", 1 to "仅空图层", 2 to "2x 均衡", 3 to "3x 更快", 4 to "4x 极限").map { (v, lbl) ->
                        ChipOut(ui.t(lbl), "effects.int:RenderTargetCadence=$v", rtCadence == v)
                    },
                ),
            )
            panel.blocks.add(
                BlockOut.ChipsRow(
                    title = ui.t("屏幕外特效范围"),
                    detail = ui.t("离屏幕边缘多远的粒子继续计算。"),
                    chips = listOf(
                        ChipOut(ui.t("较近（更省性能）"), "effects.bool:LowEndCullMargins=1", lowMargins),
                        ChipOut(ui.t("正常"), "effects.bool:LowEndCullMargins=0", !lowMargins),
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

            panel.blocks.add(BlockOut.Divider(ui.t("基础提速开关")))
            addPairToggle("跳过屏幕外粒子", "不计算看不见的火花与碎片，大幅减少卡顿。", "OffscreenDustCulling", "OffscreenGoreCulling")
            addBoolToggle("跳过屏幕外视觉效果", "不绘制屏幕外的纯视觉元素（无画面变化）。", "OffscreenVisualDrawCulling")
            addBoolToggle("更快的方块绘制", "用更快的方式绘制方块和墙壁（无画面变化）。", "TileBatching")
            addPairToggle("减少突然卡顿", "优化内存回收与复用，减少探索时的瞬间卡顿（无画面变化）。", "GcSustainedLowLatency", "HotLoopPooling")
            addPairToggle("更快的发光与光照", "加速火把发光与资源读取（无画面变化）。", "SimdLightBlur", "AssetLookupCache")
            addBoolToggle("多核处理器加速", "让手机的大核心更高效地分担游戏计算（无画面变化）。", "BigLittleParallelTuning")

            panel.blocks.add(BlockOut.Divider(ui.t("内存与资源加载优化")))
            addBoolToggle("内存精简与对象池回收", "去重图鉴数据、自动修剪共享数组池并清理已卸载模组残留，降低大型模组包内存占用。", "CompactMemory")
            addBoolToggle("资源解压缓冲区复用", "复用原图与 XNB 解压大缓冲区，减少加载与切图时的内存峰值与卡顿。", "PoolAssetBuffers")
            addBoolToggle("音乐按需解码", "仅在播放时打开模组音乐流，静默一段时间后自动释放，大幅节省音乐包内存。", "LazyMusic")
            addBoolToggle("精简挂钩 IL 缓存", "加载完成后释放 MonoMod 中间代码副本，节省数十 MB 托管内存（卸载前自动恢复）。", "TrimHookMemory")
            addBoolToggle("纹理按需加载（实验）", "推迟加载模组纹理直到首次绘制，可显著降低显存与内存占用；首次绘制个别模组贴图时可能有短暂微卡顿。", "LazyTextures")
            addBoolToggle("后台预解压附近原版纹理（实验）", "探索时在后台提前解压附近原版 XNB 纹理（上限 24 MB），减少进入新区域时的首帧卡顿。", "BackgroundXnbPreload")

            panel.blocks.add(BlockOut.Divider(ui.t("渲染、界面与大型模组专项优化")))
            addBoolToggle("大型模组包专项优化", "内置灾厄、Luminance、灾厄熵、灾厄大修、InnoVault、法狗、魔法存储、合成表浏览、真实天空等模组的高开销修复。", "ModPackFixes")
            addBoolToggle("界面层列表复用与缓存", "复用每帧界面图层列表并按逻辑帧缓存模组界面修改，保持触控按钮实时响应。", "InterfaceListPerTick")
            addBoolToggle("探索时区块预构建", "按镜头移动方向每帧小预算提前构建附近未完成区块，消除高速跑图掉帧。", "PreframeSections")

            panel.blocks.add(BlockOut.Divider(ui.t("高帧率进阶优化（>60 FPS）")))
            addBoolToggle("分散单人世界更新（实验）", "在高于 60 FPS 的单人游戏中将世界更新分散到渲染间隔执行，使帧时间更平稳。", "SpreadWorldUpdate")
            addBoolToggle("后台线程光照模糊（实验）", "在后台线程并行执行光照模糊，减轻主线程压力。", "BlurLightInBackground")
            addBoolToggle("实体绘制帧间复用（实验）", "高帧率模式下在相邻渲染帧间复用未变化实体、玩家与粒子的绘制顶点，降低重复开销。", "ReplayEntityDraws")
            addBoolToggle("拆分游戏刻更新（需 HighFPSSupport）", "启用 HighFPSSupport 运动插值时将单人世界更新拆分为 4 个子阶段以平滑帧间隔。", "SplitTicks")

            panel.blocks.add(BlockOut.Divider(ui.t("多人联机优化")))
            addBoolToggle("拦截客户端幽灵刷怪", "联机破坏方块时拦截仅在客户端错误触发的 NPC 生成，避免出现幽灵怪。", "BlockClientTileSpawns")
            addBoolToggle("联机区块流式预加载", "移动遇到未加载区块时平滑暂留速度防穿模，主机端按玩家速度提前发送前方区块。", "TileStreaming")
            addBoolToggle("平滑远程玩家位移", "平滑吸收联机其他玩家的服务器位置纠偏瞬移，让多人移动更自然。", "SmoothOtherPlayers")
            addBoolToggle("联机弱机降频模式", "联机时将远离屏幕的非 Boss 实体降至 1/6 更新频率，显著降低低配机联机卡顿。", "WeakPcMode", default = false)
            addBoolToggle("隐藏其他玩家攻击弹幕", "联机时不更新也不绘制其他玩家的友方攻击弹幕（保留治疗、敌方攻击与 PvP 弹幕）。", "HideOtherPlayersAttacks", default = false)
        }

        panel.blocks.add(BlockOut.Banner(ui.t("仅调整游戏内的粒子、光照与提速项，不会改动分辨率、内存或性能模式。按实例保存到 userdata/PerfConfig.json，下次启动生效。")))
        out.add(panel)
    }

    private fun buildControlsAndPatches(ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val prof = cfg.controlsProfile
        val ready = prof != null && !cfg.controlsSaving
        val panel = PanelOut(title = ui.t("触控与输入"))
        panel.blocks.add(
            BlockOut.ActionRow(
                ui.t("控制布局包"),
                ui.t("按键与输入"),
                buttons = listOf(BtnOut(ui.t("管理"), "nav:controls", style = 2)),
            ),
        )
        for ((field, title, desc) in listOf(
            Triple("SingleTapLeftClick", "单指点按映射为鼠标左键", "直接触控时，单指轻点会在触点位置单击左键。下次启动游戏时生效。"),
            Triple("AutoHideControlsForKeyboardMouse", "键鼠自动隐藏触控", "使用实体键盘或鼠标时自动隐藏触控按键并切换为桌面快捷栏，轻触屏幕恢复触控。"),
            Triple("ShowModHotkeyWheel", "模组快捷键轮盘", "在游戏内提供 4 向模组快捷轮盘，自动填充怒气、肾上腺素、冲刺与和谐法杖等常用模组键位。"),
        )) {
            val def = field != "SingleTapLeftClick"
            val cur = prof?.optBoolean(field, def) ?: def
            panel.blocks.add(BlockOut.ToggleRow(ui.t(title), ui.t(desc), cur, enabled = ready, action = "input.toggle:$field=${if (cur) 0 else 1}"))
        }
        out.add(panel)

        // Built-in & Optional Game Patches (cleanly collapsible right under Controls)
        val patches = ui.state.optJSONArray("patches").objects()
        val patchPanel = PanelOut(
            title = if (patches.isNotEmpty()) "${ui.t("游戏补丁")} (${patches.size})" else ui.t("游戏补丁"),
            collapsible = true,
            expanded = cfg.patchesExpanded,
            expandAction = "settings.togglePatches",
        )
        if (cfg.patchesExpanded) {
            patchPanel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("内置适配"),
                    buttons = listOf(
                        BtnOut(ui.t("管理"), "nav:patches", style = 2),
                        BtnOut(ui.t("导入补丁"), "import:patch"),
                    ),
                ),
            )
            for (pt in patches) {
                val id = pt.optString("id")
                val builtin = pt.optBoolean("builtin")
                val name = pt.optString("name").let { if (builtin) ui.t(it) else it }
                val desc = pt.libraryString("description").let { if (builtin) ui.t(it) else it }
                val required = pt.optBoolean("required")
                val enabled = pt.optBoolean("enabled")
                if (required) {
                    patchPanel.blocks.add(BlockOut.ActionRow(name, desc, badge = ui.t("必需")))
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
        val panel = PanelOut(title = ui.t("界面外观"))

        val langs = linkedMapOf("system" to ui.t("跟随系统"), "zh-CN" to "简体中文", "en" to "English", "ru" to "Русский", "es" to "Español", "pt" to "Português")
        val curLang = p.optString("language", "system")
        panel.blocks.add(BlockOut.ChipsRow(ui.t("界面语言"), chips = langs.map { (k, v) -> ChipOut(v, "pref.set:language=$k", curLang == k) }))

        val curTheme = p.launcherThemeMode
        panel.blocks.add(
            BlockOut.ChipsRow(
                ui.t("主题模式"),
                chips = listOf("light" to "☼ ${ui.t("浅色")}", "dark" to "☾ ${ui.t("深色")}", "system" to ui.t("跟随系统")).map { (k, v) ->
                    ChipOut(v, "pref.set:theme=$k", curTheme == k)
                },
            ),
        )

        val styleChips = listOf("liquid" to "液态玻璃", "tml" to "泰拉风", "default" to "玻璃风").map { (k, v) ->
            ChipOut(ui.t(v), "pref.set:themeStyle=$k", skin == k)
        }
        panel.blocks.add(BlockOut.ChipsRow(ui.t("主题样式"), chips = styleChips))
        if (liquid) {
            panel.blocks.add(
                BlockOut.ActionRow(
                    title = ui.t("液态玻璃质感"),
                    buttons = listOf(
                        BtnOut(
                            ui.t(if (cfg.liquidControlsExpanded) "收起液态玻璃设置" else "调整液态玻璃"),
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
                    title = ui.t("液态玻璃质感"),
                    chips = listOf(
                        ChipOut(ui.t("晶透玻璃"), "pref.set:liquidVariant=clear", lVar == "clear"),
                        ChipOut(ui.t("标准玻璃"), "pref.set:liquidVariant=regular", lVar == "regular"),
                    ),
                ),
            )
            val blur = p.optInt("liquidBlur", 18).coerceIn(0, 32)
            panel.blocks.add(BlockOut.SliderBlock(104, ui.t("背景模糊"), value = blur, min = 0, max = 32, step = 1, valueText = "${blur}px", unit = "px", actionPrefix = "slider:liquidBlur"))
            val trans = p.optInt("liquidTransparency", 48).coerceIn(0, 100)
            panel.blocks.add(BlockOut.SliderBlock(105, ui.t("透明度"), value = trans, min = 0, max = 100, step = 2, valueText = "$trans%", unit = "%", actionPrefix = "slider:liquidTransparency"))
            val hl = p.optInt("liquidHighlight", 65).coerceIn(0, 100)
            panel.blocks.add(BlockOut.SliderBlock(106, ui.t("高光强度"), value = hl, min = 0, max = 100, step = 5, valueText = "$hl%", unit = "%", actionPrefix = "slider:liquidHighlight"))
        }

        panel.blocks.add(BlockOut.ActionRow(ui.t("界面外观"), buttons = listOf(
            BtnOut(ui.t("启动器字体"), "settings.font"), BtnOut(ui.t("TMLP 图标"), "settings.icon"),
        )))
        val intro = p.optBoolean("launcherIntro", true)
        panel.blocks.add(BlockOut.ToggleRow(ui.t("启动器进入动画"), checked = intro, action = "pref.bool:launcherIntro=${if (intro) 0 else 1}"))
        val curOrient = p.optString("orientation", "landscape")
        panel.blocks.add(
            BlockOut.ChipsRow(
                ui.t("启动器方向"),
                chips = listOf("landscape" to "横屏", "portrait" to "竖屏").map { (k, v) -> ChipOut(ui.t(v), "pref.set:orientation=$k", curOrient == k) },
            ),
        )
        val motion = p.optBoolean("motion", true)
        panel.blocks.add(BlockOut.ToggleRow(ui.t("界面动效"), ui.t("减少动态效果，保留操作反馈。"), motion, action = "pref.bool:motion=${if (motion) 0 else 1}"))
        out.add(panel)

        // Panel 2: Background & Loading Screen (combined cleanly!)
        val bgPanel = PanelOut(title = ui.t("自定义背景"))
        val bgMode = p.optString("background", "none")
        val effBg = if (liquid && bgMode == "diy") "none" else bgMode
        val bgChips = mutableListOf(ChipOut(ui.t("纯色"), "wallpaper.mode:none", effBg == "none"))
        if (!liquid) bgChips.add(ChipOut(ui.t("自定色"), "wallpaper.mode:diy", effBg == "diy"))
        bgChips.add(ChipOut(ui.t("图片背景"), "wallpaper.mode:custom", effBg == "custom"))
        bgChips.add(ChipOut(ui.t(if (cfg.wallpaperVideoBusy) "正在处理视频…" else "视频背景"), "wallpaper.mode:video", effBg == "video", enabled = !cfg.wallpaperVideoBusy))
        bgPanel.blocks.add(BlockOut.ChipsRow(ui.t("背景样式"), chips = bgChips))

        val bgExtraBtns = mutableListOf<BtnOut>()
        if (bgMode == "custom") bgExtraBtns.add(BtnOut(ui.t("移除图片"), "wallpaper.removeImage", style = 3))
        if (bgMode == "video") bgExtraBtns.add(BtnOut(ui.t("移除视频"), "wallpaper.removeVideo", style = 3, enabled = !cfg.wallpaperVideoBusy))
        if (liquid && bgMode !in listOf("custom", "video")) {
            bgExtraBtns.add(BtnOut(ui.t("调整渐变背景"), "settings.flowDialog", style = 2))
        }
        if (bgExtraBtns.isNotEmpty()) {
            bgPanel.blocks.add(BlockOut.ActionRow(ui.t("背景操作"), buttons = bgExtraBtns))
        }

        // Game Loading Animation (with Remove Animation + Restore Default Animation)
        val animInfo = LoadingArtwork.inspect(context, false)
        val animCustom = animInfo.kind != LoadingArtwork.ArtworkKind.DEFAULT
        val animRemoved = !p.optBoolean("loadingAnimationEnabled", true)
        val animDetail = when {
            animRemoved -> ui.t("已移除游戏加载动画")
            animInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET && animInfo.spec.isSpritesheet ->
                "${ui.t("精灵图")} ${animInfo.spec.columns}×${animInfo.spec.rows} · ${animInfo.spec.frameCount} ${ui.t("帧")} · ${animInfo.spec.fps} FPS"
            else -> ui.t("自定义启动动画（GIF / WebP / PNG / MP4）")
        }
        val animBtns = mutableListOf<BtnOut>()
        if (!animRemoved && animInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET) {
            animBtns.add(BtnOut(ui.t("精灵图设置"), "artwork.spritesheet:0", enabled = !cfg.loadingArtworkBusy))
        }
        animBtns.add(BtnOut(ui.t("选择动图"), "artwork.pick:0", enabled = !cfg.loadingArtworkBusy))
        if (!animRemoved) {
            animBtns.add(BtnOut(ui.t("移除动画"), "artwork.removeAnim", style = 3, enabled = !cfg.loadingArtworkBusy))
        }
        if (animCustom || animRemoved) {
            animBtns.add(BtnOut(ui.t("恢复默认动画"), "artwork.restore:0", style = 2, enabled = !cfg.loadingArtworkBusy))
        }
        bgPanel.blocks.add(BlockOut.ActionRow(ui.t("游戏加载动画"), animDetail, buttons = animBtns))

        // Game Loading Background
        val bgInfo = LoadingArtwork.inspect(context, true)
        val bgCustom = bgInfo.kind != LoadingArtwork.ArtworkKind.DEFAULT
        val bgDetail = if (bgInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET && bgInfo.spec.isSpritesheet) {
            "${ui.t("精灵图")} ${bgInfo.spec.columns}×${bgInfo.spec.rows} · ${bgInfo.spec.frameCount} ${ui.t("帧")} · ${bgInfo.spec.fps} FPS"
        } else "PNG / JPEG / GIF / WebP / MP4"
        val bgBtns = mutableListOf<BtnOut>()
        if (bgInfo.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET) {
            bgBtns.add(BtnOut(ui.t("精灵图设置"), "artwork.spritesheet:1", enabled = !cfg.loadingArtworkBusy))
        }
        bgBtns.add(BtnOut(ui.t("选择背景文件"), "artwork.pick:1", enabled = !cfg.loadingArtworkBusy))
        if (bgCustom) {
            bgBtns.add(BtnOut(ui.t("恢复主题背景"), "artwork.restore:1", style = 2, enabled = !cfg.loadingArtworkBusy))
        }
        bgPanel.blocks.add(BlockOut.ActionRow(ui.t("游戏加载背景"), bgDetail, buttons = bgBtns))
        if (LoadingArtwork.isCustomVideo(context, background = true)) {
            val audio = p.optBoolean("loadingBackgroundVideoAudio", false)
            bgPanel.blocks.add(BlockOut.ToggleRow(ui.t("播放加载背景视频音频"), checked = audio,
                action = "pref.bool:loadingBackgroundVideoAudio=${if (audio) 0 else 1}"))
        }
        bgPanel.blocks.add(BlockOut.ActionRow(ui.t("加载界面自定义"), buttons = listOf(
            BtnOut(ui.t("设置"), "settings.loading", style = 1),
        )))
        out.add(bgPanel)
    }

    private fun buildStorage(ui: LauncherUi, cfg: RustSettingsState, out: MutableList<PanelOut>) {
        val info = cfg.storageInfo
        val p = ui.preferences
        val panel = PanelOut(title = ui.t("存储与下载"))
        val wifi = p.optBoolean("wifiOnly", false)
        panel.blocks.add(BlockOut.ToggleRow(ui.t("仅在 Wi-Fi 下下载"), ui.t("启用后阻止使用计费网络下载。"), wifi, action = "pref.bool:wifiOnly=${if (wifi) 0 else 1}"))
        panel.blocks.add(BlockOut.ActionRow(ui.t("存档备份"), ui.t("备份或恢复当前实例中的角色和世界。"), buttons = listOf(BtnOut(ui.t("管理备份"), "nav:backups"))))
        panel.blocks.add(
            BlockOut.ActionRow(
                ui.t("缓存管理"),
                ui.t("仅清理启动器下载临时文件。"),
                badge = if (info.has("cacheBytes")) librarySize(info.optLong("cacheBytes")) else "",
                buttons = listOf(
                    BtnOut(
                        ui.t("清理缓存"),
                        "confirm:storage.clearCache\u001f${ui.t("清理缓存")}\u001f${ui.t("仅清理启动器下载临时文件。")}\u001f${ui.t("清理")}\u001f1",
                        style = 3,
                    ),
                ),
            ),
        )
        val actBtns = mutableListOf<BtnOut>()
        if (!ui.state.optBoolean("storageGranted")) {
            actBtns.add(BtnOut(ui.t("授予文件访问权限"), "files.permission", style = 1))
        } else if (!info.optBoolean("shared") || !info.optBoolean("sharedExists")) {
            actBtns.add(BtnOut(ui.t("使用共享游戏目录"), "storage.enableShared", style = 1))
        }
        actBtns.add(BtnOut(ui.t("文件浏览器"), "nav:files"))
        panel.blocks.add(
            BlockOut.ActionRow(
                title = ui.t("存储模式"),
                badge = if (ui.state.optBoolean("storageGranted") && info.optBoolean("shared") && info.optBoolean("sharedExists")) ui.t("已使用共享游戏目录") else "",
                buttons = actBtns,
            ),
        )
        out.add(panel)

        // Collapsible Folder Locations panel (hides verbose raw file paths by default)
        val dirPanel = PanelOut(
            title = ui.t("游戏与用户数据"),
            collapsible = true,
            expanded = cfg.storagePathsExpanded,
            expandAction = "settings.toggleStoragePaths",
        )
        if (cfg.storagePathsExpanded) {
            for ((key, label) in listOf(
                "sharedRoot" to "共享游戏目录",
                "games" to "发行包",
                "userdata" to "用户数据",
                "mods" to "模组",
                "cache" to "下载缓存",
                "availableBytes" to "可用空间",
            )) {
                if (!info.has(key)) continue
                val value = if (key.endsWith("Bytes")) librarySize(info.optLong(key)) else info.optString(key)
                val canOpen = key in setOf("games", "userdata", "mods") || (key == "sharedRoot" && info.optBoolean("sharedExists"))
                dirPanel.blocks.add(
                    BlockOut.ActionRow(
                        title = ui.t(label),
                        detail = value,
                        buttons = if (canOpen) listOf(BtnOut(ui.t("打开"), "storage.open:$key")) else emptyList(),
                    ),
                )
            }
        }
        out.add(dirPanel)
    }

    private fun buildAbout(ui: LauncherUi, out: MutableList<PanelOut>) {
        val p1 = PanelOut(title = ui.t("关于启动器"))
        p1.blocks.add(
            BlockOut.HeroHeader(
                icon = 35,
                title = "tML Pocket Launcher",
                subtitle = ui.t("在 Android 上玩 tModLoader。导入自己的 Terraria 资源，为不同玩法建立实例，各自保存角色、世界、模组和触控布局。"),
                badge = "Android · ${BuildConfig.VERSION_NAME}",
            ),
        )
        p1.blocks.add(
            BlockOut.ActionRow(
                ui.t("版本与更新"),
                buttons = listOf(
                    BtnOut(ui.t("检查更新"), "about.checkUpdate", style = 1),
                    BtnOut(ui.t("公告"), "nav:news"),
                ),
            ),
        )
        p1.blocks.add(
            BlockOut.ActionRow(
                ui.t("诊断日志"),
                buttons = listOf(
                    BtnOut(ui.t("查看日志"), "nav:logs"),
                    BtnOut(ui.t("操作记录"), "nav:activity"),
                ),
            ),
        )
        p1.blocks.add(
            BlockOut.ActionRow(
                ui.t("项目地址"),
                buttons = listOf(
                    BtnOut("GitHub", "openUrl:$projectSite"),
                    BtnOut(ui.t("阅读入门指南"), "openUrl:$projectSite/blob/HEAD/docs/getting-started.md"),
                    BtnOut(ui.t("查看 GitHub Issues"), "openUrl:$projectSite/issues"),
                ),
            ),
        )
        out.add(p1)

        val licenseText = listOf(
            "SteamKit2: LGPL-2.1-only。未修改的独立程序集，源码来自 SteamRE/SteamKit。",
            "RotatingartLauncher 触摸、显示、帧率、控制台与联机适配：GPL-3.0，源码位于 external/tML-Pocket-Patches。MobileJoystick 作者为 yu，游戏补丁源码和素材来源见 managed/MobileLauncher.Gameplay。",
            "完整许可文件随 APK 提供。",
        ).joinToString("\n\n") { ui.t(it) }

        val p2 = PanelOut(title = ui.t("社区交流"))
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("社区交流"),
                buttons = listOf(
                    BtnOut("Discord", "openUrl:https://discord.gg/EzChN5tDW"),
                    BtnOut(ui.t("QQ 群"), "openUrl:https://qm.qq.com/q/260HNI4rsU"),
                    BtnOut("YouTube", "openUrl:https://www.youtube.com/@tMLPocketLauncher"),
                ),
            ),
        )
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("支持我们"),
                buttons = listOf(
                    BtnOut(ui.t("前往爱发电"), "openUrl:https://ifdian.net/a/FireworkSky"),
                    BtnOut(ui.t("前往 Patreon"), "openUrl:https://www.patreon.com/cw/tMLPocketLauncher"),
                ),
            ),
        )
        p2.blocks.add(
            BlockOut.ActionRow(
                ui.t("日志与许可"),
                buttons = listOf(
                    BtnOut(ui.t("开源与许可"), "info:${ui.t("开源与许可")}\u001f$licenseText"),
                    BtnOut(ui.t("查看说明"), "about.notice"),
                ),
            ),
        )
        out.add(p2)
    }

    // -----------------------------------------------------------------------
    // 2. Controls Pack Library & 16:9 Live Canvas Preview
    // -----------------------------------------------------------------------

    fun packControls(w: RustUiBridge.BinWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val listing = cfg.controlListing
        val packs = listing?.optJSONArray("packs").objects()
        val activeId = listing?.optString("activeId").orEmpty()
        val selId = cfg.controlSelectedId
        val selected = packs.find { it.optString("id") == selId }
        val busy = cfg.controlBusy || ui.state.optBoolean("busy")
        val canPe = ui.state.optJSONArray("installedTerraria").objects().any { it.optBoolean("hasPeTextures") }
        val texSource = ui.preferences.optString("controlTextureSource", "drawn")

        fun packName(pack: JSONObject) = if (pack.optBoolean("bundled")) ui.t(pack.optString("name")) else pack.optString("name")

        val title = selected?.let(::packName).orEmpty()
        val author = selected?.optString("author")?.ifBlank { ui.t("未署名") }.orEmpty()
        val version = selected?.optString("layoutVersion")?.ifBlank { ui.t("未注明") }.orEmpty()
        val desc = selected?.optString("description")?.let {
            if (it.isBlank()) ui.t("暂无布局说明。") else if (selected.optBoolean("bundled")) ui.t(it) else it
        }.orEmpty()
        val notesFull = if (selected != null) {
            listOfNotNull(
                title,
                "${ui.t("作者")} · $author",
                "${ui.t("版本")} · $version",
                desc,
                selected.optInt("skippedControls").takeIf { it > 0 }?.let {
                    ui.t("此布局包中有 {count} 个控件暂不支持，导入时已跳过。").replace("{count}", it.toString())
                },
                DateFormat.getDateInstance().format(Date(selected.optLong("createdAt"))) + " · " + maxOf(1, (selected.optLong("sizeBytes") + 1023) / 1024) + " KiB",
            ).joinToString("\n\n")
        } else ""

        w.bool(busy)
        w.bool(cfg.controlLoading)
        w.str(cfg.controlError)
        w.bool(cfg.controlShowBg)
        w.u64(cfg.controlBgThumbId)
        w.bool(canPe && texSource == "pe")
        w.bool(canPe)
        w.str(selId)
        w.str(activeId)
        w.str(title)
        w.str("${ui.t("作者")} · $author  |  ${ui.t("版本")} · $version")
        w.str(desc)
        w.str(notesFull)
        w.str(ui.t("控制布局包"))
        w.str(ui.t("新建"))
        w.str(ui.t("导入"))
        w.str(ui.t("应用"))
        w.str(ui.t("已应用"))
        w.str(ui.t("导出"))
        w.str(ui.t("复制文件"))
        w.str(ui.t("删除"))
        w.str(ui.t("界面与控件纹理"))
        w.str(ui.t("PC 纹理"))
        w.str(ui.t(if (canPe) "PE 纹理" else "PE 纹理（需先导入手机版资源）"))
        w.str(ui.t("显示游戏背景"))
        w.str(ui.t("布局说明"))
        w.str(ui.t("在游戏的自定义布局中选中控件，点「更多属性」即可调整。"))
        w.str(ui.t(if (listing == null) "正在读取布局包…" else "尚无布局包。保存当前布局，或导入他人分享的 ZIP。"))
        w.str(ui.t("刷新"))
        w.str(ui.t("用此包替换当前布局？"))
        w.str(ui.t("删除这个布局包？"))

        w.i32(packs.size)
        for (pk in packs) {
            val id = pk.optString("id")
            w.str(id)
            w.str(packName(pk))
            w.bool(id == activeId)
            w.bool(id == selId)
        }

        // Compute real control layout positions for 16:9 canvas
        val preview = cfg.controlPreview
        val nodes = if (preview != null && !preview.optBoolean("HideGameControls")) {
            val aspect = 16f / 9f
            val prefScale = preview.num("UIScale", 1f).coerceIn(0.5f, 1f)
            val uiScale = 1.05f * prefScale
            val isCustom = preview.index("ControlLayout", listOf("Simple", "Advanced", "Custom"), 1) == 2
            val baseOpacity = if (cfg.controlShowBg) preview.num("Opacity", 0.78f) else 1f
            preview.previewControls()
                .map { c ->
                    var b = controlBounds(c, preview, aspect, uiScale)
                    if (!isCustom) {
                        val bw = (b.width * 1.25f).coerceIn(0f, 1f)
                        val bh = (b.height * 1.25f).coerceIn(0f, 1f)
                        b = ControlBounds(b.x.coerceIn(bw / 2f, 1f - bw / 2f), b.y.coerceIn(bh / 2f, 1f - bh / 2f), bw, bh)
                    }
                    val data = c.paint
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
                    val op = (baseOpacity * (data?.num("opacity", 0.85f) ?: 0.85f)).coerceIn(0.15f, 1f)
                    val knob = (data?.num("stickKnobSize", 0.42f) ?: 0.42f).coerceIn(0.2f, 0.75f)
                    val label = if (k == 0) "" else c.controlName(ui).take(8)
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

    fun packLogs(w: RustUiBridge.BinWriter, ui: LauncherUi, cfg: RustSettingsState) {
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
        w.str(ui.t("刷新"))
        w.str(ui.t("复制"))
        w.str(ui.t("导出游戏日志"))
        w.str(ui.t("分享最近一次崩溃诊断包"))
        w.str(ui.t("导出启动器日志"))
        w.str(ui.t("全部"))
        w.str(ui.t("错误"))
        w.str(ui.t("警告"))
        w.str(ui.t("信息"))
        w.str(ui.t(if (cfg.logsLoading) "正在读取…" else "暂无日志内容。"))

        w.i32(filtered.size)
        for ((lvl, text) in filtered) {
            w.u8(lvl)
            w.str(text)
        }
    }

    // -----------------------------------------------------------------------
    // 4. Session Activity Timeline
    // -----------------------------------------------------------------------

    fun packActivity(w: RustUiBridge.BinWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val filterName = when (cfg.activityFilter) { 1 -> "配置"; 2 -> "任务"; 3 -> "提示"; else -> "全部" }
        val entries = ui.history.asReversed().filter { filterName == "全部" || it.kind == filterName }
        val fmt = DateFormat.getTimeInstance(DateFormat.SHORT, Locale.forLanguageTag(ui.language))

        w.u8(cfg.activityFilter)
        w.str(ui.t("全部"))
        w.str(ui.t("配置"))
        w.str(ui.t("任务"))
        w.str(ui.t("提示"))
        w.str(ui.t("清空记录"))
        w.str(ui.t("清空本次操作记录？"))
        w.str(ui.t("只清除当前会话的记录，游戏数据与设置不受影响。"))
        w.str(ui.t("确认清空"))
        w.str(ui.t("仅本次会话"))
        w.str(if (filterName == "全部") ui.t("暂无记录") else ui.t("暂无{filter}记录").replace("{filter}", ui.t(filterName)))
        w.str(ui.t("操作后会显示在这里，不会在刷新后保留。"))

        w.i32(entries.size)
        for (e in entries) {
            val ico = when (e.kind) { "配置" -> 4; "任务" -> 9; else -> 10 }
            w.u8(ico)
            w.str(ui.t(e.text))
            w.str("${ui.t(e.kind)} · ${fmt.format(Date(e.time))}")
        }
    }

    // -----------------------------------------------------------------------
    // 5. News & Release Announcements
    // -----------------------------------------------------------------------

    fun packNews(w: RustUiBridge.BinWriter, ui: LauncherUi, cfg: RustSettingsState) {
        val chinese = ui.language == "zh"
        val entries = cfg.newsEntries
        val errBanner = when {
            cfg.newsFailed -> ui.t(if (entries == null) "无法获取公告，请检查网络后重试。" else "同步失败，正在显示上次保存的公告。")
            entries == null -> ui.t("正在获取公告…")
            else -> ""
        }
        val items = mutableListOf<Triple<String, String, Pair<String, List<Pair<String, String>>>>>()
        items.add(
            Triple(
                if (chinese) "轻磨砂控件更新" else "Frosted controls",
                "2026-12-03",
                (if (chinese) "普通控件使用轻磨砂底色，默认透明度为 10%。控件模糊跟随背景模糊滑杆，取其数值的 35%，上限为 8px。侧栏保留玻璃选中效果，开关采用纯色轨道和滑块。"
                else "Standard controls use a lightly blurred surface with 10% transparency. Control blur follows 35% of the background blur setting, up to 8 px.") to emptyList(),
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
        w.str(ui.t("刷新公告"))
        w.str(ui.t("暂无更新公告。"))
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
