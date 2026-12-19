package ai.models

import ai.config.AiTransConfig
import ai.core.music_data.CanonicalScore
import ai.core.music_data.CanonicalSourceKind
import ai.core.music_data.EngineExecutionSummary
import ai.core.musicxml.AiMusicXmlParser
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class ExternalEngineOutcome(
    val summary: EngineExecutionSummary,
    val score: CanonicalScore? = null,
    val rawMusicXml: String? = null
)

data class BackendHealthResult(
    val reachable: Boolean,
    val anyEngineReady: Boolean,
    val engines: List<EngineExecutionSummary>,
    val error: String? = null,
    val agplSourceUrl: String? = null
)

/**
 * Pure-JVM / Android HTTP client matching `omr-backend/app/main.py` contract exactly:
 * - Primary path: async submit-and-poll (`POST /api/v1/jobs` -> `GET /api/v1/jobs/{job_id}`)
 * - Sync fallback: `POST /api/v1/transcribe` (for older servers returning 404/405 on /jobs)
 * - Deep health check: `GET /api/v1/health/deep` (actually exercises worker `/run` endpoint!)
 * - Parses `"engines"` as BOTH JSON array (current schema) and JSON object (legacy schema)
 * - Normalizes engine IDs (`audiveris`, `homr`, `score_reader`/`oemer`, `clarity_omr`)
 * - Uses a tiny zero-dependency JSON parser so it runs cleanly in both Android and JVM unit tests.
 */
class ExternalOmrClient(private val config: AiTransConfig) {

    private fun configuredModels(): List<OmrModelDescriptor> = buildList {
        add(OmrModelRegistry.AUDIVERIS)
        if (config.enableOptionalHomr) add(OmrModelRegistry.HOMR)
        if (config.enableOptionalOemer) add(OmrModelRegistry.OEMER_SCORE_READER)
        if (config.enableExperimentalClarityOmr) add(OmrModelRegistry.CLARITY_OMR)
    }

    private fun canonicalizeEngineId(rawId: String?): String? = when (rawId?.lowercase()?.trim()) {
        "audiveris" -> "audiveris"
        "homr" -> "homr"
        "score_reader", "oemer" -> "score_reader"
        "clarity_omr", "clarity" -> "clarity_omr"
        else -> null
    }

    fun checkHealth(probeTranscribe: Boolean = true): BackendHealthResult {
        val models = configuredModels()
        if (!config.isExternalBackendConfigured) {
            return BackendHealthResult(
                reachable = false,
                anyEngineReady = false,
                engines = models.map {
                    EngineExecutionSummary(it.id, it.displayName, it.license, "NOT_CONFIGURED", detail = "Self-hosted OMR server URL not configured")
                },
                error = "Self-hosted OMR server URL not configured."
            )
        }
        val base = config.omrBackendUrl.trim().trimEnd('/')
        val primaryPath = if (probeTranscribe) "/api/v1/health/deep" else "/api/v1/engines"
        val res = httpGet("$base$primaryPath", connectMs = config.httpConnectTimeoutMs, readMs = 35_000)
        val (code, body) = if (res.first == 404 && probeTranscribe) {
            // Fallback to /api/v1/engines?probe_transcribe=1 if deep health endpoint missing
            httpGet("$base/api/v1/engines?probe_transcribe=1", connectMs = config.httpConnectTimeoutMs, readMs = 35_000)
        } else res

        if (code == 0 || body.isBlank()) {
            val errMsg = body.ifBlank { "Server unreachable at $base" }
            return BackendHealthResult(
                reachable = false,
                anyEngineReady = false,
                engines = models.map {
                    EngineExecutionSummary(it.id, it.displayName, it.license, "UNAVAILABLE", detail = errMsg)
                },
                error = errMsg
            )
        }
        val parsed = runCatching { MiniJson.parse(body) as? Map<*, *> }.getOrNull()
            ?: return BackendHealthResult(
                reachable = true,
                anyEngineReady = false,
                engines = models.map {
                    EngineExecutionSummary(it.id, it.displayName, it.license, "ERROR", detail = "HTTP $code invalid JSON response")
                },
                error = "HTTP $code invalid JSON from $base$primaryPath"
            )

        val arr = parsed["engines"] as? List<*>
        val byId = mutableMapOf<String, EngineExecutionSummary>()
        arr?.forEach { entry ->
            val obj = entry as? Map<*, *> ?: return@forEach
            val cid = canonicalizeEngineId(obj["id"] as? String) ?: return@forEach
            val desc = OmrModelRegistry.ALL_MODELS.firstOrNull { it.id == cid } ?: return@forEach
            val available = obj["available"] == true
            val enabled = obj["enabled"] != false
            val detail = (obj["detail"] as? String).orEmpty().ifBlank {
                if (available) "ready" else if (!enabled) "disabled" else "unavailable"
            }
            byId[cid] = EngineExecutionSummary(
                engineId = cid,
                displayName = desc.displayName,
                license = desc.license,
                status = when {
                    available -> "OK"
                    !enabled -> "DISABLED"
                    else -> "UNAVAILABLE"
                },
                detail = detail
            )
        }
        val summaries = models.map { m ->
            byId[m.id] ?: EngineExecutionSummary(m.id, m.displayName, m.license, "UNAVAILABLE", detail = "Not reported by server (HTTP $code)")
        }
        val anyReady = summaries.any { it.status == "OK" }
        val agplUrl = parsed["agpl_source_url"] as? String
        return BackendHealthResult(
            reachable = true,
            anyEngineReady = anyReady,
            engines = summaries,
            error = if (!anyReady && code !in 200..299) "HTTP $code: no engines ready" else null,
            agplSourceUrl = agplUrl
        )
    }

    fun runAllConfigured(
        file: File,
        title: String,
        sourceKind: CanonicalSourceKind = CanonicalSourceKind.PDF_SCANNED,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): List<ExternalEngineOutcome> {
        val externalModels = configuredModels()
        if (!config.isExternalBackendConfigured) {
            return externalModels.map { m ->
                ExternalEngineOutcome(
                    summary = EngineExecutionSummary(
                        engineId = m.id,
                        displayName = m.displayName,
                        license = m.license,
                        status = "NOT_CONFIGURED",
                        detail = "Self-hosted backend URL not configured (Audiveris offline)"
                    )
                )
            }
        }

        val base = config.omrBackendUrl.trim().trimEnd('/')
        return try {
            val payloadJson: String = if (config.enableAsyncSubmitPoll) {
                runAsyncSubmitAndPoll(base, file, title, onProgress)
            } else {
                onProgress("Uploading to OMR backend...", 35)
                postMultipart("$base/api/v1/transcribe", file, title).let { (code, body) ->
                    if (code !in 200..299) error("Backend HTTP $code: ${body.take(240)}")
                    body
                }
            }
            parseTranscribePayload(payloadJson, title, sourceKind, externalModels)
        } catch (t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            externalModels.map { m ->
                ExternalEngineOutcome(
                    EngineExecutionSummary(m.id, m.displayName, m.license, "UNAVAILABLE", detail = "Backend error: $msg")
                )
            }
        }
    }

    private fun runAsyncSubmitAndPoll(
        base: String,
        file: File,
        title: String,
        onProgress: (String, Int) -> Unit
    ): String {
        onProgress("Submitting job to self-hosted OMR server...", 26)
        val (submitCode, submitBody) = postMultipart("$base/api/v1/jobs", file, title)
        // Backward compatibility: if server does not expose /api/v1/jobs, fall back to sync /api/v1/transcribe
        if (submitCode == 404 || submitCode == 405) {
            onProgress("Server uses sync mode; waiting for transcription...", 36)
            val (syncCode, syncBody) = postMultipart("$base/api/v1/transcribe", file, title)
            if (syncCode !in 200..299 || syncBody.isBlank()) {
                error("Sync /api/v1/transcribe HTTP $syncCode: ${syncBody.take(240)}")
            }
            return syncBody
        }
        if (submitCode !in 200..299 || submitBody.isBlank()) {
            error("Submit /api/v1/jobs HTTP $submitCode: ${submitBody.take(240)}")
        }
        val submitObj = MiniJson.parse(submitBody) as? Map<*, *>
            ?: error("Invalid JSON from /api/v1/jobs")
        val jobId = (submitObj["job_id"] as? String)?.takeIf { it.isNotBlank() }
            ?: error("Server did not return job_id from /api/v1/jobs")
        val pollPath = (submitObj["poll_url"] as? String)?.takeIf { it.startsWith("/") } ?: "/api/v1/jobs/$jobId"

        val deadline = System.currentTimeMillis() + config.httpJobMaxWaitMs
        while (System.currentTimeMillis() < deadline) {
            val (pollCode, pollBody) = httpGet("$base$pollPath", config.httpConnectTimeoutMs, 20_000)
            if (pollCode !in 200..299 || pollBody.isBlank()) {
                error("Poll $pollPath HTTP $pollCode: ${pollBody.take(200)}")
            }
            val jobObj = MiniJson.parse(pollBody) as? Map<*, *>
                ?: error("Invalid JSON while polling $pollPath")
            val st = (jobObj["status"] as? String)?.lowercase().orEmpty()
            val progress = ((jobObj["progress"] as? Number)?.toInt() ?: 35).coerceIn(10, 99)
            val stage = (jobObj["stage"] as? String)?.takeIf { it.isNotBlank() } ?: "Running OMR ($st)..."
            onProgress(stage, 25 + (progress * 0.55).toInt())

            when (st) {
                "done", "completed" -> return pollBody
                "failed", "error", "cancelled" -> {
                    val err = (jobObj["error"] as? String)?.takeIf { it.isNotBlank() } ?: "Job $st"
                    // Still return pollBody if partial engines array exists so per-engine errors display honestly
                    if ((jobObj["engines"] as? List<*>)?.isNotEmpty() == true) return pollBody
                    error(err)
                }
            }
            Thread.sleep(config.httpPollIntervalMs.coerceAtLeast(100L))
        }
        error("OMR job $jobId timed out after ${config.httpJobMaxWaitMs / 1000}s")
    }

    internal fun parseTranscribePayload(
        body: String,
        title: String,
        sourceKind: CanonicalSourceKind,
        expectedModels: List<OmrModelDescriptor> = configuredModels()
    ): List<ExternalEngineOutcome> {
        val root = MiniJson.parse(body) as? Map<*, *>
            ?: return expectedModels.map { m ->
                ExternalEngineOutcome(EngineExecutionSummary(m.id, m.displayName, m.license, "ERROR", detail = "Invalid JSON envelope"))
            }

        val engineItems = mutableMapOf<String, Map<*, *>>()
        when (val rawEngines = root["engines"]) {
            is List<*> -> {
                rawEngines.forEach { el ->
                    val obj = el as? Map<*, *> ?: return@forEach
                    val cid = canonicalizeEngineId(obj["id"] as? String ?: obj["engine"] as? String) ?: return@forEach
                    engineItems[cid] = obj
                }
            }
            is Map<*, *> -> {
                rawEngines.forEach { (k, v) ->
                    val cid = canonicalizeEngineId(k as? String) ?: return@forEach
                    val obj = v as? Map<*, *> ?: return@forEach
                    engineItems[cid] = obj
                }
            }
        }

        // Preserve any extra engine returned by backend even if not listed in default config
        val allIds = (expectedModels.map { it.id } + engineItems.keys).distinct()
        return allIds.map { cid ->
            val desc = OmrModelRegistry.ALL_MODELS.firstOrNull { it.id == cid }
                ?: OmrModelDescriptor(cid, cid, "External", "See server /api/v1/licenses", "HTTP", "", false, "")
            val item = engineItems[cid]
                ?: return@map ExternalEngineOutcome(
                    EngineExecutionSummary(desc.id, desc.displayName, desc.license, "UNAVAILABLE", detail = "Missing in backend response")
                )
            val status = ((item["status"] as? String) ?: "UNAVAILABLE").uppercase()
            val elapsed = (item["elapsed_ms"] as? Number)?.toLong() ?: 0L
            val xml = (item["musicxml"] as? String).orEmpty()
            val errMsg = (item["error"] as? String).orEmpty()
            if (status == "OK" && xml.isNotBlank()) {
                val parsed = runCatching {
                    AiMusicXmlParser.parseXmlString(xml, title, sourceKind = sourceKind)
                        .copy(sourceEngine = desc.displayName)
                }.getOrNull()
                if (parsed != null && parsed.measures.isNotEmpty()) {
                    ExternalEngineOutcome(
                        summary = EngineExecutionSummary(desc.id, desc.displayName, desc.license, "OK", elapsed, "${parsed.measures.size} bars, ${parsed.soundingNoteCount} notes"),
                        score = parsed,
                        rawMusicXml = xml
                    )
                } else {
                    ExternalEngineOutcome(
                        EngineExecutionSummary(desc.id, desc.displayName, desc.license, "ERROR", elapsed, "Invalid or empty MusicXML returned")
                    )
                }
            } else {
                ExternalEngineOutcome(
                    EngineExecutionSummary(desc.id, desc.displayName, desc.license, status, elapsed, errMsg.ifBlank { "Engine returned $status" })
                )
            }
        }
    }

    private fun httpGet(url: String, connectMs: Int, readMs: Int): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = connectMs
            conn.readTimeout = readMs
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use(BufferedReader::readText) }.orEmpty()
            code to text
        } catch (t: Throwable) {
            0 to (t.message ?: t.javaClass.simpleName)
        } finally {
            conn.disconnect()
        }
    }

    private fun postMultipart(url: String, file: File, title: String): Pair<Int, String> {
        val boundary = "----AiTransBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val mime = when (file.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "application/octet-stream"
        }
        val conn = (URL(url).openConnection() as HttpURLConnection)
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = config.httpConnectTimeoutMs
            conn.readTimeout = config.httpReadTimeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            DataOutputStream(conn.outputStream).use { dos ->
                dos.writeBytes("--$boundary\r\n")
                dos.writeBytes("""Content-Disposition: form-data; name="title"""" + "\r\n\r\n")
                dos.write(title.toByteArray(Charsets.UTF_8))
                dos.writeBytes("\r\n--$boundary\r\n")
                dos.writeBytes("""Content-Disposition: form-data; name="file"; filename="${file.name}"""" + "\r\n")
                dos.writeBytes("Content-Type: $mime\r\n\r\n")
                file.inputStream().use { it.copyTo(dos, bufferSize = 16 * 1024) }
                dos.writeBytes("\r\n--$boundary--\r\n")
                dos.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use(BufferedReader::readText) }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Minimal pure-Kotlin RFC 8259 JSON parser (zero external/Android stub dependencies).
 */
internal object MiniJson {
    fun parse(input: String): Any? {
        val p = Parser(input)
        val v = p.readValue()
        return v
    }

    private class Parser(private val s: String) {
        private var i = 0

        private fun skipWs() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun readValue(): Any? {
            skipWs()
            if (i >= s.length) error("Unexpected end of JSON")
            return when (s[i]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            i++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (i < s.length && s[i] == '}') { i++; return map }
            while (i < s.length) {
                skipWs()
                val key = readString()
                skipWs()
                if (i >= s.length || s[i] != ':') error("Expected ':' in JSON object at $i")
                i++
                map[key] = readValue()
                skipWs()
                when {
                    i < s.length && s[i] == ',' -> i++
                    i < s.length && s[i] == '}' -> { i++; return map }
                    else -> error("Expected ',' or '}' in JSON object at $i")
                }
            }
            error("Unterminated JSON object")
        }

        private fun readArray(): List<Any?> {
            i++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (i < s.length && s[i] == ']') { i++; return list }
            while (i < s.length) {
                list.add(readValue())
                skipWs()
                when {
                    i < s.length && s[i] == ',' -> i++
                    i < s.length && s[i] == ']' -> { i++; return list }
                    else -> error("Expected ',' or ']' in JSON array at $i")
                }
            }
            error("Unterminated JSON array")
        }

        private fun readString(): String {
            if (i >= s.length || s[i] != '"') error("Expected '\"' at $i")
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val ch = s[i++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) error("Unterminated escape")
                        when (val esc = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(i, (i + 4).coerceAtMost(s.length))
                                sb.append(hex.toInt(16).toChar())
                                i += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated JSON string")
        }

        private fun readNumber(): Number {
            val start = i
            while (i < s.length && s[i] in "-+.eE0123456789") i++
            val tok = s.substring(start, i)
            return if (tok.contains('.') || tok.contains('e') || tok.contains('E')) {
                tok.toDouble()
            } else {
                tok.toLong()
            }
        }

        private fun expect(lit: String) {
            if (!s.startsWith(lit, i)) error("Expected '$lit' at $i")
            i += lit.length
        }
    }
}
