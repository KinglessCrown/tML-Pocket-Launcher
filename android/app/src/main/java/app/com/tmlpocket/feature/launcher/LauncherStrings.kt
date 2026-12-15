package app.com.tmlpocket.feature.launcher

import android.content.res.Resources
import java.io.BufferedInputStream
import org.json.JSONObject
import org.tukaani.xz.XZInputStream

internal class LauncherStrings(private val resources: Resources) {
    private val bundle: Bundle by lazy { loadBundle(resources) }
    private val fields = Regex("\\{\\w+\\}")

    private class Bundle(
        val english: Map<String, String>,
        val russian: Map<String, String>,
        val spanish: Map<String, String>,
        val portuguese: Map<String, String>,
    )

    private class MessageTemplate(val key: String, fields: Regex) {
        val names = fields.findAll(key).map { it.value }.toList()
        val prefix = key.substringBefore('{')
        val pattern = Regex(fields.split(key).joinToString("(.+?)") { Regex.escape(it) })
    }

    private val nativeMessages by lazy {
        val progressMessages = setOf(
            "{source} 请求失败（HTTP {code}），请重试", "正在从 {source} 下载 {release}…",
            "正在下载工坊内容 · {size}", "正在下载 {release} · {size}", "正在读取文件 {current} / {total}…",
            "正在准备字体和音效（{current}/{total}）…", "正在准备音乐（{current}/{total}）…",
            "正在转换音乐（{current}/{total}）…", "正在转换贴图、字体和音效（{current}/{total}）…",
            "无法读取所选文件：{detail}", "已登录：{detail}", "无法清理 {detail}",
            "未知启动器操作：{detail}", "操作失败（{detail}）", "正在解压：{detail}",
            "跳过无效文件名：{detail}", "不支持的设置项：{detail}",
        )
        (bundle.english.keys.asSequence() + extraEnglish.keys.asSequence())
            .distinct()
            .filter { "{detail}" in it || it in progressMessages }
            .map { MessageTemplate(it, fields) }.sortedByDescending { it.prefix.length }.toList()
    }

    fun translate(language: String, source: String): String {
        if (language == "zh") return source
        val b = bundle
        val catalog = when (language) {
            "ru" -> b.russian
            "es" -> b.spanish
            "pt" -> b.portuguese
            else -> b.english
        }
        catalog[source]?.let { return it }
        b.english[source]?.let { return it }
        extraEnglish[source]?.let { return it }
        if (source.any { it in '\u3400'..'\u9fff' }) {
            for (template in nativeMessages) {
                if (!source.startsWith(template.prefix)) continue
                val match = template.pattern.matchEntire(source) ?: continue
                val translated = catalog[template.key] ?: b.english[template.key] ?: extraEnglish[template.key] ?: continue
                return fields.replace(translated) { match.groupValues[template.names.indexOf(it.value) + 1] }
            }
        }
        return source
    }

    companion object {
        @Volatile private var cached: Bundle? = null

        private val extraEnglish: Map<String, String> = mapOf(
            // Manage section (Mods, Packs, Players, Worlds, Textures, Files)
            "角色管理" to "Players",
            "世界管理" to "Worlds",
            "未匹配到唯一工坊项目" to "No unique Workshop match",
            "工坊查询失败" to "Workshop query failed",
            "无兼容版本" to "No compatible version",
            "本地模组已更改，请重新检查更新" to "The local mod has changed. Check for updates again.",
            "工坊匹配已更改，请重新检查更新" to "The Workshop match has changed. Check for updates again.",
            "已安装模组的工坊来源不同或未知，请通过模组管理检查更新" to "The installed mod has a different or unknown Workshop source. Check for updates in Mods.",
            "重复模组" to "Duplicate mods",
            "请先关闭游戏和服务器，再管理存档。" to "Close the game and server before managing saves.",
            "存档已损坏或版本不受支持" to "Corrupt or unsupported save",
            "地图预览" to "Map preview",
            "查看物品" to "View items",
            "收起" to "Collapse",
            "地图管理" to "Worlds",
            "角色存档" to "Players",
            "世界存档" to "Worlds",
            "搜索已安装模组" to "Search installed mods",
            "体积" to "Size",
            "最近更新" to "Recently Updated",
            "全部禁用" to "Disable All",
            "卡片视图" to "Card View",
            "紧凑视图" to "Compact View",
            "还没有本地模组" to "No local mods yet",
            "可在模组浏览器下载，或点击右上角导入本地 .tmod 文件。" to "Download from the Mod Browser or tap Import in the top-right to add local .tmod files.",
            "将启用当前实例中的所有本地模组。" to "All local mods in the current instance will be enabled.",
            "将禁用当前实例中的所有本地模组。" to "All local mods in the current instance will be disabled.",
            "正在读取存档…" to "Loading saves…",
            "当前实例没有角色存档。" to "No player saves in the current instance.",
            "当前实例没有世界存档。" to "No world saves in the current instance.",
            "将永久删除以下存档及其关联文件。" to "The following saves and their associated files will be permanently deleted.",
            "无法读取当前实例。" to "Cannot read current instance.",
            "正在删除…" to "Deleting…",
            "已删除存档数" to "Saves deleted",
            "已导入存档数" to "Saves imported",
            "导入存档" to "Import Saves",
            "角色、地图、ZIP 或文件夹" to "Players, worlds, ZIP, or folder",
            "存档已导入。" to "Saves imported.",
            "Vulkan 驱动已导入并设为当前驱动。" to "Vulkan driver imported and selected.",
            "最多可选择 100 项" to "You can select up to 100 items",
            "导入存档 · ZIP 或文件夹" to "Import Saves · ZIP or folder",
            "可多选 .plr、.wld 和配套文件。ZIP 或文件夹请另行导入，会覆盖同名存档。" to "Select multiple .plr, .wld, and companion files. Import ZIPs or folders separately; matching names will be overwritten.",
            "仅导入 Players 和 Worlds 中的存档，同名文件会被覆盖。" to "Only saves in Players and Worlds will be imported; matching filenames will be overwritten.",
            "缺失" to "Missing",
            "版本不足" to "Outdated",
            "未启用" to "Disabled",
            "可选" to "Optional",
            "必需" to "Required",
            "工坊项目读取失败，请重试。" to "Failed to load Workshop item. Please retry.",
            "已有下载任务" to "Already in downloads",
            "读取评论失败" to "Failed to load comments",
            "再次点击确认删除" to "Tap again to delete",

            // Players / Worlds preview & map cards
            "背包" to "Inventory",
            "猪猪存钱罐" to "Piggy Bank",
            "保险箱" to "Safe",
            "虚空袋" to "Void Vault",
            "护卫熔炉" to "Defender's Forge",
            "无法读取角色存档" to "Cannot read player save",
            "角色名称" to "Player Name",
            "确认删除角色？" to "Delete this player?",
            "查看装备" to "View Equipment",
            "游戏时间" to "Play Time",
            "经典" to "Classic",
            "中核" to "Mediumcore",
            "硬核" to "Hardcore",
            "旅行" to "Journey",
            "专家" to "Expert",
            "大师" to "Master",
            "复仇" to "Revengeance",
            "死亡" to "Death",
            "模组数据不完整" to "Incomplete mod data",
            "离线预览" to "Offline Preview",
            "使用该角色进入游戏，保存并退出后同步角色数据" to "Enter the game with this player, save, and exit to sync full data",
            "已收藏" to "Favorited",
            "穿戴装备" to "Equipped Gear",
            "只读" to "Read-only",
            "未能生成翅膀预览" to "Could not generate wing preview",
            "正在试穿…" to "Trying on…",
            "试穿中，不改存档" to "Previewing (save untouched)",
            "翅膀已显示" to "Wings visible",
            "翅膀已隐藏" to "Wings hidden",
            "已装备，翅膀未显示" to "Equipped, wings not shown",
            "尚无模组索引" to "No mod index yet",
            "未识别到翅膀" to "No wings detected",
            "试穿预览" to "Try-on Preview",
            "游戏快照" to "In-game Snapshot",
            "恢复原样" to "Restore",
            "试穿翅膀" to "Try Wings",
            "仅预览，不改存档" to "Preview only, does not modify save",
            "读取物品失败" to "Failed to load items",
            "未读取到穿戴装备" to "No equipped gear found",
            "翅膀" to "Wings",
            "已隐藏" to "Hidden",
            "物品详情" to "Item Details",
            "暂无物品" to "No item selected",
            "物品说明" to "Description",
            "头部" to "Head",
            "上身" to "Body",
            "腿部" to "Legs",
            "头部装备" to "Head Gear",
            "身体装备" to "Body Gear",
            "腿部装备" to "Leg Gear",
            "该物品暂无额外说明。" to "No additional description for this item.",
            "该物品没有额外说明。" to "No additional description for this item.",
            "套装奖励预览" to "Set Bonus Preview",
            "套装奖励" to "Set Bonus",
            "部分效果待同步。用此角色进入世界并保存退出后可更新。" to "Some effects need syncing. Enter a world with this player, save, and exit to update.",
            "世界名称" to "World Name",
            "确认删除世界？" to "Delete this world?",
            "小" to "Small",
            "中" to "Medium",
            "大" to "Large",
            "世界预览" to "World Preview",
            "世界存档已损坏或格式不受支持。" to "World save is corrupted or unsupported.",
            "复制种子" to "Copy Seed",
            "已复制种子" to "Seed copied",
            "游戏全图配色" to "In-game Map Palette",
            "离线估色 · 进入世界并保存退出后同步游戏配色" to "Offline colors · Enter the world, save, and exit to sync in-game colors",
            "全图" to "Full Map",
            "出生点" to "Spawn",
            "无法读取地图，请检查存档。" to "Cannot read map; check the save file.",
            "正在读取地图…" to "Loading map…",
            "单指拖动 · 双指缩放 · 双击放大" to "Drag to pan · Pinch to zoom · Double-tap to zoom in",

            // Settings, Controls, Logs, Crash & Flow Background
            "存档备份、仅 Wi-Fi 下载与缓存清理" to "Save backups, Wi-Fi-only downloads, and cache cleanup",
            "清空" to "Clear",
            "基础提速开关" to "Core Speed Boosts",
            "收起液态玻璃设置" to "Hide Liquid Glass Settings",
            "液态玻璃质感" to "Liquid Glass Feel",
            "高光强度" to "Highlight Intensity",
            "调整渐变背景" to "Customize Gradient",
            "渐变频率" to "Flow Speed",
            "淡化程度" to "Fade Amount",
            "渐变颜色" to "Gradient Colors",
            "背景操作" to "Background Actions",
            "存储模式" to "Storage Mode",
            "打开" to "Open",
            "控件纹理" to "Control Textures",
            "默认纹理" to "Default Textures",
            "错误" to "Error",
            "信息" to "Info",
            "暂无日志内容。" to "No log entries yet.",
            "游戏上次异常退出" to "Game Crashed Last Time",
            "已复制诊断报告" to "Diagnostic report copied",
            "已复制日志" to "Logs copied",
            "缓存已清理" to "Cache cleared",
            "启动器图形引擎 (libtml_ui.so) 未加载。" to "Launcher graphics engine (libtml_ui.so) failed to load.",
            "渲染器插件" to "Renderer Plugins",
            "调整液态玻璃" to "Customize Liquid Glass",

            // Store / Workshop / Prompts
            "类型" to "Genre",
            "正在检查 Steam 连接状态…" to "Checking Steam connection…",
            "输入验证码" to "Enter Guard Code",
            "验证码" to "Verification Code",
            "密码" to "Password",
            "已保存加密会话令牌，可直接恢复连接。" to "Encrypted session token saved; you can resume directly.",
            "输入 Steam 账户名与密码以验证 Terraria 所有权并下载游戏资源。" to "Sign in with your Steam account and password to verify Terraria ownership and download game assets.",
            "收起" to "Collapse",
            "展开" to "Expand",
            "下载游戏资源" to "Download Game Assets",
            "正在读取可下载版本…" to "Loading downloadable versions…",
            "时间范围" to "Time Range",
            "资源类型" to "Resource Type",
            "分类" to "Category",
            "资源包" to "Resource Packs",

            // Controller errors / status
            "没有可取消的操作" to "No operation to cancel",
            "所有渲染器插件均已下载" to "All renderer plugins are already downloaded",
            "未找到对应的渲染器插件" to "Matching renderer plugin not found",
            "已取消" to "Cancelled",
            "插件包名为空" to "Plugin package name is empty",
            "当前实例已更改，请重新选择存档。" to "Active instance changed. Please select the save again.",
            "游戏正在运行，请先关闭游戏再保存模组配置" to "Close the game before saving mod config",
            "游戏正在运行，请先关闭游戏再重置模组配置" to "Close the game before resetting mod config",
            "游戏正在运行，请先关闭游戏再导入 Steam 云存档" to "Close the game before importing Steam Cloud saves",
            "下载任务已存在" to "Download task already exists",
            "下载已完成，等待安装…" to "Download finished, waiting to install…",
            "下载失败，请重试" to "Download failed, please retry",
            "导入的模组包" to "Imported Mod Pack",

            // In-app Launcher Updater
            "发现新版本" to "Update Available",
            "立即更新" to "Update Now",
            "稍后再说" to "Later",
            "前往 GitHub" to "View on GitHub",
            "正在下载更新" to "Downloading Update",
            "正在连接 GitHub 下载安装包…" to "Connecting to GitHub to download APK…",
            "更新下载失败" to "Update Download Failed",
            "安装包已就绪" to "Update Ready to Install",
            "请允许安装来自此启动器的应用，授予权限后将自动继续安装。" to "Please allow installing apps from this launcher; installation will continue automatically once granted.",
            "打开安装权限" to "Grant Install Permission",
            "开始安装" to "Install Now",
            "未在 GitHub Release 中找到适配当前架构的 APK，请前往网页下载。" to "No matching APK found in this GitHub release. Open the release page to download manually.",
            "安装包校验失败，请重试下载。" to "Downloaded APK failed verification. Please retry.",
            "安装失败，请重试。" to "Installation failed. Please retry.",
            "已取消更新下载" to "Update download cancelled",
            "当前版本：{current}  →  最新版本：{latest}" to "Current: {current}  →  Latest: {latest}",

            // Dynamic templates
            "无法读取所选文件：{detail}" to "Cannot read selected file: {detail}",
            "已登录：{detail}" to "Signed in: {detail}",
            "无法清理 {detail}" to "Failed to clean up {detail}",
            "未知启动器操作：{detail}" to "Unknown launcher action: {detail}",
            "操作失败（{detail}）" to "Operation failed ({detail})",
            "正在解压：{detail}" to "Extracting: {detail}",
            "跳过无效文件名：{detail}" to "Skipped invalid filename: {detail}",
            "不支持的设置项：{detail}" to "Unsupported setting: {detail}",
            "导出或导入性能模式、.NET、游戏渲染与特效预设（自动下载缺失渲染器与 .NET，仅自定义包含 CPU 核心）" to "Export or import Performance Profile, .NET, rendering, and effects presets (auto-downloads missing renderers & .NET; CPU cores only in Custom).",
            "导入或导出性能模式、.NET、渲染与特效预设（低配 / 中配 / 高配不改动 CPU 核心，缺失的渲染器与 .NET 将自动下载）。" to "Import or export Performance Profile, .NET, rendering, and effects presets (Low / Mid / High leave CPU cores untouched; missing renderers & .NET auto-download).",
            "已导入配置（{tier}），正在自动下载缺失组件…" to "Imported {tier} preset; auto-downloading missing components…",
            "已自动下载并启用渲染器：{name}" to "Downloaded and enabled renderer: {name}",
            "渲染器 {name} 自动下载失败：{detail}" to "Failed to auto-download renderer {name}: {detail}",
            "正在自动下载 .NET {version} 运行时…" to "Auto-downloading .NET {version} runtime…",
            ".NET {version} 自动下载失败：{detail}" to "Failed to auto-download .NET {version} runtime: {detail}",
            "配置导入与导出" to "Settings Import & Export",
            "性能与游戏渲染预设" to "Performance & Rendering Preset",
            "导入 / 导出性能与渲染配置" to "Import / Export Performance & Rendering Settings",
            "导出或导入性能、游戏渲染与特效预设（低配/中配/高配不改动 CPU 调度，仅自定义模式包含 CPU 配置）" to "Export or import performance, rendering, and effects presets (Low/Mid/High leave CPU settings untouched; Custom includes CPU settings).",
            "导入或导出当前渲染、内存与特效预设（低配 / 中配 / 高配不改动 CPU 配置，仅自定义档位包含 CPU 设置）。" to "Import or export rendering, memory, and effects presets (Low / Mid / High keep your device CPU settings untouched; Custom includes CPU settings).",
            "导出配置" to "Export",
            "导入配置" to "Import",
            "设置配置已导出。" to "Settings preset exported.",
            "导出配置失败" to "Failed to export settings preset.",
            "导入配置失败" to "Failed to import settings preset.",
            "无法写入所选文件" to "Could not write to the selected file.",
            "无法读取所选文件" to "Could not read the selected file.",
            "配置文件过大" to "Settings file is too large.",
            "配置文件格式无效" to "Invalid settings JSON file.",
            "不支持的配置文件格式" to "Unsupported settings file format.",
            "配置文件中未包含可导入的设置项" to "No importable settings found in this file.",
            "已导入配置（{tier}），下次启动游戏生效。" to "Imported {tier} preset. Takes effect on next game launch.",
            "已导入配置（{tier}），部分不兼容项已自动适配本机。" to "Imported {tier} preset; unsupported options were adapted for this device.",
        )

        private fun loadBundle(resources: Resources): Bundle {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val text = XZInputStream(BufferedInputStream(resources.assets.open("launcher-strings.xz")))
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(text)
                val keys = root.getJSONArray("k")
                val count = keys.length()
                fun buildMap(lang: String): Map<String, String> {
                    val values = root.getJSONArray(lang)
                    val map = HashMap<String, String>(count * 4 / 3 + 1)
                    for (i in 0 until count) {
                        val value = values.optString(i)
                        if (value.isNotEmpty()) map[keys.getString(i)] = value
                    }
                    return map
                }
                return Bundle(
                    english = buildMap("en"),
                    russian = buildMap("ru"),
                    spanish = buildMap("es"),
                    portuguese = buildMap("pt"),
                ).also { cached = it }
            }
        }
    }
}
