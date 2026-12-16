package app.com.tmlpocket.feature.releases

import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

internal object LauncherRelease {
    const val REPOSITORY = "KinglessCrown/tML-Pocket-Launcher"
    const val RELEASES_PAGE = "https://github.com/$REPOSITORY/releases/latest"

    fun latest(packageName: String = ""): JSONObject {
        val url = URL("https://api.github.com/repos/$REPOSITORY/releases/latest")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 12000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "tML-Pocket-Launcher")
        try {
            val status = connection.responseCode
            check(status == 200) { "GitHub HTTP $status" }
            val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            check(!release.optBoolean("draft") && !release.optBoolean("prerelease"))
            val tag = release.getString("tag_name")
            val htmlUrl = release.optString("html_url").ifBlank { "https://github.com/$REPOSITORY/releases/tag/$tag" }
            val abis = runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())
            val isInferFlavor = packageName.endsWith(".infer")
            val isKindnessFlavor = packageName.endsWith(".kindness")
            val asset = selectApkAsset(release.optJSONArray("assets"), abis, isInferFlavor, isKindnessFlavor)
            return JSONObject()
                .put("tag", tag)
                .put("title", release.optString("name", tag))
                .put("notes", release.optString("body"))
                .put("publishedAt", release.optString("published_at"))
                .put("htmlUrl", htmlUrl)
                .put("apkUrl", asset?.optString("browser_download_url").orEmpty())
                .put("apkName", asset?.optString("name").orEmpty())
                .put("apkSize", asset?.optLong("size", -1L) ?: -1L)
        } finally {
            connection.disconnect()
        }
    }

    internal fun selectApkAsset(assets: JSONArray?, abis: List<String>, isInferFlavor: Boolean, isKindnessFlavor: Boolean = false): JSONObject? {
        if (assets == null || assets.length() == 0) return null
        val primaryAbi = abis.firstOrNull().orEmpty().lowercase()
        val wantsArm64 = primaryAbi.contains("arm64") || abis.any { it.equals("arm64-v8a", ignoreCase = true) }
        val wantsArm32 = !wantsArm64 && abis.any { it.equals("armeabi-v7a", ignoreCase = true) }

        var best: JSONObject? = null
        var bestScore = Int.MIN_VALUE
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val dlUrl = item.optString("browser_download_url")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (!dlUrl.startsWith("https://", ignoreCase = true)) continue
            val lower = name.lowercase()

            var score = 0
            val hasArm64 = "arm64" in lower || "aarch64" in lower
            val hasArm32 = "armeabi" in lower || "armv7" in lower || "arm32" in lower
            val hasX86 = "x86" in lower
            val isUniversal = "universal" in lower || (!hasArm64 && !hasArm32 && !hasX86)

            score += when {
                wantsArm64 && hasArm64 -> 120
                wantsArm32 && hasArm32 -> 120
                isUniversal -> 40
                wantsArm64 && hasArm32 -> 10
                hasX86 && !primaryAbi.contains("x86") -> -200
                else -> -80
            }

            val isInferAsset = "infer" in lower || "tester" in lower
            val isKindnessAsset = "kindness" in lower
            score += if (isInferFlavor == isInferAsset) 40 else -15
            if (isKindnessFlavor) score += if (isKindnessAsset) 60 else -80
            if ("release" in lower) score += 10
            if ("debug" in lower) score -= 25

            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return best
    }

    fun downloadApk(
        url: String,
        destFile: File,
        onProgress: (doneBytes: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): File {
        require(url.startsWith("https://", ignoreCase = true)) { "Invalid APK download URL" }
        val parent = destFile.parentFile ?: error("Missing update directory")
        parent.mkdirs()
        // Clean up older cached update APKs before downloading a fresh one.
        parent.listFiles()?.forEach { existing ->
            if (existing.isFile && existing != destFile) existing.delete()
        }
        val partFile = File(parent, "${destFile.name}.part")
        if (partFile.exists()) partFile.delete()

        var currentUrl = url
        var conn: HttpURLConnection? = null
        try {
            var redirects = 0
            while (true) {
                if (isCancelled()) throw InterruptedIOException("已取消")
                val next = URL(currentUrl).openConnection() as HttpURLConnection
                next.connectTimeout = 12_000
                next.readTimeout = 20_000
                next.instanceFollowRedirects = false
                next.setRequestProperty("User-Agent", "tML-Pocket-Launcher")
                next.setRequestProperty("Accept", "application/octet-stream")
                val code = next.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val loc = next.getHeaderField("Location").orEmpty()
                    next.disconnect()
                    require(loc.isNotBlank() && redirects < 8) { "Too many redirects" }
                    val resolved = URL(URL(currentUrl), loc).toString()
                    require(resolved.startsWith("https://", ignoreCase = true)) { "Insecure redirect" }
                    currentUrl = resolved
                    redirects++
                    continue
                }
                check(code == 200) { "GitHub HTTP $code" }
                conn = next
                break
            }

            val activeConn = conn!!
            val total = activeConn.contentLengthLong
            var done = 0L
            var lastEmitNs = 0L
            val buf = ByteArray(32 * 1024)
            activeConn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        if (isCancelled()) throw InterruptedIOException("已取消")
                        val n = input.read(buf)
                        if (n == -1) break
                        output.write(buf, 0, n)
                        done += n
                        val now = System.nanoTime()
                        if (now - lastEmitNs >= 80_000_000L) {
                            lastEmitNs = now
                            onProgress(done, total)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(done, if (total > 0L) total else done)

            // Verify APK ZIP magic header ("PK\x03\x04") and reasonable non-empty size.
            val header = ByteArray(4)
            val readHeader = partFile.inputStream().use { it.read(header) }
            val validZip = readHeader == 4 &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() &&
                header[3] == 0x04.toByte()
            check(validZip && partFile.length() > 1024L) { "安装包校验失败，请重试下载。" }

            if (destFile.exists()) destFile.delete()
            check(partFile.renameTo(destFile)) { "安装包校验失败，请重试下载。" }
            return destFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        } finally {
            conn?.disconnect()
        }
    }
}
