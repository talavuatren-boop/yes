package ai.models

import ai.config.AiTransConfig
import ai.core.music_data.CanonicalScore
import ai.core.music_data.CanonicalSourceKind
import ai.core.music_data.EngineExecutionSummary
import ai.core.musicxml.AiMusicXmlParser
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ExternalEngineOutcome(
    val summary: EngineExecutionSummary,
    val score: CanonicalScore? = null
)

/**
 * Isolated HTTP adapter communicating with self-hosted `omr-backend` workers
 * (Score Reader oemer MIT, Audiveris AGPL-3.0, Clarity-OMR GPL-3.0).
 * Honestly reports NOT_CONFIGURED or UNAVAILABLE — never fabricates engine predictions.
 */
class ExternalOmrClient(private val config: AiTransConfig) {

    fun runAllConfigured(file: File, title: String): List<ExternalEngineOutcome> {
        val externalModels = listOf(
            OmrModelRegistry.OEMER_SCORE_READER,
            OmrModelRegistry.AUDIVERIS,
            OmrModelRegistry.CLARITY_OMR
        )
        if (!config.isExternalBackendConfigured) {
            return externalModels.map { m ->
                ExternalEngineOutcome(
                    summary = EngineExecutionSummary(
                        engineId = m.id,
                        displayName = m.displayName,
                        license = m.license,
                        status = "NOT_CONFIGURED",
                        detail = "Self-hosted backend URL not configured"
                    )
                )
            }
        }

        val boundary = "----AiTransBoundary${System.currentTimeMillis()}"
        val endpoint = config.omrBackendUrl.trimEnd('/') + "/v1/transcribe"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection)
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = config.httpConnectTimeoutMs
            conn.readTimeout = config.httpReadTimeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")

            DataOutputStream(conn.outputStream).use { dos ->
                dos.writeBytes("--$boundary\r\n")
                dos.writeBytes("""Content-Disposition: form-data; name="title"""" + "\r\n\r\n")
                dos.writeBytes("$title\r\n")
                dos.writeBytes("--$boundary\r\n")
                dos.writeBytes("""Content-Disposition: form-data; name="file"; filename="${file.name}"""" + "\r\n")
                dos.writeBytes("Content-Type: application/octet-stream\r\n\r\n")
                dos.write(file.readBytes())
                dos.writeBytes("\r\n--$boundary--\r\n")
                dos.flush()
            }

            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299 || body.isBlank()) {
                return externalModels.map { m ->
                    ExternalEngineOutcome(
                        EngineExecutionSummary(m.id, m.displayName, m.license, "UNAVAILABLE", detail = "HTTP $code")
                    )
                }
            }

            val json = JSONObject(body)
            val enginesObj = json.optJSONObject("engines") ?: JSONObject()
            externalModels.map { m ->
                val item = enginesObj.optJSONObject(m.id)
                    ?: return@map ExternalEngineOutcome(
                        EngineExecutionSummary(m.id, m.displayName, m.license, "UNAVAILABLE", detail = "Missing in backend response")
                    )
                val status = item.optString("status", "UNAVAILABLE").uppercase()
                val elapsed = item.optLong("elapsed_ms", 0L)
                val xml = item.optString("musicxml", "")
                if (status == "OK" && xml.isNotBlank()) {
                    val parsed = runCatching {
                        AiMusicXmlParser.parseXmlString(xml, title, sourceKind = CanonicalSourceKind.PDF_SCANNED)
                            .copy(sourceEngine = m.displayName)
                    }.getOrNull()
                    if (parsed != null) {
                        ExternalEngineOutcome(
                            EngineExecutionSummary(m.id, m.displayName, m.license, "OK", elapsed, "${parsed.measures.size} bars"),
                            score = parsed
                        )
                    } else {
                        ExternalEngineOutcome(
                            EngineExecutionSummary(m.id, m.displayName, m.license, "ERROR", elapsed, "Invalid MusicXML returned")
                        )
                    }
                } else {
                    ExternalEngineOutcome(
                        EngineExecutionSummary(m.id, m.displayName, m.license, status, elapsed, item.optString("error", ""))
                    )
                }
            }
        } catch (t: Throwable) {
            externalModels.map { m ->
                ExternalEngineOutcome(
                    EngineExecutionSummary(m.id, m.displayName, m.license, "UNAVAILABLE", detail = t.message ?: "Network error")
                )
            }
        } finally {
            conn.disconnect()
        }
    }
}
