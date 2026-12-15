package app.com.tmlpocket.feature.launcher.ui

import app.com.tmlpocket.feature.launcher.launcherThemeStyle
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.com.tmlpocket.BuildConfig
import androidx.compose.ui.res.painterResource
import app.com.tmlpocket.R
import app.com.tmlpocket.core.runtime.GameRuntime
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import app.com.tmlpocket.feature.launcher.LauncherAppIcon
import app.com.tmlpocket.feature.launcher.LauncherFont
import app.com.tmlpocket.feature.launcher.LoadingArtwork
import app.com.tmlpocket.feature.launcher.LoadingAudio
import app.com.tmlpocket.feature.launcher.LoadingMusicPlayer
import app.com.tmlpocket.feature.launcher.LauncherSettings
import app.com.tmlpocket.feature.launcher.SpritesheetAnalyzer
import app.com.tmlpocket.feature.launcher.SpritesheetDrawable
import app.com.tmlpocket.feature.launcher.SpritesheetSpec
import app.com.tmlpocket.feature.renderers.Fna3dVersion
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val projectSite = "https://github.com/FireworkSky/tML-Pocket-Launcher"

@Composable
internal fun SettingsPage(page: String, ui: LauncherUi, scrollWithRail: Boolean = false, section: String = ui.settingSection) {
    if (page == "settings" && section == "游戏补丁") {
        LibraryPage("patches",ui)
        return
    }
    Column(if (scrollWithRail) Modifier.fillMaxWidth() else Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (page) {
            "settings" -> {
                when (section) {
                    "外观" -> AppearanceSettings(ui)
                    "性能与运行" -> RuntimeSettings(ui)
                    "游戏渲染" -> RendererSettings(ui)
                    "触控与输入" -> InputSettings(ui)
                    "存储" -> StorageSettings(ui)
                    "关于" -> AboutSection(ui)
                }
            }
            "about" -> AboutSection(ui)
            "storage" -> StorageSettings(ui)
            "logs" -> DiagnosticLogs(ui)
            "activity" -> ActivityList(ui)
            "news" -> NewsSection(ui)
        }
        if (page == "settings" && LocalLauncherSkin.current == "liquid" && LocalConfiguration.current.screenWidthDp <= 480) Spacer(Modifier.height(80.dp))
        if (page != "settings" || section != "外观") Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun Choice(ui: LauncherUi, label: String, value: String, choices: Map<String,String>, before: (@Composable () -> Unit)? = null, change: (String)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    SettingsRow(ui,label) {
        before?.invoke()
        Box {
            LauncherButton(onClick = { expanded = true },modifier = Modifier.widthIn(min = 120.dp,max = if (LocalConfiguration.current.screenWidthDp <= 480) 190.dp else 310.dp)) {
                Text(ui.t(choices[value] ?: value),fontSize = 12.sp,maxLines = 2)
                Text("⌄",Modifier.padding(start = 10.dp),fontSize = 13.sp)
            }
            LauncherSelectMenu(expanded, { expanded = false }) {
                choices.forEach { (id, title) -> DropdownMenuItem(text = { Text(ui.t(title)) }, onClick = { expanded = false; change(id) }) }
            }
        }
    }
}

private val settingDescriptions = mapOf(
    "自定义 Vulkan 驱动" to "选择 ZIP 根目录含 meta.json 的 AdrenoTools 驱动包。导入后在上方选择驱动，下次启动游戏时生效。",
    "界面动效" to "减少动态效果，保留操作反馈。",
    "启动前校验" to "检查实际资源、模组依赖和补丁目标版本。",
    ".NET 运行时" to "按实例保存，重启游戏后生效。",
    "模组开发环境" to "约 6.9 MiB，所有实例共用。在游戏内的「创意工坊 → 开发模组」创建或编译项目。用手机编辑器修改当前实例 ModSources 下的源码。",
    "CPU 调度" to "按实例保存，下次启动游戏时生效。无法识别性能核时沿用系统调度。",
    "启动参数" to "每行一个参数，在下一次启动生效。",
    "FNA3D 渲染引擎版本" to "按实例保存，重启游戏后生效。版本号对应启动器版本。",
    "GLES 离屏渲染优化（实验）" to "允许 GPU 跳过读取即将重绘的临时画面。下次启动游戏时生效。",
    "低精度着色器 mediump（实验，省 GPU）" to "将片元着色器降为 mediump 以减轻 Mali 等中低端 GPU 负载（顶点着色器保持 highp）。若部分模组特效异常可关闭，下次启动生效。",
    "画面放大滤镜" to "控制低分辨率放大到屏幕时的滤镜：平滑柔和、锐利像素（点采样）或 CAS 锐化（0 额外世界 RT）。下次启动生效。",
    "获取 AdrenoTools 驱动" to "从开源社区发布页下载适用于 Adreno GPU 的 Turnip 驱动 ZIP 包。",
    "节省纹理内存（实验）" to "支持 ASTC 的设备可压缩游戏和模组纹理。首次启动可能较慢，贴图细节可能略有变化。重启游戏后生效。",
    "Vulkan 性能日志" to "每 120 帧记录上传量、跳过的空提交和等待耗时。下次启动游戏时生效。",
    "渲染模式" to RENDERER_GUIDE,
    "内部渲染分辨率" to RESOLUTION_GUIDE,
    "游戏帧率上限" to "按实例保存，重启游戏后生效。",
    "解锁高刷新率" to "请求屏幕支持的最高刷新率",
    ".NET 内存回收" to "提高内存回收频率，减少游戏和模组的内存占用。回收更频繁时可能出现短暂停顿。",
    ".NET 堆内存上限" to "限制 .NET 托管堆最大内存，不含 GPU 纹理与原生内存。下次启动生效。",
    "ADPF 性能提示" to "向系统电源管理器报告帧耗时与游戏状态。部分新机型若出现帧率随时间衰减，可关闭此项以恢复系统默认调度。下次启动生效。",
    "Swappy 帧步调控制" to "使用 Android Game SDK 控制垂直同步与呈现节奏。若帧率异常偏低或卡顿，可关闭此项以直出渲染。下次启动生效。",
    "模组加速加载" to "加速模组预编译与资源加载，缩短启动时间并降低加载发热。排查模组崩溃时可关闭。下次启动生效。",
    "Discord 游戏状态" to "游玩时通过本机 Discord 应用显示正在游玩的模组状态。下次启动游戏时生效。",
    "纹理备份存到磁盘（实验）" to "将原版及模组纹理的无损备份写入临时缓存，减少常驻内存。读取原像素时会产生额外磁盘访问。",
    "文本输入" to "游戏内使用 Android 系统键盘。",
    "游戏与用户数据" to "资源、存档与模组分开保存。",
    "存档备份" to "备份或恢复当前实例中的角色和世界。",
    "仅在 Wi-Fi 下下载" to "启用后阻止使用计费网络下载。",
    "下载任务" to "查看进度，暂停或继续下载 tML 版本。",
    "缓存管理" to "仅清理启动器下载临时文件。",
    "界面语言" to "选择启动器的显示语言。",
    "主题样式" to "选择启动器使用的主题视觉样式。",
    "启动器字体" to "选择启动器字体预设，或导入本地 TTF / OTF 字体。",
    "TMLP 图标" to "切换桌面应用图标（预览版默认金树图标）及启动器图标。",
    "启动器方向" to "默认横屏，切换后保留当前页面。",
    "单指点按映射为鼠标左键" to "直接触控时，单指轻点会在触点位置单击左键。下次启动游戏时生效。",
    "MobileJoystick" to "随启动器加载的游戏补丁，提供双摇杆、触屏背包、菜单与地图。",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsRow(ui: LauncherUi, title: String, detail: String = settingDescriptions[title].orEmpty(), minHeight: androidx.compose.ui.unit.Dp = if (LocalConfiguration.current.screenWidthDp <= 480) 84.dp else 88.dp, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth <= 480.dp
        val rowModifier = Modifier.fillMaxWidth().heightIn(min = minHeight)
            .padding(horizontal = if (narrow) 18.dp else 22.dp, vertical = 10.dp)
        val label: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                Text(ui.t(title), fontSize = 13.sp, lineHeight = 19.sp)
                if (detail.isNotEmpty()) Text(ui.t(detail), Modifier.padding(top = 4.dp), fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (narrow) {
            Column(rowModifier, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                label(Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    content()
                }
            }
        } else {
            Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                // A wide unweighted control must not squeeze the label to nothing: its text
                // would wrap character by character and inflate the whole row height.
                label(Modifier.weight(1f).widthIn(min = 120.dp))
                content()
            }
        }
    }
}

@Composable
private fun Toggle(ui: LauncherUi, title: String, checked: Boolean, change: (Boolean)->Unit) {
    SettingsRow(ui,title) { LauncherSwitch(checked,onCheckedChange = change) }
}

@Composable
private fun SettingToggle(ui: LauncherUi, key: String, title: String, default: Boolean = false) =
    Toggle(ui, title, ui.preferences.optBoolean(key, default)) { ui.save(key, it) }

@Composable
private fun AppearanceSettings(ui: LauncherUi) {
    val p = ui.preferences
    SettingsPanel {
        SettingsHeading(ui.t("界面外观"))
        Choice(ui, "界面语言", p.optString("language","system"), mapOf("system" to "跟随系统", "zh-CN" to "简体中文", "en" to "English", "ru" to "Русский", "es" to "Español", "pt" to "Português")) { ui.save("language",it) }
        ThemeModeRow(ui)
        Choice(ui, "主题样式", p.launcherThemeStyle, mapOf("liquid" to "液态玻璃","tml" to "泰拉风","default" to "玻璃风"), before = { if (p.launcherThemeStyle == "liquid") LiquidControls(ui) }) { ui.save("themeStyle",it) }
        LauncherFontSettings(ui)
        LauncherAppIconSettings(ui)
        Choice(ui, "启动器方向", p.optString("orientation","landscape"), mapOf("portrait" to "竖屏","landscape" to "横屏")) { ui.save("orientation",it) }
        SettingToggle(ui,"motion","界面动效",true)
        SettingToggle(ui,"launcherIntro","启动器进入动画",true)
        AnimationSettings(ui)
        AnimationSettings(ui, background = true)
    }
    Spacer(Modifier.height(8.dp))
    SettingsPanel { LoadingCustomizationSettings(ui) }
    Spacer(Modifier.height(8.dp))
    SettingsPanel { WallpaperSettings(ui) }
    Spacer(Modifier.height(8.dp))
    var sheet by rememberSaveable { mutableStateOf("") }
    Column {
        SettingsPanel {
            SettingsHeading(ui.t("工作空间"))
            SettingsRow(ui, "首页快捷入口", "固定四项常用操作，按你的习惯选择。") {
                WorkspaceAction(ui, "自定义", R.drawable.launcher_sliders) { sheet = "shortcuts" }
            }
            SettingsRow(ui, "操作记录", "查看本次预览的配置、任务与管理操作。") {
                WorkspaceAction(ui, "查看记录", R.drawable.launcher_file) { sheet = "activity" }
            }
        }
        AppearanceCaption(ui, "主题、屏幕方向、动效和快捷入口偏好保存在此浏览器；操作记录仅保留在本次会话。")
    }
    when (sheet) {
        "shortcuts" -> ShortcutPicker(ui) { sheet = "" }
        "activity" -> SettingsSheet(ui, "操作记录", "本次会话的最近 50 条记录；配置、下载和提示分开查看。", { sheet = "" }) {
            ActivityList(ui)
        }
    }
}

@Composable
private fun LauncherFontSettings(ui: LauncherUi) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val hasCustomFont = remember(ui.launcherFontVersion) { LauncherFont.custom(context).isFile }
    val selectedFont = ui.preferences.optString("launcherFont", "system")

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            ui.run {
                try {
                    withContext(Dispatchers.IO) { LauncherFont.import(context, uri) }
                    ui.launcherFontVersion++
                    ui.save("launcherFont", "custom")
                    ui.notify(ui.t("已应用自定义字体"))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: LauncherFont.InvalidFile) {
                    ui.notify(ui.t(error.messageKey))
                } catch (_: Exception) {
                    ui.notify(ui.t("字体文件导入失败"))
                } finally {
                    busy = false
                }
            }
        }
    }

    val options = buildMap {
        put("system", "系统默认")
        put("sans", "无衬线")
        put("serif", "衬线体")
        put("mono", "等宽体")
        put("cursive", "手写体")
        if (hasCustomFont) put("custom", "自定义字体")
    }
    Choice(ui, "启动器字体", if (selectedFont == "custom" && !hasCustomFont) "system" else selectedFont, options) {
        ui.save("launcherFont", it)
    }
    SettingsRow(ui, "导入自定义字体", "支持 TTF / OTF 字体文件，实时生效于启动器界面。") {
        TextButton(
            enabled = !busy,
            onClick = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*")) },
        ) {
            Text(ui.t("选择 TTF/OTF"))
        }
        if (hasCustomFont) {
            TextButton(
                enabled = !busy,
                onClick = {
                    if (LauncherFont.clear(context)) {
                        ui.launcherFontVersion++
                        if (selectedFont == "custom") ui.save("launcherFont", "system")
                    } else {
                        ui.notify(ui.t("无法清除自定义字体"))
                    }
                },
            ) {
                Text(ui.t("恢复默认字体"))
            }
        }
    }
}

@Composable
internal fun LauncherAppIconBadge(ui: LauncherUi, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preset = LauncherAppIcon.resolvePreset(ui.preferences.optString("launcherIcon", ""))
    val customBitmap = remember(ui.launcherIconVersion) { LauncherAppIcon.loadCustomBitmap(context) }
    if (customBitmap != null) {
        Image(
            bitmap = customBitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Image(
            painter = painterResource(LauncherAppIcon.inAppDrawableRes(preset)),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    }
}

@Composable
private fun LauncherAppIconSettings(ui: LauncherUi) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val selectedPreset = LauncherAppIcon.resolvePreset(ui.preferences.optString("launcherIcon", ""))
    val hasCustomIcon = remember(ui.launcherIconVersion) { LauncherAppIcon.custom(context).isFile }

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            ui.run {
                try {
                    withContext(Dispatchers.IO) { LauncherAppIcon.importCustom(context, uri) }
                    ui.launcherIconVersion++
                    ui.notify(ui.t("已更新自定义图标"))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: LauncherAppIcon.InvalidFile) {
                    ui.notify(ui.t(error.messageKey))
                } catch (_: Exception) {
                    ui.notify(ui.t("图标文件导入失败"))
                } finally {
                    busy = false
                }
            }
        }
    }

    val presetChoices = linkedMapOf(
        LauncherAppIcon.CLASSIC to "经典（绿树）",
        LauncherAppIcon.PREVIEW to "金树图标",
    )
    Choice(
        ui = ui,
        label = "TMLP 图标",
        value = selectedPreset,
        choices = presetChoices,
        before = { LauncherAppIconBadge(ui, Modifier.size(34.dp)) },
    ) { chosen ->
        ui.save("launcherIcon", chosen)
        val ok = LauncherAppIcon.applyLauncherAlias(context, chosen)
        ui.launcherIconVersion++
        ui.notify(ui.t(if (ok) "已切换应用图标，桌面图标将在稍后刷新" else "切换应用图标失败"))
    }
    SettingsRow(ui, "自定义应用内图标", "支持 PNG / JPEG / WebP，应用于启动器与游戏内悬浮球按钮。") {
        TextButton(
            enabled = !busy,
            onClick = { iconPicker.launch(arrayOf("image/png", "image/jpeg", "image/webp")) },
        ) {
            Text(ui.t("选择图片"))
        }
        if (hasCustomIcon) {
            TextButton(
                enabled = !busy,
                onClick = {
                    if (LauncherAppIcon.clearCustom(context)) {
                        ui.launcherIconVersion++
                        ui.notify(ui.t("已恢复默认图标"))
                    } else {
                        ui.notify(ui.t("无法清除自定义图标"))
                    }
                },
            ) {
                Text(ui.t("恢复默认图标"))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimationSettings(ui: LauncherUi, background: Boolean = false) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var editSheet by rememberSaveable(background) { mutableStateOf(false) }
    val version = if (background) ui.loadingBackgroundVersion else ui.loadingArtworkVersion
    val info = remember(version, background) { LoadingArtwork.inspect(context, background) }
    val custom = info.kind != LoadingArtwork.ArtworkKind.DEFAULT
    val removed = !background && !ui.preferences.optBoolean("loadingAnimationEnabled", true)
    fun updated() {
        if (background) ui.loadingBackgroundVersion++ else ui.loadingArtworkVersion++
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            ui.run {
                try {
                    withContext(Dispatchers.IO) { LoadingArtwork.import(context, uri, background) }
                    if (!background && !ui.preferences.optBoolean("loadingAnimationEnabled", true)) {
                        ui.request("settings.save", params("preferences" to params("loadingAnimationEnabled" to true)))
                    }
                    updated()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: LoadingArtwork.InvalidFile) {
                    ui.notify(ui.t(error.messageKey))
                } catch (_: Exception) {
                    ui.notify(ui.t(if (background) "加载背景保存失败" else "加载动画保存失败"))
                } finally { busy = false }
            }
        }
    }
    val detail = when {
        removed -> "已移除游戏加载动画"
        info.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET && info.spec.isSpritesheet ->
            "${ui.t("精灵图")} ${info.spec.columns}×${info.spec.rows} · ${info.spec.frameCount} ${ui.t("帧")} · ${info.spec.fps} FPS"
        background -> "PNG / JPEG / GIF / WebP / MP4"
        else -> "自定义启动动画（GIF / WebP / PNG / MP4）"
    }
    // Stacked layout: the preview plus up to three buttons are wider than the space beside
    // the label, which would otherwise squeeze the title/detail column to nothing.
    Column(
        Modifier.fillMaxWidth().heightIn(min = 88.dp)
            .padding(horizontal = if (LocalConfiguration.current.screenWidthDp <= 480) 18.dp else 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column {
            Text(ui.t(if (background) "游戏加载背景" else "游戏加载动画"), fontSize = 13.sp, lineHeight = 19.sp)
            Text(ui.t(detail), Modifier.padding(top = 4.dp), fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (removed) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                }
            } else {
                LoadingAnimation(ui, if (background) Modifier.size(76.dp, 48.dp) else Modifier.size(48.dp), background)
            }
            if (!removed && info.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET) {
                TextButton(enabled = !busy, onClick = { editSheet = true }) {
                    Text(ui.t("精灵图设置"))
                }
            }
            TextButton(enabled = !busy, onClick = {
                picker.launch(arrayOf("image/gif", "image/webp", "image/png", "image/jpeg", "video/mp4"))
            }) {
                Text(ui.t(if (background) "选择背景文件" else "选择动图"))
            }
            if (!background && !removed) {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    ui.run {
                        try {
                            withContext(Dispatchers.IO) { LoadingArtwork.clear(context, false) }
                            ui.request("settings.save", params("preferences" to params("loadingAnimationEnabled" to false)))
                            updated()
                            ui.notify("已移除游戏加载动画")
                        } finally { busy = false }
                    }
                }) { Text(ui.t("移除动画")) }
            }
            if (custom || removed) TextButton(enabled = !busy, onClick = {
                busy = true
                ui.run {
                    try {
                        val cleared = withContext(Dispatchers.IO) { LoadingArtwork.clear(context, background) }
                        if (!cleared) {
                            ui.notify(ui.t(if (background) "无法恢复主题背景" else "无法恢复默认动画"))
                        } else {
                            if (!background && removed) {
                                ui.request("settings.save", params("preferences" to params("loadingAnimationEnabled" to true)))
                            }
                            updated()
                            if (!background) ui.notify("已恢复默认动画")
                        }
                    } finally { busy = false }
                }
            }) { Text(ui.t(if (background) "恢复主题背景" else "恢复默认动画")) }
        }
    }
    if (background && info.kind == LoadingArtwork.ArtworkKind.VIDEO) {
        SettingToggle(ui, "loadingBackgroundVideoAudio", "播放加载背景视频音频", false)
    }
    if (editSheet && info.kind == LoadingArtwork.ArtworkKind.STATIC_OR_SPRITESHEET) {
        SpritesheetSettingsDialog(
            ui = ui,
            background = background,
            info = info,
            version = version,
            onDismiss = { editSheet = false },
            onSaved = {
                updated()
                editSheet = false
            },
        )
    }
}

@Composable
private fun SpritesheetSettingsDialog(
    ui: LauncherUi,
    background: Boolean,
    info: LoadingArtwork.ArtworkInfo,
    version: Int,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    var draft by remember(info) { mutableStateOf(info.spec) }
    var previewBitmap by remember(version, background) { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(version, background) {
        previewBitmap = withContext(Dispatchers.IO) { LoadingArtwork.decodePreviewBitmap(context, background) }
    }

    fun updateGrid(nextCols: Int, nextRows: Int) {
        val oldMax = draft.columns * draft.rows
        val cols = nextCols.coerceIn(1, SpritesheetSpec.MAX_GRID)
        val rows = nextRows.coerceIn(1, SpritesheetSpec.MAX_GRID)
        val newMax = cols * rows
        val nextFrames = if (draft.frameCount == oldMax || draft.frameCount > newMax) newMax else draft.frameCount
        val candidate = draft.copy(
            columns = cols,
            rows = rows,
            frameCount = nextFrames.coerceIn(1, newMax),
            autoDetected = false,
        )
        val smallFrame = maxOf(candidate.frameWidth(info.imageWidth), candidate.frameHeight(info.imageHeight)) <= SpritesheetSpec.CRISP_MAX_SIDE
        draft = if (oldMax == 1 && newMax > 1) candidate.copy(crispPixels = smallFrame) else candidate
    }

    val frameW = draft.frameWidth(info.imageWidth)
    val frameH = draft.frameHeight(info.imageHeight)
    val maxFrames = draft.columns * draft.rows

    LauncherAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ui.t("精灵图设置")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(if (background) 96.dp else 72.dp, 72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize().padding(4.dp),
                                factory = { ctx ->
                                    ImageView(ctx).apply {
                                        LoadingArtwork.bindSpritesheetView(this, bmp, draft, animate = true, cover = background)
                                    }
                                },
                                update = { view ->
                                    LoadingArtwork.bindSpritesheetView(view, bmp, draft, animate = true, cover = background)
                                },
                                onRelease = { view ->
                                    LoadingArtwork.releaseSpritesheetView(view)
                                    view.setImageDrawable(null)
                                },
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${info.imageWidth}×${info.imageHeight} → ${frameW}×${frameH} px",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (draft.isSpritesheet) {
                                "${draft.columns}×${draft.rows} · ${draft.frameCount} ${ui.t("帧")} · ${draft.fps} FPS"
                            } else {
                                ui.t("单帧静态图片")
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (draft.autoDetected && draft.isSpritesheet) {
                            SettingsBadge(ui.t("自动识别"))
                        }
                    }
                }
                SpritesheetStepperRow(
                    label = ui.t("列数"),
                    valueText = draft.columns.toString(),
                    canDec = draft.columns > 1,
                    canInc = draft.columns < SpritesheetSpec.MAX_GRID,
                    onDec = { updateGrid(draft.columns - 1, draft.rows) },
                    onInc = { updateGrid(draft.columns + 1, draft.rows) },
                )
                SpritesheetStepperRow(
                    label = ui.t("行数"),
                    valueText = draft.rows.toString(),
                    canDec = draft.rows > 1,
                    canInc = draft.rows < SpritesheetSpec.MAX_GRID,
                    onDec = { updateGrid(draft.columns, draft.rows - 1) },
                    onInc = { updateGrid(draft.columns, draft.rows + 1) },
                )
                SpritesheetStepperRow(
                    label = ui.t("总帧数"),
                    valueText = "${draft.frameCount} / $maxFrames",
                    canDec = draft.frameCount > 1,
                    canInc = draft.frameCount < maxFrames,
                    onDec = { draft = draft.copy(frameCount = (draft.frameCount - 1).coerceAtLeast(1), autoDetected = false) },
                    onInc = { draft = draft.copy(frameCount = (draft.frameCount + 1).coerceAtMost(maxFrames), autoDetected = false) },
                )
                SpritesheetStepperRow(
                    label = ui.t("帧率 (FPS)"),
                    valueText = "${draft.fps} FPS",
                    canDec = draft.fps > SpritesheetSpec.MIN_FPS,
                    canInc = draft.fps < SpritesheetSpec.MAX_FPS,
                    onDec = { draft = draft.copy(fps = (draft.fps - 1).coerceAtLeast(SpritesheetSpec.MIN_FPS)) },
                    onInc = { draft = draft.copy(fps = (draft.fps + 1).coerceAtMost(SpritesheetSpec.MAX_FPS)) },
                )
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(ui.t("像素清晰缩放"), fontSize = 13.sp)
                        Text(
                            ui.t("关闭平滑插值，保持像素画边缘锐利。"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LauncherSwitch(
                        checked = draft.crispPixels,
                        onCheckedChange = { draft = draft.copy(crispPixels = it) },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy && previewBitmap != null,
                onClick = {
                    val bmp = previewBitmap ?: return@TextButton
                    busy = true
                    ui.run {
                        try {
                            draft = withContext(Dispatchers.Default) { SpritesheetAnalyzer.detect(bmp, background) }
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(ui.t("自动识别")) }
            TextButton(enabled = !busy, onClick = onDismiss) { Text(ui.t("取消")) }
        },
        confirmButton = {
            LauncherButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    ui.run {
                        try {
                            withContext(Dispatchers.IO) { LoadingArtwork.saveSpritesheetSpec(context, background, draft) }
                            onSaved()
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(ui.t("保存")) }
        },
    )
}

@Composable
private fun SpritesheetStepperRow(
    label: String,
    valueText: String,
    canDec: Boolean,
    canInc: Boolean,
    onDec: () -> Unit,
    onInc: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp)
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clickable(enabled = canDec, onClick = onDec)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .alpha(if (canDec) 1f else 0.35f),
                ) { Text("−", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                Text(
                    valueText,
                    Modifier.widthIn(min = 56.dp).padding(horizontal = 6.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Box(
                    Modifier
                        .clickable(enabled = canInc, onClick = onInc)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .alpha(if (canInc) 1f else 0.35f),
                ) { Text("+", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun LoadingCustomizationSettings(ui: LauncherUi) {
    val context = LocalContext.current
    val p = ui.preferences
    var audioBusy by remember { mutableStateOf(false) }
    var previewPlayer by remember { mutableStateOf<LoadingMusicPlayer?>(null) }
    val hasCustomAudio = remember(ui.loadingAudioVersion) { LoadingAudio.custom(context).isFile }
    val hasBgVideoAudio = remember(ui.loadingBackgroundVersion, p) {
        p.optBoolean("loadingBackgroundVideoAudio", false) && LoadingArtwork.isCustomVideo(context, background = true)
    }

    DisposableEffect(Unit) {
        onDispose {
            previewPlayer?.releaseNow()
            previewPlayer = null
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            previewPlayer?.releaseNow()
            previewPlayer = null
            audioBusy = true
            ui.run {
                try {
                    withContext(Dispatchers.IO) { LoadingAudio.import(context, uri) }
                    ui.loadingAudioVersion++
                    ui.notify(ui.t("已保存自定义加载音乐"))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: LoadingAudio.InvalidFile) {
                    ui.notify(ui.t(error.messageKey))
                } catch (_: Exception) {
                    ui.notify(ui.t("加载音乐保存失败"))
                } finally {
                    audioBusy = false
                }
            }
        }
    }

    val orbitStyle = p.optString("loadingOrbitStyle", "classic")
    val orbitSpeed = p.optString("loadingOrbitSpeed", "normal")
    val orbitIcons = p.optInt("loadingOrbitIcons", 8).coerceIn(4, 12)
    val savedOrbitScale = p.optInt("loadingOrbitScale", 100).coerceIn(75, 135)
    var dragOrbitScale by remember(savedOrbitScale) { mutableStateOf<Int?>(null) }
    val effectiveOrbitScale = dragOrbitScale ?: savedOrbitScale

    val savedArtworkScale = p.optInt("loadingArtworkScale", 100).coerceIn(50, 160)
    var dragArtworkScale by remember(savedArtworkScale) { mutableStateOf<Int?>(null) }
    val effectiveArtworkScale = dragArtworkScale ?: savedArtworkScale

    val savedMusicVol = p.optInt("loadingMusicVolume", 75).coerceIn(0, 100)
    var dragMusicVol by remember(savedMusicVol) { mutableStateOf<Int?>(null) }
    val effectiveMusicVol = dragMusicVol ?: savedMusicVol

    SettingsHeading(ui.t("加载界面自定义"))

    // Custom loading background music (MP3 / MP4 / OGG / M4A / WAV)
    SettingsRow(ui, "加载背景音乐", "自定义 MP3 / MP4 / OGG / M4A / WAV 音频，在启动与重载模组时循环播放。") {
        TextButton(
            enabled = !audioBusy,
            onClick = { audioPicker.launch(arrayOf("audio/*", "video/mp4")) },
        ) {
            Text(ui.t("选择音乐/MP4"))
        }
        if (hasCustomAudio) {
            TextButton(
                enabled = !audioBusy,
                onClick = {
                    val active = previewPlayer
                    if (active != null) {
                        active.releaseNow()
                        previewPlayer = null
                    } else {
                        previewPlayer = LoadingMusicPlayer(context, effectiveMusicVol / 100f)
                    }
                },
            ) {
                Text(ui.t(if (previewPlayer != null) "停止试听" else "试听"))
            }
            TextButton(
                enabled = !audioBusy,
                onClick = {
                    previewPlayer?.releaseNow()
                    previewPlayer = null
                    if (LoadingAudio.custom(context).delete()) ui.loadingAudioVersion++
                    else ui.notify(ui.t("无法清除加载音乐"))
                },
            ) {
                Text(ui.t("清除音乐"))
            }
        }
    }

    if (hasCustomAudio || hasBgVideoAudio) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(ui.t("加载音乐音量"), fontSize = 13.sp)
                Text("$effectiveMusicVol%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = effectiveMusicVol.toFloat(),
                onValueChange = {
                    val v = it.roundToInt().coerceIn(0, 100)
                    dragMusicVol = v
                    previewPlayer?.setVolume(v / 100f)
                },
                onValueChangeFinished = {
                    dragMusicVol?.let { ui.save("loadingMusicVolume", it) }
                    dragMusicVol = null
                },
                valueRange = 0f..100f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    SettingToggle(ui, "loadingMuteGameMusic", "加载时静音 tML 原生音乐", true)

    if (p.optBoolean("loadingAnimationEnabled", true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(ui.t("加载动画大小"), fontSize = 13.sp)
                Text("$effectiveArtworkScale%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = effectiveArtworkScale.toFloat(),
                onValueChange = { dragArtworkScale = it.roundToInt().coerceIn(50, 160) },
                onValueChangeFinished = {
                    dragArtworkScale?.let { ui.save("loadingArtworkScale", it) }
                    dragArtworkScale = null
                },
                valueRange = 50f..160f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Choice(
        ui,
        "模组图标环绕样式",
        orbitStyle,
        mapOf(
            "classic" to "经典环绕",
            "ophanim2" to "3D 圣轮 (双环)",
            "ophanim3" to "3D 圣轮 (三环)",
            "off" to "不显示",
        ),
    ) { ui.save("loadingOrbitStyle", it) }

    if (orbitStyle != "off") {
        Choice(
            ui,
            "环绕旋转速度",
            orbitSpeed,
            mapOf("slow" to "舒缓", "normal" to "标准", "fast" to "疾速"),
        ) { ui.save("loadingOrbitSpeed", it) }

        Choice(
            ui,
            "环绕模组数量",
            orbitIcons.toString(),
            mapOf("4" to "4", "6" to "6", "8" to "8", "10" to "10", "12" to "12"),
        ) { ui.save("loadingOrbitIcons", it.toIntOrNull() ?: 8) }

        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(ui.t("环绕轨道大小"), fontSize = 13.sp)
                Text("$effectiveOrbitScale%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = effectiveOrbitScale.toFloat(),
                onValueChange = { dragOrbitScale = it.roundToInt().coerceIn(75, 135) },
                onValueChangeFinished = {
                    dragOrbitScale?.let { ui.save("loadingOrbitScale", it) }
                    dragOrbitScale = null
                },
                valueRange = 75f..135f,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SettingToggle(ui, "loadingRingGlow", "轨道光效与星点", true)
    }

    SettingToggle(ui, "loadingShowStages", "五段式加载进度条", true)
    SettingToggle(ui, "loadingShowTimer", "显示加载计时器", true)
    LoadingBarColorSettings(ui)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoadingBarColorSettings(ui: LauncherUi) {
    val p = ui.preferences
    val startHex = p.optString("loadingBarColor", "")
    val endHex = p.optString("loadingBarColorEnd", "")
    var pickerOpen by remember { mutableStateOf(false) }

    val presets = listOf(
        Triple("主题默认", "", ""),
        Triple("樱粉", "#ff8ec7", "#60d5ff"),
        Triple("深海蓝", "#3b82f6", "#22d3ee"),
        Triple("翡翠绿", "#10b981", "#a3e635"),
        Triple("耀阳金", "#f59e0b", "#fde047"),
        Triple("绯红", "#ef4444", "#fb923c"),
        Triple("星紫", "#8b5cf6", "#ec4899"),
    )

    val previewColors = run {
        val c1 = LoadingUiConfig.parseHexColorOrNull(startHex)
        val c2 = LoadingUiConfig.parseHexColorOrNull(endHex) ?: c1?.let { androidx.compose.ui.graphics.lerp(it, Color.White, 0.30f) }
        if (c1 != null && c2 != null) listOf(c1, c2)
        else listOf(Color(0xFFFF8EC7), Color(0xFFA78BFA), Color(0xFF60D5FF))
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ui.t("加载进度条颜色"), fontSize = 13.sp)
                Text(
                    if (startHex.isEmpty()) ui.t("当前跟随主题默认渐变") else "$startHex → ${endHex.ifEmpty { ui.t("自动高光") }}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                Modifier
                    .width(72.dp)
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.horizontalGradient(previewColors))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(999.dp)),
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { (label, sHex, eHex) ->
                val selected = startHex.equals(sHex, ignoreCase = true) && endHex.equals(eHex, ignoreCase = true)
                val dotColor = LoadingUiConfig.parseHexColorOrNull(sHex) ?: MaterialTheme.colorScheme.primary
                LauncherButton(
                    selected = selected,
                    onClick = {
                        ui.run {
                            ui.request(
                                "settings.save",
                                params("preferences" to params("loadingBarColor" to sHex, "loadingBarColorEnd" to eHex)),
                            )
                        }
                    },
                ) {
                    if (sHex.isNotEmpty()) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                    }
                    Text(ui.t(label), fontSize = 12.sp)
                }
            }
            LauncherButton(onClick = { pickerOpen = true }) {
                Text(ui.t("自定义 RGB"), fontSize = 12.sp)
            }
        }
    }

    if (pickerOpen) {
        LoadingBarColorDialog(
            ui = ui,
            initialStartHex = startHex.ifEmpty { "#ff8ec7" },
            initialEndHex = endHex.ifEmpty { "#60d5ff" },
            onDismiss = { pickerOpen = false },
            onConfirm = { sHex, eHex ->
                pickerOpen = false
                ui.run {
                    ui.request(
                        "settings.save",
                        params("preferences" to params("loadingBarColor" to sHex, "loadingBarColorEnd" to eHex)),
                    )
                }
            },
        )
    }
}

@Composable
private fun LoadingBarColorDialog(
    ui: LauncherUi,
    initialStartHex: String,
    initialEndHex: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    fun hexToRgb(hex: String, fallback: Int): Int =
        hex.removePrefix("#").toIntOrNull(16)?.and(0xFFFFFF) ?: fallback

    var editingEnd by remember { mutableStateOf(false) }
    var startRgb by rememberSaveable { mutableIntStateOf(hexToRgb(initialStartHex, 0xFF8EC7)) }
    var endRgb by rememberSaveable { mutableIntStateOf(hexToRgb(initialEndHex, 0x60D5FF)) }
    val activeRgb = if (editingEnd) endRgb else startRgb
    val startHex = "#%06x".format(startRgb)
    val endHex = "#%06x".format(endRgb)

    LauncherAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ui.t("自定义进度条渐变色")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFF000000.toInt() or startRgb),
                                    Color(0xFF000000.toInt() or endRgb),
                                )
                            )
                        )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LauncherButton(selected = !editingEnd, onClick = { editingEnd = false }, modifier = Modifier.weight(1f)) {
                        Text("${ui.t("起点")} $startHex", fontSize = 12.sp)
                    }
                    LauncherButton(selected = editingEnd, onClick = { editingEnd = true }, modifier = Modifier.weight(1f)) {
                        Text("${ui.t("终点")} $endHex", fontSize = 12.sp)
                    }
                }
                listOf("R", "G", "B").forEachIndexed { index, label ->
                    val shift = 16 - index * 8
                    val channel = (activeRgb shr shift) and 255
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(label, fontSize = 12.sp, modifier = Modifier.width(16.dp))
                        Slider(
                            value = channel.toFloat(),
                            onValueChange = { v ->
                                val next = (activeRgb and (255 shl shift).inv()) or (v.roundToInt().coerceIn(0, 255) shl shift)
                                if (editingEnd) endRgb = next else startRgb = next
                            },
                            valueRange = 0f..255f,
                            modifier = Modifier.weight(1f),
                        )
                        Text("$channel", fontSize = 11.sp, modifier = Modifier.width(28.dp))
                    }
                }
            }
        },
        dismissButton = { LauncherButton(onClick = onDismiss) { Text(ui.t("取消")) } },
        confirmButton = { LauncherButton(onClick = { onConfirm(startHex, endHex) }) { Text(ui.t("确定")) } },
    )
}

@Composable
private fun ThemeModeRow(ui: LauncherUi) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val options = listOf("light" to "浅色","dark" to "深色","system" to "跟随系统")
    val compact = maxWidth <= 480.dp
    val button: @Composable (Pair<String,String>,Modifier) -> Unit = { (id,label),modifier ->
        LauncherButton(onClick = { ui.save("theme",id) },selected = id == ui.preferences.optString("theme","system"),modifier = modifier) {
            when (id) {
                "system" -> Icon(androidx.compose.ui.res.painterResource(app.com.tmlpocket.R.drawable.launcher_settings),null,Modifier.size(13.dp))
                "light" -> Text("☼",fontSize = 14.sp)
                else -> Text("☾",fontSize = 15.sp)
            }
            Text(ui.t(label),fontSize = 12.sp)
        }
    }
    if (compact) Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp,vertical = 12.dp),verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(ui.t("主题模式"),fontSize = 13.sp)
        Text(ui.t("选择浅色、深色或跟随系统。"),Modifier.padding(bottom = 12.dp),fontSize = 11.sp,color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            button(options[0],Modifier.weight(1f))
            button(options[1],Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            button(options[2],Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
        }
    } else SettingsRow(ui,"主题模式","选择浅色、深色或跟随系统。") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { button(it,Modifier) } }
    }
}

private fun formatMiB(mib: Int): String =
    if (mib >= 1024) String.format(Locale.ROOT, "%.1f GB", mib / 1024.0) else "$mib MB"

private data class RamRecommendation(
    val memoryMode: String,
    val heapLimitMiB: Int,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoryAllocationBlock(
    ui: LauncherUi,
    is64Bit: Boolean,
    totalRamMiB: Int,
    initialAvailRamMiB: Int,
    autoHeapMiB: Int,
    safeMaxHeapMiB: Int,
    savedHeapMiB: Int,
) {
    if (!is64Bit) {
        SettingsRow(ui, ".NET 堆内存上限") {
            SettingsBadge(ui.t("仅 64 位支持"))
        }
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var liveTotalMiB by remember(totalRamMiB) { mutableStateOf(totalRamMiB.coerceAtLeast(1024)) }
    var liveAvailMiB by remember(initialAvailRamMiB) { mutableStateOf(initialAvailRamMiB.coerceAtLeast(0)) }
    LaunchedEffect(context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val am = context.getSystemService(ActivityManager::class.java) ?: return@repeatOnLifecycle
            val info = ActivityManager.MemoryInfo()
            val mib = 1024L * 1024L
            while (true) {
                val sample = withContext(Dispatchers.IO) {
                    runCatching {
                        am.getMemoryInfo(info)
                        val t = (info.totalMem / mib).toInt()
                        if (t > 0) t to (info.availMem / mib).toInt().coerceIn(0, t) else null
                    }.getOrNull()
                }
                if (sample != null) {
                    liveTotalMiB = sample.first
                    liveAvailMiB = sample.second
                }
                delay(2000L)
            }
        }
    }

    val sliderMin = LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB
    val sliderMax = safeMaxHeapMiB.coerceAtLeast(sliderMin)
    val liveAutoMiB = GameRuntime.autoManagedHeapLimitMiB(
        liveTotalMiB.toLong() * 1024L * 1024L,
        liveAvailMiB.toLong() * 1024L * 1024L,
    )
    val defaultMiB = (if (liveAutoMiB > 0) liveAutoMiB else autoHeapMiB).coerceIn(sliderMin, sliderMax)
    val quickPresets = remember(sliderMin, sliderMax) {
        (1..12).map { it * 1024 }.filter { it in sliderMin..sliderMax }
    }
    var dragMiB by remember { mutableStateOf<Int?>(null) }
    var pendingMiB by remember { mutableStateOf<Int?>(null) }
    var showNumberDialog by rememberSaveable { mutableStateOf(false) }
    var inputText by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(savedHeapMiB) {
        if (pendingMiB == savedHeapMiB) pendingMiB = null
    }
    LaunchedEffect(pendingMiB) {
        if (pendingMiB != null) {
            delay(1500L)
            pendingMiB = null
        }
    }

    val displayedSaved = pendingMiB ?: savedHeapMiB
    val isAuto = displayedSaved <= 0 && dragMiB == null
    val effectiveMiB = (dragMiB ?: if (displayedSaved > 0) displayedSaved else defaultMiB).coerceIn(sliderMin, sliderMax)
    val liveUsedMiB = (liveTotalMiB - liveAvailMiB).coerceAtLeast(0)
    val usedPct = (liveUsedMiB.toFloat() / liveTotalMiB.coerceAtLeast(1)).coerceIn(0f, 1f)
    val allocPct = (effectiveMiB.toFloat() / liveTotalMiB.coerceAtLeast(1)).coerceIn(0f, (1f - usedPct).coerceAtLeast(0f))
    val restPct = (1f - usedPct - allocPct).coerceAtLeast(0f)
    val overAvailable = liveAvailMiB > 0 && effectiveMiB > liveAvailMiB
    val highWarning = !isAuto && liveTotalMiB > 0 && effectiveMiB > (liveTotalMiB * 65) / 100

    fun persist(nextMiB: Int) {
        val clean = if (nextMiB <= 0) 0 else nextMiB.coerceIn(sliderMin, sliderMax)
        dragMiB = null
        pendingMiB = if (clean == savedHeapMiB) null else clean
        ui.save("managedHeapLimitMiB", clean)
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth <= 480.dp
        val stackControls = maxWidth < 340.dp
        val padH = if (narrow) 18.dp else 22.dp
        Column(
            Modifier.fillMaxWidth().padding(horizontal = padH, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(ui.t(".NET 堆内存上限"), fontSize = 13.sp, lineHeight = 19.sp)
                Text(
                    ui.t("调整 tModLoader 的 .NET 托管堆上限。原生纹理与 GPU 显存另行占用，游戏内总 RAM 会高于此值。下次启动生效。"),
                    Modifier.padding(top = 4.dp),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val stepperPill: @Composable () -> Unit = {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .clickable {
                                    inputText = effectiveMiB.toString()
                                    showNumberDialog = true
                                }
                                .padding(start = 12.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
                        ) {
                            Text(
                                "${effectiveMiB}MB",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                        Box(
                            Modifier
                                .width(1.dp)
                                .height(18.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        val canDec = effectiveMiB > sliderMin
                        Box(
                            Modifier
                                .clickable(enabled = canDec) { persist(effectiveMiB - 1) }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                                .alpha(if (canDec) 1f else 0.35f),
                        ) {
                            Text("◀", fontSize = 11.sp)
                        }
                        Box(
                            Modifier
                                .width(1.dp)
                                .height(18.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        val canInc = effectiveMiB < sliderMax
                        Box(
                            Modifier
                                .clickable(enabled = canInc) { persist(effectiveMiB + 1) }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                                .alpha(if (canInc) 1f else 0.35f),
                        ) {
                            Text("▶", fontSize = 11.sp)
                        }
                    }
                }
            }

            if (sliderMax > sliderMin) {
                if (stackControls) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Slider(
                            value = effectiveMiB.toFloat(),
                            onValueChange = { dragMiB = it.roundToInt().coerceIn(sliderMin, sliderMax) },
                            onValueChangeFinished = { dragMiB?.let { persist(it) } },
                            valueRange = sliderMin.toFloat()..sliderMax.toFloat(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { stepperPill() }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Slider(
                            value = effectiveMiB.toFloat(),
                            onValueChange = { dragMiB = it.roundToInt().coerceIn(sliderMin, sliderMax) },
                            onValueChangeFinished = { dragMiB?.let { persist(it) } },
                            valueRange = sliderMin.toFloat()..sliderMax.toFloat(),
                            modifier = Modifier.weight(1f),
                        )
                        stepperPill()
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { stepperPill() }
            }

            val barShape = RoundedCornerShape(6.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .clip(barShape)
                    .background(Color(0xFF232830))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), barShape),
            ) {
                Row(Modifier.fillMaxSize()) {
                    if (usedPct > 0.0001f) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .weight(usedPct)
                                .background(Color(0xFF6B7280).copy(alpha = 0.85f)),
                        )
                    }
                    if (allocPct > 0.0001f) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .weight(allocPct)
                                .background(
                                    if (overAvailable) Color(0xFFD97706)
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                ),
                        )
                    }
                    if (restPct > 0.0001f) {
                        Spacer(Modifier.weight(restPct))
                    }
                }
                val barTextStyle = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF8FAFC),
                    shadow = Shadow(color = Color(0x99000000), offset = Offset(0f, 1f), blurRadius = 2f),
                )
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${ui.t("已用")}: ${liveUsedMiB}MB / ${liveTotalMiB}MB",
                        Modifier.weight(1f),
                        style = barTextStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${ui.t("已分配")}: ${effectiveMiB}MB",
                        style = barTextStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (quickPresets.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (mib in quickPresets) {
                        LauncherButton(
                            onClick = { persist(mib) },
                            selected = effectiveMiB == mib,
                        ) { Text("${mib / 1024} GB", fontSize = 11.sp) }
                    }
                }
            }

            if (overAvailable) {
                Text(
                    ui.t("当前分配已超过设备可用内存，过高设置可能导致系统强制结束游戏进程。"),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFF59E0B),
                )
            } else if (highWarning) {
                Text(
                    ui.t("高于 65% 设备内存可能导致 Android 在无崩溃日志的情况下直接终止游戏。"),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (showNumberDialog) {
        fun confirmInput() {
            val parsed = inputText.trim().toIntOrNull()
            if (parsed != null && parsed > 0) {
                persist(parsed.coerceIn(sliderMin, sliderMax))
            }
            showNumberDialog = false
        }
        LauncherAlertDialog(
            onDismissRequest = { showNumberDialog = false },
            title = { Text(ui.t(".NET 堆内存上限")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { raw -> inputText = raw.filter(Char::isDigit).take(5) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        suffix = { Text("MB") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirmInput() }),
                    )
                    Text(
                        "${sliderMin}MB – ${sliderMax}MB (${ui.t("默认")}: ${defaultMiB}MB)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (quickPresets.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (mib in quickPresets) {
                                LauncherButton(
                                    onClick = { inputText = mib.toString() },
                                    selected = inputText.toIntOrNull() == mib,
                                ) { Text("${mib / 1024} GB", fontSize = 11.sp) }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                SettingAction(ui, "取消") { showNumberDialog = false }
            },
            confirmButton = {
                LauncherButton(
                    onClick = { confirmInput() },
                    highlighted = true,
                ) { Text(ui.t("确认")) }
            },
        )
    }
}

private fun recommendRamSettings(
    totalRamMiB: Int,
    autoHeapMiB: Int,
    safeMaxHeapMiB: Int,
    is64Bit: Boolean,
    enabledMods: Int,
    heavyModCount: Int,
): RamRecommendation {
    val memoryMode = when {
        !is64Bit || (totalRamMiB in 1..4608) ->
            if (heavyModCount > 0 || enabledMods >= 8) "aggressive" else "balanced"
        totalRamMiB in 4609..6656 -> when {
            heavyModCount >= 3 || enabledMods >= 20 -> "aggressive"
            heavyModCount >= 2 || enabledMods >= 12 -> "balanced"
            else -> "default"
        }
        else -> if (enabledMods >= 40) "balanced" else "default"
    }
    val heapLimitMiB = if (is64Bit && totalRamMiB > 6656 && (heavyModCount >= 3 || enabledMods >= 25)) {
        val target = (((totalRamMiB * 65L) / 100L) / 1024L * 1024L).toInt()
            .coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxHeapMiB)
        if (target > autoHeapMiB) target else 0
    } else 0
    return RamRecommendation(memoryMode, heapLimitMiB)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuntimeSettings(ui: LauncherUi) {
    val context = LocalContext.current
    val p = ui.preferences
    val supported = ui.state.optJSONArray("dotnetRuntimes") ?: JSONArray()
    val deviceInfo = ui.state.optJSONObject("deviceInfo")
    val model = deviceInfo?.optString("model").orEmpty().ifBlank { "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim() }
    val soc = deviceInfo?.optString("soc").orEmpty()
    val gpu = deviceInfo?.optString("gpu").orEmpty()
    val cpuCores = deviceInfo?.optInt("cpuCores", Runtime.getRuntime().availableProcessors()) ?: Runtime.getRuntime().availableProcessors()
    val androidVersion = deviceInfo?.optString("androidVersion").orEmpty().ifBlank { android.os.Build.VERSION.RELEASE.orEmpty() }
    val is64Bit = deviceInfo?.optBoolean("is64Bit", android.os.Process.is64Bit()) ?: android.os.Process.is64Bit()
    val totalRamMiB = deviceInfo?.optInt("totalRamMiB", ui.state.optInt("deviceTotalRamMiB", 0)) ?: ui.state.optInt("deviceTotalRamMiB", 0)
    val availRamMiB = deviceInfo?.optInt("availableRamMiB", 0) ?: 0
    val autoHeapMiB = deviceInfo?.optInt("autoHeapLimitMiB", 0) ?: 0
    val safeMaxHeapMiB = (deviceInfo?.optInt("safeMaxHeapLimitMiB", LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB)
        ?: LauncherSettings.MAX_MANAGED_HEAP_LIMIT_MIB).coerceAtLeast(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB)
    val enabledMods = ui.state.optJSONArray("mods").objects().filter { it.optBoolean("enabled") && !it.optBoolean("builtin") }
    val detectedHeavyMods = enabledMods.filter { it.optString("id").lowercase(Locale.ROOT) in heavyMods }
    val heavyNames = detectedHeavyMods.take(3).map { it.optString("title").ifBlank { it.optString("id") } }
    val ramRec = recommendRamSettings(totalRamMiB, autoHeapMiB, safeMaxHeapMiB, is64Bit, enabledMods.size, detectedHeavyMods.size)
    val currentMemoryMode = p.optString("managedMemoryMode", "default")
    val savedHeapMiB = p.optInt("managedHeapLimitMiB", 0)
        .let { if (it == 0) 0 else it.coerceIn(LauncherSettings.MIN_MANAGED_HEAP_LIMIT_MIB, safeMaxHeapMiB) }
    val ramMatchesRec = currentMemoryMode == ramRec.memoryMode && (!is64Bit || savedHeapMiB == ramRec.heapLimitMiB)
    val memoryModeLabels = mapOf("default" to "跟随性能模式", "balanced" to "均衡", "aggressive" to "更省内存")
    val archLabel = if (is64Bit) "64-bit" else "32-bit"
    val deviceLine = buildString {
        append(model)
        if (androidVersion.isNotEmpty()) append(" · Android $androidVersion ($archLabel)") else append(" ($archLabel)")
        if (soc.isNotEmpty()) append(" · $soc (${cpuCores}C)") else append(" · ${cpuCores}C")
        if (gpu.isNotEmpty()) append(" · $gpu")
    }
    val ramLine = if (totalRamMiB > 0) {
        ui.t("内存 {total}（可用 {avail}）")
            .replace("{total}", formatMiB(totalRamMiB))
            .replace("{avail}", formatMiB(availRamMiB))
    } else ""
    val modsLine = if (detectedHeavyMods.isNotEmpty()) {
        ui.t("已启用 {count} 个模组（含 {heavy} 个大型模组：{names}）")
            .replace("{count}", enabledMods.size.toString())
            .replace("{heavy}", detectedHeavyMods.size.toString())
            .replace("{names}", heavyNames.joinToString("、"))
    } else {
        ui.t("已启用 {count} 个模组").replace("{count}", enabledMods.size.toString())
    }
    val deviceSummary = listOf(deviceLine, ramLine, modsLine).filter(String::isNotEmpty).joinToString("\n")
    val recHeapText = if (ramRec.heapLimitMiB > 0) formatMiB(ramRec.heapLimitMiB) else ui.t("自动（推荐）")
    val recDetail = ui.t("建议：回收={gc} · 堆上限={heap}")
        .replace("{gc}", ui.t(memoryModeLabels[ramRec.memoryMode] ?: ramRec.memoryMode))
        .replace("{heap}", recHeapText)
    var editArgs by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("unknown") }
    LaunchedEffect(ui.state) { status = runCatching { ui.request("system.childProcessLimit").toString() }.getOrDefault("unknown") }
    PerformanceSettings(ui)
    Spacer(Modifier.height(12.dp))
    EngineEffectsSettings(ui)
    Spacer(Modifier.height(12.dp))
    SettingsPanel {
        SettingsHeading(ui.t("游戏与运行"))
        Text(ui.t(MEMORY_GUIDE), Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingsRow(ui, "设备与内存信息", deviceSummary) {
            LauncherButton(onClick = {
                val mobilePerfOn = ui.state.optJSONArray("patches").objects()
                    .any { it.optString("id") == "mobile-perf" && it.optBoolean("enabled") }
                val recTier = deviceInfo?.optString("recommendedEngineTier").orEmpty().ifBlank { "mid" }
                val effectsTier = ui.state.optJSONObject("engineEffects")?.optString("tier").orEmpty().ifBlank { recTier }
                val resText = when {
                    p.optBoolean("customResolutionEnabled") ->
                        "${p.optInt("customResolutionWidth")}x${p.optInt("customResolutionHeight")}"
                    p.optBoolean("fixed1080p") -> "2400x1080"
                    else -> "${p.optInt("renderResolutionPercent", 100)}%"
                }
                val fpsCap = p.optInt("gameFrameRateCap", 60)
                val fpsCapText = if (fpsCap == 0) "unlimited" else "${fpsCap} FPS"
                val rendererName = p.optString("rendererPlugin", "native")
                val driverId = p.optString("vulkanDriver", "system")
                val driverName = ui.state.optJSONArray("customVulkanDrivers").objects().find { it.optString("id") == driverId }?.optString("name") ?: driverId
                val vkDriverSuffix = if (rendererName == "vulkan") " ($driverName)" else ""
                val report = buildString {
                    appendLine("Device: $deviceLine")
                    if (totalRamMiB > 0) appendLine("RAM: ${formatMiB(totalRamMiB)} total (${formatMiB(availRamMiB)} free)")
                    appendLine("Profile: ${p.optString("performanceProfile", "balanced")} | FPS Cap: $fpsCapText | ADPF: ${if (p.optBoolean("adpfEnabled", true)) "on" else "off"} | Swappy: ${if (p.optBoolean("swappyEnabled", true)) "on" else "off"} | FastLoad: ${if (p.optBoolean("modLoadFastPath", true)) "on" else "off"}")
                    appendLine("Renderer: $rendererName$vkDriverSuffix [sdl3] | Res: $resText | ASTC: ${if (p.optBoolean("textureMemorySaving", false)) "on" else "off"} | HighHz: ${if (p.optBoolean("highRefreshRate", true)) "on" else "off"}")
                    appendLine("Game Effects: ${if (mobilePerfOn) "on ($effectsTier)" else "off"} (recommended: $recTier)")
                    appendLine("GC mode: $currentMemoryMode | Heap limit: ${if (savedHeapMiB > 0) "${savedHeapMiB} MiB" else "auto (${autoHeapMiB} MiB)"}")
                    appendLine("Mods: ${enabledMods.size} enabled" + if (heavyNames.isNotEmpty()) " (heavy: ${heavyNames.joinToString(", ")})" else "")
                }.trim()
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("device-specs", report))
                ui.notify("已复制设备信息")
            }) { Text(ui.t("复制配置")) }
        }
        SettingsRow(ui, "内存建议配置", recDetail) {
            if (ramMatchesRec) {
                SettingsBadge(ui.t("已是建议配置"))
            } else {
                LauncherButton(onClick = {
                    val patch = params("managedMemoryMode" to ramRec.memoryMode)
                    if (is64Bit) patch.put("managedHeapLimitMiB", ramRec.heapLimitMiB)
                    ui.run {
                        ui.request("settings.save", params("preferences" to patch))
                        ui.notify("已应用建议内存配置")
                    }
                }, highlighted = true) { Text(ui.t("一键应用")) }
            }
        }
        Choice(ui,".NET 内存回收",currentMemoryMode,memoryModeLabels) { ui.save("managedMemoryMode",it) }
        MemoryAllocationBlock(
            ui = ui,
            is64Bit = is64Bit,
            totalRamMiB = totalRamMiB,
            initialAvailRamMiB = availRamMiB,
            autoHeapMiB = autoHeapMiB,
            safeMaxHeapMiB = safeMaxHeapMiB,
            savedHeapMiB = savedHeapMiB,
        )
        val gameCores = p.optString("gameCores", "profile")
        val ids = deviceInfo?.optJSONArray("cpuIds")
        val available = List(ids?.length() ?: 0) { ids!!.getInt(it) }
        val modes = linkedMapOf("profile" to "跟随性能模式", "system" to "系统调度")
        if (available.isNotEmpty()) modes["custom"] = "自定义核心"
        val selection = gameCores.split(',').mapNotNull(String::toIntOrNull).toSet()
        Choice(ui, "游戏主线程核心", if (selection.isEmpty()) gameCores else "custom", modes) {
            ui.save("gameCores", if (it == "custom") available.joinToString(",") else it)
        }
        if (selection.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (id in available) {
                    LauncherButton(highlighted = id in selection, enabled = selection != setOf(id), onClick = {
                        val next = if (id in selection) selection - id else selection + id
                        ui.save("gameCores", next.sorted().joinToString(","))
                    }) { Text("CPU $id") }
                }
            }
        }
        if (p.optInt("gameFrameRateCap", 60) > 0)
            SettingToggle(ui,"steadyCores","限帧稳定时节省 CPU 功耗")
        if (deviceInfo?.optBoolean("kgslAvailable") == true)
            SettingToggle(ui,"gpuHighClock","Adreno GPU 高频（实验）")
        SettingToggle(ui,"adpfEnabled","ADPF 性能提示",true)
        SettingToggle(ui,"swappyEnabled","Swappy 帧步调控制",true)
        SettingToggle(ui,"modLoadFastPath","模组加速加载",true)
        SettingsRow(ui,"启动前校验") { SettingsBadge(ui.t("始终启用")) }
        if (supported.length() == 1) SettingsRow(ui,".NET 运行时") { Text(".NET " + supported.getString(0)) }
        else if (supported.length() > 1) {
            val selected = p.optString("dotnetRuntime", "10")
            val choices = (0 until supported.length()).map(supported::getString).associateWith { ".NET $it" }
            val selectedDownloadOp = if (selected == "11") "runtime.download11" else "runtime.download10"
            val selectedDownloadable = if (selected == "11") ui.state.optBoolean("net11DownloadSupported") else ui.state.optBoolean("net10DownloadSupported")
            val selectedInstalled = if (selected == "11") ui.state.optBoolean("net11Installed") else ui.state.optBoolean("net10Installed")
            Choice(ui, ".NET 运行时", selected, choices, before = {
                if (selectedDownloadable && !selectedInstalled) {
                    val busy = ui.state.optBoolean("busy")
                    LauncherButton(onClick = { ui.startDotnetRuntimeDownload(selected) }, enabled = !busy) {
                        Text(ui.t(if (busy && ui.state.optString("operation") == selectedDownloadOp) "下载中" else "下载运行时"))
                    }
                } else if (selectedInstalled) {
                    SettingsBadge(ui.t("已安装"))
                }
            }) { ui.save("dotnetRuntime", it) }
        }
        SettingsRow(ui,"模组开发环境") {
            if (ui.state.optBoolean("modDevelopmentInstalled")) Text(ui.t("已安装"),style = MaterialTheme.typography.labelMedium)
            else LauncherButton(onClick = { ui.action("modDevelopment.download") },enabled = !ui.state.optBoolean("busy")) { Text(ui.t("下载开发环境")) }
        }
        if (status != "unsupported") SettingsRow(ui,"停止限制子进程",when(status) {
            "unrestricted" -> "已停止限制。"; "restricted" -> "系统仍在限制子进程。"; else -> "请在系统设置中确认开关状态。"
        }) { LauncherButton(onClick = { ui.action("system.developerOptions") }) { Text(ui.t("打开开发者选项")) } }
        if (ui.state.optBoolean("discordPresenceAvailable")) {
            SettingToggle(ui, "discordPresence", "Discord 游戏状态", true)
        }
        SettingsRow(ui,"启动参数") { LauncherButton(onClick = { editArgs = true }) { Text(ui.t("编辑参数")) } }
    }
    if (editArgs) {
        val stored = p.optJSONArray("launchArguments")
        var args by remember { mutableStateOf(stored?.libraryStrings()?.joinToString("\n").orEmpty()) }
        SettingsSheet(ui,"启动参数","每行一个参数，下一次启动生效。数据目录由启动器管理。",{ editArgs=false }) {
            var saving by remember { mutableStateOf(false) }
            OutlinedTextField(args,{ args=it },Modifier.fillMaxWidth(),minLines=4,label={ Text(ui.t("启动参数")) })
            LauncherButton(onClick={
                saving=true
                ui.run {
                    try {
                        ui.request("settings.save",params("preferences" to params("launchArguments" to JSONArray(args.lines().map(String::trim).filter(String::isNotEmpty)))))
                        ui.notify("启动参数已保存。")
                        editArgs=false
                    } finally { saving=false }
                }
            },enabled=!saving,highlighted=true) { Text(ui.t("保存")) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RendererSettings(ui: LauncherUi) {
    val p = ui.preferences
    val rendererOptions = ui.state.optJSONArray("renderers").objects()
    val renderers = rendererOptions.associate { it.getString("identity") to it.getString("displayName") }
        .ifEmpty { mapOf("native" to "系统原生 OpenGL ES 3","vulkan" to "SDL GPU · Vulkan") }
    val renderer = p.optString("rendererPlugin","native").takeIf { it in renderers } ?: "native"
    val isAngle = rendererOptions.any { it.optString("identity") == renderer && it.optString("backend") == "angle" }
    val dxvk = rendererOptions.any { it.optString("identity") == renderer && it.optString("backend") == "dxvk" }
    val engine = Fna3dVersion.find(p.optString("fna3dVersion")) ?: Fna3dVersion.CURRENT
    val supportsAstc = renderer == "native" || isAngle || (renderer == "vulkan" && engine.supportsVulkanAstc)
    val customEnabled = p.optBoolean("customResolutionEnabled")
    val savedCustomW = p.optInt("customResolutionWidth")
        .takeIf { it in LauncherSettings.MIN_CUSTOM_RESOLUTION_WIDTH..LauncherSettings.MAX_CUSTOM_RESOLUTION_WIDTH }
        ?: LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH
    val savedCustomH = p.optInt("customResolutionHeight")
        .takeIf { it in LauncherSettings.MIN_CUSTOM_RESOLUTION_HEIGHT..LauncherSettings.MAX_CUSTOM_RESOLUTION_HEIGHT }
        ?: LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT
    val defaultWidth = LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_WIDTH
    val defaultHeight = LauncherSettings.DEFAULT_CUSTOM_RESOLUTION_HEIGHT
    val resolutionMode = when {
        customEnabled && p.optInt("customResolutionWidth") == defaultWidth &&
            p.optInt("customResolutionHeight") == defaultHeight -> "1600x720"
        customEnabled -> "custom"
        p.optBoolean("fixed1080p") -> "fixed"
        else -> p.optString("renderResolutionPercent", "100")
    }
    var editCustomResolution by rememberSaveable { mutableStateOf(false) }
    var draftWidth by rememberSaveable { mutableStateOf(savedCustomW.toString()) }
    var draftHeight by rememberSaveable { mutableStateOf(savedCustomH.toString()) }
    var managePlugins by rememberSaveable { mutableStateOf(false) }
    val rendererPlugins = ui.state.optJSONArray("rendererPlugins").objects()
    SettingsPanel {
        SettingsHeading(ui.t("游戏渲染"))
        val gpuName = ui.state.optJSONObject("deviceInfo")?.optString("gpu").orEmpty()
        val gpuAdviceKey = remember(gpuName) {
            val g = gpuName.lowercase()
            when {
                "adreno" in g && (Regex("""adreno\D*8\d\d""").containsMatchIn(g)) ->
                    "本机 GPU（{gpu}）推荐使用：SDL GPU Vulkan（系统驱动）或 ANGLE"
                "adreno" in g ->
                    "本机 GPU（{gpu}）推荐使用：ANGLE / SDL GPU Vulkan（可配合 Turnip）"
                "mali" in g || "immortalis" in g ->
                    "本机 GPU（{gpu}）推荐使用：系统原生 OpenGL ES 3（或 SDL GPU Vulkan）"
                "powervr" in g || "xclipse" in g || "maleoon" in g ->
                    "本机 GPU（{gpu}）推荐使用：系统原生 OpenGL ES 3"
                else -> ""
            }
        }
        if (gpuAdviceKey.isNotEmpty()) {
            Text(
                ui.t(gpuAdviceKey).replace("{gpu}", gpuName),
                Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Choice(ui,"渲染模式",renderer,renderers) { ui.save("rendererPlugin",it) }
        if (dxvk) {
            SettingsRow(ui, "FNA3D 渲染引擎版本", "DXVK 仅支持当前版 FNA3D。切换渲染模式后可选择旧版。") {
                SettingsBadge(ui.t("当前版本"))
            }
        } else {
            val versions = Fna3dVersion.entries.associate {
                it.id to if (it == Fna3dVersion.CURRENT) "当前版本" else "v${it.id}"
            }
            Choice(ui, "FNA3D 渲染引擎版本", engine.id, versions) { ui.save("fna3dVersion", it) }
        }
        RendererPluginsRow(ui, rendererPlugins) { managePlugins = true }
        if (renderer == "native" || isAngle) SettingToggle(ui,"glesDiscardTargets","GLES 离屏渲染优化（实验）")
        if (engine == Fna3dVersion.CURRENT && (renderer == "native" || isAngle)) SettingToggle(ui,"shaderLowPrecision","低精度着色器 mediump（实验，省 GPU）")
        if (supportsAstc || isAngle) SettingToggle(ui,"textureMemorySaving","节省纹理内存（实验）")
        if (renderer == "vulkan" || dxvk || isAngle) {
            val compatible = ui.state.optBoolean("customVulkanSupported")
            val drivers = linkedMapOf("system" to "系统驱动（默认）")
            if (compatible) {
                drivers["turnip"] = "Turnip 26.3.1（内置，仅 Adreno）"
                ui.state.optJSONArray("customVulkanDrivers").objects().forEach {
                    drivers[it.getString("id")] = it.getString("name")
                }
            }
            val selectedDriver = p.optString("vulkanDriver", "system").takeIf { it in drivers } ?: "system"
            Choice(ui, "Vulkan 驱动", selectedDriver, drivers) {
                ui.save("vulkanDriver", it)
            }
            if (compatible && selectedDriver != "system")
                SettingToggle(ui, "turnipSysmem", "Turnip 系统内存渲染（实验）")
            if (compatible) {
                SettingsRow(ui, "自定义 Vulkan 驱动") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LibraryImportButton(ui, "vulkan-driver", "导入驱动 ZIP")
                        if (selectedDriver != "system" && selectedDriver != "turnip") {
                            SettingAction(ui, "删除") {
                                ui.run {
                                    ui.request("turnip.delete", params("key" to selectedDriver))
                                    ui.notify("已删除自定义驱动。")
                                }
                            }
                        }
                    }
                }
                SettingsRow(ui, "获取 AdrenoTools 驱动") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingAction(ui, "Mr. Purple") { ui.open("https://github.com/MrPurple666/purple-turnip/releases") }
                        SettingAction(ui, "StevenMXZ") { ui.open("https://github.com/StevenMXZ/Adreno-Tools-Drivers/releases") }
                        SettingAction(ui, "K11MCH1") { ui.open("https://github.com/K11MCH1/AdrenoToolsDrivers/releases") }
                    }
                }
            }
            if (renderer == "vulkan") SettingToggle(ui,"vulkanDiagnostics","Vulkan 性能日志")
        }
        Toggle(ui, "仅诊断下次游戏启动", ui.state.optBoolean("renderDiagnosticsArmed")) {
            ui.action("renderDiagnostics.arm", params("enabled" to it))
        }
        if (ui.state.optBoolean("hasRenderReport")) {
            SettingsRow(ui, "最近一次渲染诊断") {
                LauncherButton(onClick = { ui.action("renderDiagnostics.share") }) { Text(ui.t("导出报告")) }
            }
        }
        MorphingResolutionSlider(
            ui = ui,
            currentPercent = p.optInt("renderResolutionPercent", 100),
            fixed1080p = p.optBoolean("fixed1080p"),
            customEnabled = customEnabled,
            customWidth = savedCustomW,
            customHeight = savedCustomH,
            onSelectPercent = { pct ->
                ui.action("settings.save", params("preferences" to params(
                    "fixed1080p" to false,
                    "customResolutionEnabled" to false,
                    "renderResolutionPercent" to pct,
                )))
            },
            onSelectPreset1600 = {
                ui.action("settings.save", params("preferences" to params(
                    "customResolutionEnabled" to true,
                    "customResolutionWidth" to defaultWidth,
                    "customResolutionHeight" to defaultHeight,
                )))
            },
            onSelectPreset1080p = {
                ui.action("settings.save", params("preferences" to params(
                    "fixed1080p" to true,
                    "customResolutionEnabled" to false,
                )))
            },
            onEditCustom = {
                draftWidth = savedCustomW.toString()
                draftHeight = savedCustomH.toString()
                editCustomResolution = true
            },
        )
        SettingToggle(ui, "decoupledWorldScale", "保持 UI 清晰（仅缩放游戏世界）")
        if (p.optBoolean("decoupledWorldScale")) {
            val uiPercent = p.optInt("uiResolutionPercent", 100)
                .coerceIn(LauncherSettings.MIN_UI_RESOLUTION_PERCENT, LauncherSettings.MAX_UI_RESOLUTION_PERCENT)
            var dragUiPercent by remember { mutableStateOf<Int?>(null) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ui.t("UI 分辨率"), fontSize = 13.sp)
                    Text("${dragUiPercent ?: uiPercent}%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = (dragUiPercent ?: uiPercent).toFloat(),
                    onValueChange = {
                        dragUiPercent = it.roundToInt().coerceIn(
                            LauncherSettings.MIN_UI_RESOLUTION_PERCENT,
                            LauncherSettings.MAX_UI_RESOLUTION_PERCENT,
                        )
                    },
                    onValueChangeFinished = {
                        dragUiPercent?.let { ui.save("uiResolutionPercent", it) }
                        dragUiPercent = null
                    },
                    valueRange = LauncherSettings.MIN_UI_RESOLUTION_PERCENT.toFloat()..LauncherSettings.MAX_UI_RESOLUTION_PERCENT.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    ui.t("菜单、聊天和 HUD 的内部渲染分辨率。100% = 原生清晰，降低可节省 GPU，但也会拉远镜头，世界看起来更小。世界分辨率仍使用上方的设置。"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SettingToggle(ui, "dynamicResolutionScale", "动态分辨率缩放 DRS（实验，仅缩放世界）")
        val supportsCas = engine == Fna3dVersion.CURRENT && (renderer == "native" || renderer == "vulkan" || isAngle)
        val upscaleOptions = linkedMapOf(
            "smooth" to "平滑（柔和）",
            "crisp" to "锐利像素（点采样）",
        ).apply {
            if (supportsCas) put("cas", "CAS 锐化（清晰边缘）")
        }
        val activeUpscale = p.optString("worldUpscaleFilter", "smooth").ifBlank { "smooth" }
            .let { if (it in upscaleOptions) it else "smooth" }
        Choice(
            ui,
            "画面放大滤镜",
            activeUpscale,
            upscaleOptions,
        ) {
            ui.save("worldUpscaleFilter", it)
        }
        Choice(ui, "游戏帧率上限", p.optString("gameFrameRateCap", "60"),
            linkedMapOf("60" to "60 FPS", "120" to "120 FPS", "0" to "无限制")) {
            ui.save("gameFrameRateCap", it.toInt())
        }
        SettingToggle(ui,"highRefreshRate","解锁高刷新率",true)
    }
    LaunchedEffect(Unit) {
        runCatching { ui.request("renderers.catalog", params("force" to false)) }
    }
    if (managePlugins) {
        RendererPluginsSheet(ui, rendererPlugins) { managePlugins = false }
    }
    if (editCustomResolution) {
        val parsedW = draftWidth.trim().toIntOrNull()
        val parsedH = draftHeight.trim().toIntOrNull()
        val valid = parsedW != null && parsedH != null &&
            parsedW in LauncherSettings.MIN_CUSTOM_RESOLUTION_WIDTH..LauncherSettings.MAX_CUSTOM_RESOLUTION_WIDTH &&
            parsedH in LauncherSettings.MIN_CUSTOM_RESOLUTION_HEIGHT..LauncherSettings.MAX_CUSTOM_RESOLUTION_HEIGHT &&
            parsedW >= parsedH
        var saving by remember { mutableStateOf(false) }
        val presets = listOf(640 to 480, 854 to 480, 960 to 540, 1280 to 720, 1600 to 900, 1920 to 1080)
        LauncherAlertDialog(
            onDismissRequest = { if (!saving) editCustomResolution = false },
            title = { Text(ui.t("自定义分辨率")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        ui.t("宽度 200–3840，高度 100–2160（横屏，宽度 ≥ 高度）。下次启动生效。"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = draftWidth,
                            onValueChange = { value -> draftWidth = value.filter(Char::isDigit).take(4) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text(ui.t("宽度")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Text("×", fontSize = 16.sp)
                        OutlinedTextField(
                            value = draftHeight,
                            onValueChange = { value -> draftHeight = value.filter(Char::isDigit).take(4) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text(ui.t("高度")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((pw, ph) in presets) {
                            LauncherButton(onClick = { draftWidth = pw.toString(); draftHeight = ph.toString() }) {
                                Text("${pw}×${ph}", fontSize = 11.sp)
                            }
                        }
                    }
                    if (!valid) {
                        Text(
                            ui.t("请输入有效的横屏分辨率（200×100 到 3840×2160，且宽度 ≥ 高度）。"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            dismissButton = {
                SettingAction(ui, "取消") { if (!saving) editCustomResolution = false }
            },
            confirmButton = {
                LauncherButton(
                    onClick = {
                        if (!valid) return@LauncherButton
                        saving = true
                        ui.run {
                            try {
                                ui.request(
                                    "settings.save",
                                    params(
                                        "preferences" to params(
                                            "customResolutionEnabled" to true,
                                            "customResolutionWidth" to parsedW,
                                            "customResolutionHeight" to parsedH,
                                            "fixed1080p" to false,
                                        ),
                                    ),
                                )
                                editCustomResolution = false
                            } finally {
                                saving = false
                            }
                        }
                    },
                    enabled = valid && !saving,
                    highlighted = true,
                ) { Text(ui.t("保存")) }
            },
        )
    }
    if (supportsAstc) SettingsPanel {
        SettingsHeading(ui.t("纹理缓存"))
        SettingToggle(ui,"textureOriginalsOnDisk","纹理备份存到磁盘（实验）",true)
        Text(ui.t("按实例保存，重启游戏后生效。"),Modifier.padding(12.dp),style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun InputSettings(ui: LauncherUi) {
    val instance = ui.state.optString("activeInstance")
    var profile by remember(instance) { mutableStateOf<JSONObject?>(null) }
    var saving by remember(instance) { mutableStateOf(false) }
    LaunchedEffect(instance) {
        try { profile = ui.request("controls.read") as JSONObject }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { ui.notify(failure.localizedMessage ?: "Android 操作失败") }
    }
    SettingsPanel {
        SettingsHeading(ui.t("触控与输入"))
        SettingsRow(ui,"MobileJoystick") { SettingsBadge(ui.t("内置触控系统")) }
        for ((field, title, description) in listOf(
            Triple("SingleTapLeftClick", "单指点按映射为鼠标左键", "直接触控时，单指轻点会在触点位置单击左键。下次启动游戏时生效。"),
            Triple("AutoHideControlsForKeyboardMouse", "键鼠自动隐藏触控", "使用实体键盘或鼠标时自动隐藏触控按键并切换为桌面快捷栏，轻触屏幕恢复触控。"),
            Triple("ShowModHotkeyWheel", "模组快捷键轮盘", "在游戏内提供 4 向模组快捷轮盘，自动填充怒气、肾上腺素、冲刺与和谐法杖等常用模组键位。")
        )) {
            SettingsRow(ui, title, description) {
                val default = field != "SingleTapLeftClick"
                LauncherSwitch(checked = profile?.optBoolean(field, default) ?: default, enabled = profile != null && !saving,
                    onCheckedChange = { value ->
                        saving = true
                        ui.run {
                            try { profile = ui.request("controls.save", params("category" to "controls", "settings" to params(field to value))) as JSONObject }
                            finally { saving = false }
                        }
                    })
            }
        }
        SettingsRow(ui,"文本输入") { SettingsBadge(ui.t("系统键盘")) }
    }
}

@Composable
private fun StorageSettings(ui: LauncherUi) {
    var sheet by rememberSaveable { mutableStateOf("") }
    SettingsPanel {
        SettingsHeading(ui.t("存储与下载"))
        SettingsRow(ui,"游戏与用户数据") { SettingAction(ui,"查看目录") { sheet="数据目录" } }
        SettingsRow(ui,"存档备份") { SettingAction(ui,"管理备份") { sheet="存档备份" } }
        SettingToggle(ui,"wifiOnly","仅在 Wi-Fi 下下载")
        SettingsRow(ui,"下载任务") { SettingAction(ui,"查看任务") { ui.navigate("downloads") } }
        SettingsRow(ui,"缓存管理") { SettingAction(ui,"管理缓存") { sheet="缓存管理" } }
    }
    if(sheet.isNotEmpty()) SettingsSheet(ui,sheet,if(sheet=="存档备份") "备份或恢复当前实例中的角色和世界。" else "查看游戏资源、存档和模组的位置。",{ sheet="" }, scroll=sheet!="存档备份") {
        if(sheet=="存档备份") {
            LibraryPage("backups",ui)
        } else StorageDetails(ui,sheet=="缓存管理")
    }

}

@Composable
internal fun DiagnosticLogs(ui: LauncherUi) {
    var logs by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) { ui.run { logs = (ui.request("logs") as JSONObject).optString("text") } }
    LogConsole(logs.ifEmpty { ui.t("正在读取…") })
    LibraryActions {
        TextButton(onClick = { refresh++ }) { Text(ui.t("刷新")) }
        for ((id,title) in listOf("gameDiagnostics.share" to "导出游戏日志","crashReport.shareLatest" to "分享最近一次崩溃诊断包","crashReport.shareLauncher" to "导出启动器日志")) {
            TextButton(onClick = { ui.action(id) }) { Text(ui.t(title)) }
        }
    }
}

@Composable
private fun AboutSection(ui: LauncherUi) {
    var sheet by rememberSaveable { mutableStateOf("") }
    SettingsPanel {
        SettingsHeading(ui.t("关于启动器"))
        Row(Modifier.fillMaxWidth().padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            LauncherAppIconBadge(ui, Modifier.size(48.dp))
            Column {
                Text(if (BuildConfig.IS_PREVIEW) "tML Pocket Kindness" else "tML Pocket Launcher", style = MaterialTheme.typography.titleMedium)
                Text(ui.t("在 Android 上玩 tModLoader。导入自己的 Terraria 资源，为不同玩法建立实例，各自保存角色、世界、模组和触控布局。"), fontSize = 12.sp)
                SettingsBadge("Android · ${BuildConfig.VERSION_NAME}${if (BuildConfig.IS_PREVIEW) "-kindness" else ""}")
            }
        }
        ReleaseChannelSection(ui)
        AboutLinkRow(ui,"项目作者","FireworkSky 开发和维护这款启动器，将桌面版 tModLoader 适配到 Android。","FireworkSky","https://github.com/FireworkSky")
        AboutLinkRow(ui,"项目地址","源代码、构建步骤和改动记录都在 GitHub 仓库中。","GitHub",projectSite)
        AboutLinkRow(ui,"贡献者与致谢","Aalt-hy 参与了工作区标签、页面过渡和玻璃面板的设计。游戏内触控基于 yu 的 MobileJoystick，部分 Android 适配来自 RotatingartLauncher。","查看贡献记录","$projectSite/graphs/contributors")
        AboutLinkRow(ui,"第一次使用","从选择 Steam、GOG 或手机版资源开始，跟着指南完成首次启动，再添加想玩的模组。","阅读入门指南","$projectSite/blob/HEAD/docs/getting-started.md")
        SettingsRow(ui,"版本与更新","在发布页查看各版本的更新说明和可下载的 APK。") { SettingAction(ui,"检查更新") { ui.updateCheck++ } }
    }
    SettingsPanel {
        SettingsHeading(ui.t("社区交流"))
        AboutLinkRow(ui,"QQ 群","在「tML Pocket Launcher 一群」聊模组搭配、分享触控布局，或请群友一起排查安装问题。","加入 QQ 群","https://qm.qq.com/q/260HNI4rsU")
        AboutLinkRow(ui,"Discord","来和其他玩家交流游玩体验。分享设备型号、模组版本和截图，方便大家比较同一模组在不同手机上的表现。","加入 Discord","https://discord.gg/EzChN5tDW")
        AboutLinkRow(ui,"报告问题或提出建议","遇到能重复出现的问题，可以在 GitHub Issues 留下操作步骤和诊断日志，并在同一条记录里跟进进展。","查看 GitHub Issues","$projectSite/issues")
        LibraryDetails(ui,ui.t("更多")) { SettingAction(ui,"QQ 频道") { ui.open("https://pd.qq.com/s/dl5d1o946h") }; SettingAction(ui,"YouTube") { ui.open("https://www.youtube.com/@tMLPocketLauncher") } }
    }
    SettingsPanel {
        SettingsHeading(ui.t("支持我们"))
        SettingsRow(ui,"赞助地址","可以通过爱发电或 Patreon 自愿赞助项目。") { Column {
            SettingAction(ui,"前往爱发电") { ui.open("https://ifdian.net/a/FireworkSky") }
            SettingAction(ui,"前往 Patreon") { ui.open("https://www.patreon.com/cw/tMLPocketLauncher") }
        } }
        AboutLinkRow(ui,"参与项目","发现文档漏了一步，或已经修好了一个问题？可以提交文档修改、代码补丁和设备测试结果。","阅读贡献指南","$projectSite/blob/HEAD/CONTRIBUTING.md")
        SettingsRow(ui,"支持者名单","感谢支持开发的玩家。这里展示愿意公开署名的支持者昵称。") { Text(ui.t("暂无公开名单"),fontSize=12.sp) }
    }
    SettingsPanel {
        SettingsHeading(ui.t("日志与许可"))
        SettingsRow(ui,"诊断日志","查看并分享最近的游戏运行日志。") { SettingAction(ui,"查看日志") { sheet="诊断日志" } }
        SettingsRow(ui,"开源与许可","依赖、项目来源及授权信息。") { SettingAction(ui,"查看说明") { sheet="开源与许可" } }
        LibraryDetails(ui,ui.t("法律声明、注意事项与问题反馈")) { NoticeScreen(ui,false) }
        LibraryActions { SettingAction(ui,"公告") { ui.navigate("news") }; SettingAction(ui,"操作记录") { ui.navigate("activity") } }
    }
    if(sheet=="诊断日志") SettingsSheet(ui,sheet,"读取本机最近的运行日志。",{ sheet="" }) { DiagnosticLogs(ui) }
    if(sheet=="开源与许可") LauncherAlertDialog({ sheet="" },title={ Text(ui.t(sheet)) },text={ Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf("SteamKit2: LGPL-2.1-only。未修改的独立程序集，源码来自 SteamRE/SteamKit。",
            "RotatingartLauncher 触摸、显示、帧率、控制台与联机适配：GPL-3.0，源码位于 external/tML-Pocket-Patches。MobileJoystick 作者为 yu，游戏补丁源码和素材来源见 managed/MobileLauncher.Gameplay。",
            "完整许可文件随 APK 提供。").forEach { Text(ui.t(it)) }
    } },confirmButton={ SettingAction(ui,"关闭") { sheet="" } })
}

@Composable
private fun RendererPluginsRow(
    ui: LauncherUi,
    plugins: List<JSONObject>,
    onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Stacked layout: the plugin chips need the full panel width. Beside the label they
    // squeezed it until "Renderer" wrapped mid-word with the last letter on its own line.
    Column(
        Modifier.fillMaxWidth().heightIn(min = 88.dp)
            .padding(horizontal = if (LocalConfiguration.current.screenWidthDp <= 480) 18.dp else 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column {
            Text(ui.t("渲染器插件"), fontSize = 13.sp, lineHeight = 19.sp)
            Text(ui.t("应用内下载额外渲染器，无需单独安装 APK。"), Modifier.padding(top = 4.dp), fontSize = 11.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant)
        }
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            plugins.forEach { plugin ->
                val id = plugin.optString("id")
                val name = plugin.optString("name", id)
                val identity = plugin.optString("identity")
                val sizeBytes = plugin.optLong("sizeBytes", 0L)
                val installed = plugin.optBoolean("installed")
                val active = plugin.optBoolean("active")
                val downloading = plugin.optBoolean("downloading")
                val progress = plugin.optInt("progress", -1).coerceIn(0, 100)
                val sizeMb = if (sizeBytes > 0L) String.format(Locale.US, "%.1fM", sizeBytes / (1024.0 * 1024.0)) else ""
                val label = when {
                    downloading -> "$name ${progress}%"
                    active -> "● $name"
                    installed -> "✓ $name"
                    sizeMb.isNotEmpty() -> "↓ $name · $sizeMb"
                    else -> "↓ $name"
                }
                val shape = RoundedCornerShape(9.dp)
                val borderColor = when {
                    active -> colors.primary
                    downloading -> colors.primary.copy(alpha = 0.7f)
                    installed -> colors.primary.copy(alpha = 0.45f)
                    else -> colors.outlineVariant
                }
                val containerColor = when {
                    active -> colors.primaryContainer.copy(alpha = 0.85f)
                    installed -> colors.primaryContainer.copy(alpha = 0.35f)
                    else -> colors.surfaceVariant.copy(alpha = 0.45f)
                }
                val contentColor = when {
                    active -> colors.onPrimaryContainer
                    installed -> colors.primary
                    else -> colors.onSurface
                }
                Box(
                    Modifier
                        .height(30.dp)
                        .clip(shape)
                        .background(containerColor)
                        .border(1.dp, borderColor, shape)
                        .clickable(enabled = !downloading) {
                            if (installed) {
                                ui.save("rendererPlugin", identity)
                            } else {
                                ui.run {
                                    ui.request("renderers.download", params("id" to id))
                                    ui.notify(ui.t("开始下载渲染器插件") + "：$name")
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (downloading) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .drawBehind {
                                    drawRect(
                                        color = colors.primary.copy(alpha = 0.28f),
                                        size = size.copy(width = size.width * (progress / 100f)),
                                    )
                                },
                        )
                    }
                    Text(
                        label,
                        Modifier.padding(horizontal = 10.dp),
                        fontSize = 11.sp,
                        fontWeight = if (active || installed) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .border(1.dp, colors.outlineVariant, RoundedCornerShape(9.dp))
                    .clickable(onClick = onManage)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ui.t("管理"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RendererPluginsSheet(
    ui: LauncherUi,
    plugins: List<JSONObject>,
    close: () -> Unit,
) {
    var refreshing by remember { mutableStateOf(false) }
    val anyDownloading = plugins.any { it.optBoolean("downloading") }
    val anyMissing = plugins.any { !it.optBoolean("installed") }
    val colors = MaterialTheme.colorScheme
    SettingsSheet(ui, "渲染器插件", "从官方仓库直接下载并校验渲染器插件，无需单独安装 APK。", close) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (anyMissing) {
                TextButton(
                    enabled = !anyDownloading,
                    onClick = {
                        ui.run {
                            ui.request("renderers.download", params("all" to true))
                            ui.notify(ui.t("开始下载全部渲染器插件。"))
                        }
                    },
                ) { Text(ui.t("下载全部"), fontSize = 12.sp) }
            }
            TextButton(
                enabled = !refreshing && !anyDownloading,
                onClick = {
                    refreshing = true
                    ui.run {
                        try {
                            ui.request("renderers.catalog", params("force" to true))
                        } finally {
                            refreshing = false
                        }
                    }
                },
            ) { Text(ui.t(if (refreshing) "刷新中…" else "刷新列表"), fontSize = 12.sp) }
        }
        if (plugins.isEmpty()) {
            Text(ui.t("暂无可用渲染器插件，点击刷新列表重试。"), fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
        plugins.forEach { plugin ->
            val id = plugin.optString("id")
            val name = plugin.optString("name", id)
            val pkg = plugin.optString("packageName")
            val identity = plugin.optString("identity")
            val tag = plugin.optString("tag")
            val sizeBytes = plugin.optLong("sizeBytes", 0L)
            val note = plugin.optString("note")
            val installed = plugin.optBoolean("installed")
            val downloaded = plugin.optBoolean("downloaded")
            val externalInstalled = plugin.optBoolean("externalInstalled")
            val active = plugin.optBoolean("active")
            val downloading = plugin.optBoolean("downloading")
            val progress = plugin.optInt("progress", -1).coerceIn(0, 100)
            val shape = RoundedCornerShape(12.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.surfaceVariant.copy(alpha = 0.35f))
                    .border(
                        1.dp,
                        if (active) colors.primary else colors.outlineVariant.copy(alpha = 0.6f),
                        shape,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f, fill = false), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (tag.isNotEmpty()) {
                            Text(tag, fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                        if (sizeBytes > 0L) {
                            Text(librarySize(sizeBytes), fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                        if (active) SettingsBadge(ui.t("使用中"))
                        else if (externalInstalled && !downloaded) SettingsBadge(ui.t("外部安装"))
                    }
                    if (note.isNotEmpty()) {
                        Text(ui.t(note), fontSize = 11.sp, color = colors.onSurfaceVariant)
                    }
                    if (downloading) {
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                }
                when {
                    downloading -> Text("${progress}%", fontSize = 12.sp, color = colors.primary)
                    installed -> {
                        if (!active) {
                            SettingAction(ui, "使用") { ui.save("rendererPlugin", identity) }
                        }
                        if (downloaded) {
                            SettingAction(ui, "删除") {
                                ui.run {
                                    ui.request("renderers.delete", params("packageName" to pkg))
                                    ui.notify(ui.t("开始删除渲染器插件") + "：$name")
                                }
                            }
                        }
                    }
                    else -> {
                        SettingAction(ui, "下载") {
                            ui.run {
                                ui.request("renderers.download", params("id" to id))
                                ui.notify(ui.t("开始下载渲染器插件") + "：$name")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutLinkRow(ui: LauncherUi,title:String,description:String,label:String,url:String) {
    SettingsRow(ui,title,description) { SettingAction(ui,label) { ui.open(url) } }
}

@Composable
internal fun SettingsBadge(text:String) {
    Text(text,Modifier.background(MaterialTheme.colorScheme.primaryContainer,MaterialTheme.shapes.small)
        .padding(horizontal=7.dp,vertical=3.dp),fontSize=11.sp,color=MaterialTheme.colorScheme.onPrimaryContainer)
}

@Composable
private fun SettingAction(ui:LauncherUi,label:String,click:()->Unit) {
    TextButton(onClick=click) { Text(ui.t(label),fontSize=12.sp) }
}

@Composable
private fun SettingsSheet(ui:LauncherUi,title:String,description:String,close:()->Unit,scroll:Boolean=true,
    content:@Composable ColumnScope.()->Unit) {
    LauncherPopup(close,LauncherPopupKind.Sheet) {
        Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(ui.t(title),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                PackButton("×",accessibility=ui.t("关闭"),click=close)
            }
            Text(ui.t(description),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)
            Column(Modifier.weight(1f).then(if(scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
        }
    }
}

@Composable
private fun StorageDetails(ui:LauncherUi,cache:Boolean) {
    var info by remember { mutableStateOf(JSONObject()) }
    var clear by remember { mutableStateOf(false) }
    LaunchedEffect(ui.state.optString("activeInstance"),ui.state.optBoolean("storageGranted")) { ui.run { info=ui.request("storage") as JSONObject } }
    for((key,label) in mapOf("sharedRoot" to "共享游戏目录","games" to "发行包","userdata" to "用户数据","mods" to "模组","cache" to "下载缓存","availableBytes" to "可用空间","cacheBytes" to "可清理缓存")) {
        if(!info.has(key)) continue
        val value=if(key.endsWith("Bytes")) librarySize(info.optLong(key)) else info.optString(key)
        val canOpen=key in setOf("games","userdata","mods") || (key=="sharedRoot" && info.optBoolean("sharedExists"))
        Column(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
            Text(ui.t(label),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value,Modifier.clickable(enabled=canOpen) { ui.action("storage.openFolder",params("folder" to key)) },fontSize=14.sp)
        }
    }
    if(cache) SettingAction(ui,"清理缓存") { clear=true }
    else if(!ui.state.optBoolean("storageGranted")) SettingAction(ui,"授予文件访问权限") { ui.action("files.permission") }
    else if(!info.optBoolean("shared") || !info.optBoolean("sharedExists")) SettingAction(ui,"使用共享游戏目录") { ui.run { info=ui.request("storage.enable") as JSONObject } }
    else Text(ui.t("已使用共享游戏目录"))
    if(!cache) SettingAction(ui,"文件浏览器") { ui.navigate("files") }
    if(clear) LauncherAlertDialog({clear=false},title={Text(ui.t("清理缓存"))},confirmButton={
        SettingAction(ui,"清理") { clear=false; ui.run { info=ui.request("cache.clear") as JSONObject } }
    },dismissButton={ SettingAction(ui,"取消") { clear=false } })
}
