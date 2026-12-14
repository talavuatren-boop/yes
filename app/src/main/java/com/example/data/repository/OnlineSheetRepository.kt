package com.example.data.repository

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class OnlineItemFormat(val label: String) {
    MUSIC_XML("MusicXML"),
    MIDI("MIDI")
}

data class OnlineSheetItem(
    val id: String,
    val title: String,
    val composer: String,
    val genre: String,
    val keyLabel: String,
    val sourceName: String,
    val format: OnlineItemFormat,
    val downloadUrl: String,
    val directoryResolveSuffix: String? = null,
    val directoryPreferKeyword: String? = null,
    val assetPath: String? = null
)

data class OnlineCatalogState(
    val isLoading: Boolean = false,
    val items: List<OnlineSheetItem> = emptyList(),
    val error: String? = null,
    val downloadingId: String? = null
)

class OnlineSheetRepository {

    companion object {
        private val MUSETRAINER_TREE_APIS = listOf(
            "https://api.github.com/repos/musetrainer/library/git/trees/master?recursive=1" to
                "https://raw.githubusercontent.com/musetrainer/library/master/",
            "https://api.github.com/repos/musetrainer/library/git/trees/main?recursive=1" to
                "https://raw.githubusercontent.com/musetrainer/library/main/"
        )
        private const val MUSETRAINER_HTML_HOME = "https://github.com/musetrainer/library"
        private const val USER_AGENT = "PianoStudio-Android/1.0"
    }

    /**
     * Curated ready-to-play Studio Urtext MusicXML arrangements (complete with repeats,
     * voltas, fingerings, and corrected rhythms/voices).
     */
    fun getStudioRepertoireCatalog(): List<OnlineSheetItem> = listOf(
        OnlineSheetItem(
            id = "studio_turkish_march",
            title = "Turkish March (Rondo Alla Turca)",
            composer = "Wolfgang Amadeus Mozart",
            genre = "Classical",
            keyLabel = "A Minor / Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://www.mutopiaproject.org/ftp/MozartWA/KV331/",
            assetPath = "scores/turkish_march.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_fur_elise",
            title = "Für Elise, WoO 59 (Complete)",
            composer = "Ludwig van Beethoven",
            genre = "Classical",
            keyLabel = "A Minor",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BeethovenLv/WoO59/",
            assetPath = "scores/fur_elise.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_river_flows",
            title = "River Flows in You",
            composer = "Yiruma",
            genre = "Piano Arrangements",
            keyLabel = "A Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://github.com/musetrainer/library",
            assetPath = "scores/river_flows_in_you.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_moonlight",
            title = "Moonlight Sonata, Op. 27 No. 2 (1st Mvt)",
            composer = "Ludwig van Beethoven",
            genre = "Classical",
            keyLabel = "C# Minor",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BeethovenLv/O27/",
            assetPath = "scores/moonlight_sonata.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_canon_d",
            title = "Canon in D Major",
            composer = "Johann Pachelbel",
            genre = "Classical",
            keyLabel = "D Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://github.com/musetrainer/library",
            assetPath = "scores/canon_in_d.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_canon_ab",
            title = "Canon in Ab Major (Concert Arr.)",
            composer = "Johann Pachelbel",
            genre = "Piano Arrangements",
            keyLabel = "Ab Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://github.com/musetrainer/library",
            assetPath = "scores/canon_in_ab_major.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_minuet_g",
            title = "Minuet in G Major, BWV Anh. 114",
            composer = "Christian Petzold / J.S. Bach",
            genre = "Classical",
            keyLabel = "G Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BachJS/BWVAnh114/",
            assetPath = "scores/minuet_in_g.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_prelude_c",
            title = "Prelude in C Major, BWV 846",
            composer = "Johann Sebastian Bach",
            genre = "Classical",
            keyLabel = "C Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BachJS/BWV846/",
            assetPath = "scores/prelude_c_major.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_gymnopedie_1",
            title = "Gymnopédie No. 1",
            composer = "Erik Satie",
            genre = "Ballads",
            keyLabel = "D Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://www.mutopiaproject.org/ftp/SatieE/",
            assetPath = "scores/gymnopedie_1.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_ode_to_joy",
            title = "Ode to Joy (Concert Arrangement)",
            composer = "Ludwig van Beethoven",
            genre = "Piano Arrangements",
            keyLabel = "C / Eb Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://github.com/musetrainer/library",
            assetPath = "scores/ode_to_joy_arranged.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_patchubun_ab",
            title = "Sonata in Ab Major, Op. 18 No. 1",
            composer = "Patchubun",
            genre = "Classical",
            keyLabel = "Ab Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://github.com/musetrainer/library",
            assetPath = "scores/patchubun_sonata_ab.musicxml"
        ),
        OnlineSheetItem(
            id = "studio_sonata_op26",
            title = "Piano Sonata No. 12, Op. 26 (Andante)",
            composer = "Ludwig van Beethoven",
            genre = "Classical",
            keyLabel = "Ab Major",
            sourceName = "Studio Urtext",
            format = OnlineItemFormat.MUSIC_XML,
            downloadUrl = "https://github.com/musetrainer/library",
            assetPath = "scores/sonata_ab_op26.musicxml"
        )
    )

    /**
     * Curated public-domain Mutopia Project ready-to-play MIDI scores.
     * Directory entries resolve directly to .mid files without requiring PDF conversion.
     */
    fun getVerifiedMutopiaCatalog(): List<OnlineSheetItem> = listOf(
        OnlineSheetItem(
            id = "mutopia_fur_elise_midi",
            title = "Für Elise, WoO 59 (Mutopia MIDI)",
            composer = "Ludwig van Beethoven",
            genre = "Classical",
            keyLabel = "A Minor",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BeethovenLv/WoO59/",
            directoryResolveSuffix = ".mid",
            directoryPreferKeyword = "elise"
        ),
        OnlineSheetItem(
            id = "mutopia_moonlight_midi",
            title = "Moonlight Sonata, Op. 27 No. 2 (Mutopia MIDI)",
            composer = "Ludwig van Beethoven",
            genre = "Classical",
            keyLabel = "C# Minor",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BeethovenLv/O27/",
            directoryResolveSuffix = ".mid",
            directoryPreferKeyword = "moonlight"
        ),
        OnlineSheetItem(
            id = "mutopia_bwv846_midi",
            title = "Prelude in C Major, BWV 846 (Mutopia MIDI)",
            composer = "Johann Sebastian Bach",
            genre = "Classical",
            keyLabel = "C Major",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BachJS/BWV846/",
            directoryResolveSuffix = ".mid"
        ),
        OnlineSheetItem(
            id = "mutopia_minuet_g_midi",
            title = "Minuet in G Major, BWV Anh. 114 (Mutopia MIDI)",
            composer = "Christian Petzold / J.S. Bach",
            genre = "Classical",
            keyLabel = "G Major",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/BachJS/BWVAnh114/",
            directoryResolveSuffix = ".mid"
        ),
        OnlineSheetItem(
            id = "mutopia_chopin_nocturne_midi",
            title = "Nocturne, Op. 9 No. 2 (Mutopia MIDI)",
            composer = "Frédéric Chopin",
            genre = "Classical",
            keyLabel = "Eb Major",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/ChopinFF/O9/",
            directoryResolveSuffix = ".mid"
        ),
        OnlineSheetItem(
            id = "mutopia_satie_gymnopedie_midi",
            title = "Gymnopédie (Mutopia MIDI)",
            composer = "Erik Satie",
            genre = "Ballads",
            keyLabel = "D / C Major",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/SatieE/",
            directoryResolveSuffix = ".mid",
            directoryPreferKeyword = "gymnopedie"
        ),
        OnlineSheetItem(
            id = "mutopia_mozart_turkish_midi",
            title = "Sonata K. 331 / Alla Turca (Mutopia MIDI)",
            composer = "Wolfgang Amadeus Mozart",
            genre = "Classical",
            keyLabel = "A Major/Minor",
            sourceName = "Mutopia Project",
            format = OnlineItemFormat.MIDI,
            downloadUrl = "https://www.mutopiaproject.org/ftp/MozartWA/KV331/",
            directoryResolveSuffix = ".mid"
        )
    )

    fun getReadyCatalog(): List<OnlineSheetItem> =
        getStudioRepertoireCatalog() + getVerifiedMutopiaCatalog()

    suspend fun fetchLiveCatalog(): List<OnlineSheetItem> = withContext(Dispatchers.IO) {
        val base = getReadyCatalog().toMutableList()
        val githubItems = fetchMusetrainerTree()
        base.addAll(githubItems)
        base
    }

    private fun fetchMusetrainerTree(): List<OnlineSheetItem> {
        var lastError: Throwable? = null
        for ((treeApi, rawBase) in MUSETRAINER_TREE_APIS) {
            try {
                val jsonBytes = downloadBytesWithRedirects(treeApi, maxBytes = 6 * 1024 * 1024)
                val root = JSONObject(jsonBytes.toString(Charsets.UTF_8))
                val tree = root.optJSONArray("tree") ?: continue
                val paths = mutableListOf<String>()
                for (i in 0 until tree.length()) {
                    val obj = tree.optJSONObject(i) ?: continue
                    if (obj.optString("type") == "blob") {
                        val path = obj.optString("path")
                        if (path.isNotBlank()) paths.add(path)
                    }
                }
                val parsed = buildGitHubItemsFromPaths(paths, rawBase)
                if (parsed.isNotEmpty()) return parsed
            } catch (e: Throwable) {
                lastError = e
            }
        }

        // Fallback if GitHub REST API is rate-limited (HTTP 403/429): parse HTML repository page
        try {
            val html = downloadBytesWithRedirects(MUSETRAINER_HTML_HOME, maxBytes = 3 * 1024 * 1024)
                .toString(Charsets.UTF_8)
            val paths = extractScorePathsFromGitHubHtml(html)
            val parsed = buildGitHubItemsFromPaths(paths, MUSETRAINER_TREE_APIS.first().second)
            if (parsed.isNotEmpty()) return parsed
        } catch (e: Throwable) {
            lastError = e
        }

        if (lastError != null) throw lastError
        return emptyList()
    }

    internal fun extractScorePathsFromGitHubHtml(html: String): List<String> {
        val out = LinkedHashSet<String>()
        val blobRegex = Regex("""/musetrainer/library/blob/(?:master|main)/([^"'?#<>]+)""", RegexOption.IGNORE_CASE)
        blobRegex.findAll(html).forEach { m ->
            val decoded = runCatching { java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") }
                .getOrDefault(m.groupValues[1])
            if (isSupportedScoreExtension(decoded)) out.add(decoded)
        }
        val pathJsonRegex = Regex(""""path"\s*:\s*"([^"]+\.(?:mxl|musicxml|xml|mid|midi))"""", RegexOption.IGNORE_CASE)
        pathJsonRegex.findAll(html).forEach { m ->
            val p = m.groupValues[1]
            if (isSupportedScoreExtension(p)) out.add(p)
        }
        return out.toList()
    }

    private fun isSupportedScoreExtension(path: String): Boolean {
        val lower = path.lowercase()
        return (lower.endsWith(".mxl") ||
            lower.endsWith(".musicxml") ||
            lower.endsWith(".xml") ||
            lower.endsWith(".mid") ||
            lower.endsWith(".midi")) &&
            !lower.contains("readme") &&
            !lower.startsWith(".")
    }

    private fun buildGitHubItemsFromPaths(paths: List<String>, rawBase: String): List<OnlineSheetItem> {
        val results = mutableListOf<OnlineSheetItem>()
        for ((idx, path) in paths.withIndex()) {
            val lower = path.lowercase()
            if (lower.contains("readme") || lower.startsWith(".")) continue
            val format = when {
                lower.endsWith(".mxl") || lower.endsWith(".musicxml") || lower.endsWith(".xml") -> OnlineItemFormat.MUSIC_XML
                lower.endsWith(".mid") || lower.endsWith(".midi") -> OnlineItemFormat.MIDI
                else -> null
            } ?: continue

            val parts = path.split('/').filter { it.isNotBlank() }
            val rawName = parts.lastOrNull()?.substringBeforeLast('.') ?: continue
            val cleanTitle = rawName.replace('_', ' ').replace('-', ' ').trim()
                .replace(Regex("\\s+"), " ")
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

            val composer = if (parts.size >= 2) {
                parts[parts.size - 2].replace('_', ' ').replace('-', ' ').trim()
                    .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            } else {
                "Public Domain"
            }

            val encodedPath = parts.joinToString("/") { segment ->
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }

            results.add(
                OnlineSheetItem(
                    id = "gh_${idx}_${path.hashCode()}",
                    title = cleanTitle,
                    composer = composer,
                    genre = if (lower.contains("jazz")) "Piano Arrangements" else "Classical",
                    keyLabel = format.label,
                    sourceName = "GitHub (musetrainer)",
                    format = format,
                    downloadUrl = "$rawBase$encodedPath"
                )
            )
            if (results.size >= 400) break
        }
        return results
    }

    suspend fun downloadItemBytes(
        item: OnlineSheetItem,
        context: Context? = null
    ): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val bundledPath = item.assetPath
        if (!bundledPath.isNullOrBlank() && context != null) {
            val bytes = context.assets.open(bundledPath).use { it.readBytes() }
            val fileName = bundledPath.substringAfterLast('/').ifBlank { "${item.title}.musicxml" }
            return@withContext bytes to fileName
        }

        val targetUrl = if (item.directoryResolveSuffix != null) {
            resolveFirstFileInDirectory(
                dirUrl = item.downloadUrl,
                suffix = item.directoryResolveSuffix,
                preferKeyword = item.directoryPreferKeyword
            )
        } else {
            item.downloadUrl
        }
        val bytes = downloadBytesWithRedirects(targetUrl)
        validateDownloadedPayload(bytes, item.format, targetUrl)
        val fileName = targetUrl.substringAfterLast('/').substringBefore('?').ifBlank {
            val ext = when (item.format) {
                OnlineItemFormat.MIDI -> "mid"
                OnlineItemFormat.MUSIC_XML -> "musicxml"
            }
            "${item.title}.$ext"
        }
        bytes to fileName
    }

    suspend fun downloadCustomUrlBytes(rawUrl: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        require(trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            "URL phải bắt đầu bằng https:// hoặc http://"
        }
        val bytes = downloadBytesWithRedirects(trimmed)
        if (looksLikeHtmlPage(bytes)) {
            throw IllegalStateException("Link trả về trang web HTML chứ không phải tệp PDF, MIDI hoặc MusicXML trực tiếp.")
        }
        val fileName = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "downloaded_sheet" }
        bytes to fileName
    }

    private fun validateDownloadedPayload(bytes: ByteArray, format: OnlineItemFormat, url: String) {
        if (bytes.isEmpty()) {
            throw IllegalStateException("Tệp tải về rỗng ($url).")
        }
        if (looksLikeHtmlPage(bytes)) {
            throw IllegalStateException("Máy chủ trả về trang web lỗi thay vì tệp ${format.label}.")
        }
        when (format) {
            OnlineItemFormat.MIDI -> {
                val head = bytes.copyOfRange(0, bytes.size.coerceAtMost(256)).toString(Charsets.US_ASCII)
                if (!head.startsWith("MThd") && !(head.startsWith("RIFF") && head.contains("MThd"))) {
                    throw IllegalStateException("Dữ liệu tải về không phải tệp MIDI hợp lệ.")
                }
            }
            OnlineItemFormat.MUSIC_XML -> Unit
        }
    }

    private fun looksLikeHtmlPage(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, bytes.size.coerceAtMost(512))
            .toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase()
        return head.startsWith("<!doctype html") ||
            head.startsWith("<html") ||
            head.contains("<head>")
    }

    private fun resolveFirstFileInDirectory(
        dirUrl: String,
        suffix: String,
        preferKeyword: String? = null
    ): String {
        val queue = ArrayDeque<Pair<String, Int>>()
        val visited = HashSet<String>()
        queue.add(dirUrl to 0)

        var dirsInspected = 0
        while (queue.isNotEmpty() && dirsInspected < 12) {
            val (currentUrl, depth) = queue.removeFirst()
            if (!visited.add(currentUrl)) continue
            dirsInspected++

            val html = runCatching {
                downloadBytesWithRedirects(currentUrl, maxBytes = 2 * 1024 * 1024).toString(Charsets.UTF_8)
            }.getOrNull() ?: continue

            val directMatch = extractPreferredFileUrlFromHtml(currentUrl, html, suffix, preferKeyword)
            if (directMatch != null) return directMatch

            if (depth < 2) {
                val subDirs = extractChildDirectoryUrls(currentUrl, html, preferKeyword)
                subDirs.forEach { sub ->
                    if (!visited.contains(sub)) {
                        queue.addLast(sub to (depth + 1))
                    }
                }
            }
        }
        throw IllegalStateException("Không tìm thấy tệp $suffix hợp lệ trong thư mục $dirUrl")
    }

    internal fun extractPreferredFileUrlFromHtml(
        baseUrl: String,
        html: String,
        suffix: String,
        preferKeyword: String? = null
    ): String? {
        val hrefRegex = Regex("""href\s*=\s*["']([^"'#?]+)["']""", RegexOption.IGNORE_CASE)
        val allLinks = hrefRegex.findAll(html).map { it.groupValues[1] }.toList()
        val acceptableSuffixes = if (suffix.equals(".mid", ignoreCase = true)) {
            listOf(".mid", ".midi")
        } else {
            listOf(suffix)
        }
        val candidates = allLinks.filter { link ->
            acceptableSuffixes.any { s -> link.endsWith(s, ignoreCase = true) }
        }
        if (candidates.isEmpty()) return null

        val chosen = if (!preferKeyword.isNullOrBlank()) {
            candidates.firstOrNull { it.contains(preferKeyword, ignoreCase = true) && it.endsWith("-a4$suffix", ignoreCase = true) }
                ?: candidates.firstOrNull { it.contains(preferKeyword, ignoreCase = true) && it.endsWith("-let$suffix", ignoreCase = true) }
                ?: candidates.firstOrNull { it.contains(preferKeyword, ignoreCase = true) }
        } else {
            null
        } ?: candidates.firstOrNull { it.endsWith("-a4$suffix", ignoreCase = true) }
            ?: candidates.firstOrNull { it.endsWith("-let$suffix", ignoreCase = true) }
            ?: candidates.first()

        return URL(URL(baseUrl), chosen).toString()
    }

    internal fun extractChildDirectoryUrls(
        baseUrl: String,
        html: String,
        preferKeyword: String? = null
    ): List<String> {
        val hrefRegex = Regex("""href\s*=\s*["']([^"'#?]+/)["']""", RegexOption.IGNORE_CASE)
        val rawDirs = hrefRegex.findAll(html)
            .map { it.groupValues[1] }
            .filter { href ->
                !href.startsWith("/") &&
                    !href.startsWith("../") &&
                    !href.startsWith("./") &&
                    !href.contains("://") &&
                    href.isNotBlank()
            }
            .distinct()
            .toList()

        val ordered = if (!preferKeyword.isNullOrBlank()) {
            val matched = rawDirs.filter { it.contains(preferKeyword, ignoreCase = true) }
            val rest = rawDirs.filterNot { it.contains(preferKeyword, ignoreCase = true) }
            matched + rest
        } else {
            rawDirs
        }

        val base = URL(baseUrl)
        return ordered.take(8).map { URL(base, it).toString() }
    }

    private fun downloadBytesWithRedirects(urlString: String, maxBytes: Int = 25 * 1024 * 1024): ByteArray {
        var current = urlString
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect ($code) without Location header")
                    current = URL(URL(current), loc).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code while downloading sheet")
                }
                val stream = conn.inputStream
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalStateException("File exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB)")
                    }
                    out.write(buf, 0, read)
                }
                return out.toByteArray()
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects downloading URL")
    }
}
