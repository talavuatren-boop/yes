package com.example.music.omr

import android.content.Context
import com.example.music.xml.MusicXmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Zero-dependency HTTP client talking strictly to a user-configured, self-hosted
 * `omr-backend` instance (no paid APIs, no cloud SaaS, no hardcoded endpoints).
 *
 * Uses JDK HttpURLConnection so APK stays lean and Play Creator Program compliant.
 */
class MultiEngineBackendClient(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences("piano_studio_omr", Context.MODE_PRIVATE)
    }

    fun getConfiguredBackendUrl(): String {
        val saved = prefs.getString(KEY_BACKEND_URL, "").orEmpty().trim()
        return saved.trimEnd('/')
    }

    fun setConfiguredBackendUrl(rawUrl: String) {
        val cleaned = rawUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_BACKEND_URL).apply()
            return
        }
        val valid = cleaned.startsWith("http://") || cleaned.startsWith("https://")
        require(valid) { "Server URL must start with http:// or https://" }
        prefs.edit().putString(KEY_BACKEND_URL, cleaned).apply()
    }

    suspend fun fetchEngineStatuses(): List<EngineHealthInfo> = withContext(Dispatchers.IO) {
        val baseUrl = getConfiguredBackendUrl()
        if (baseUrl.isBlank()) {
            return@withContext listOf(
                EngineHealthInfo(OmrEngineId.SCORE_READER, true, "On-Device engine ready (backend not set)"),
                EngineHealthInfo(OmrEngineId.AUDIVERIS, false, "Self-hosted backend not configured"),
                EngineHealthInfo(OmrEngineId.CLARITY_OMR, false, "Self-hosted backend not configured")
            )
        }
        runCatching {
            val conn = (URL("$baseUrl/api/v1/engines").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 5_000
            }
            try {
                if (conn.responseCode !in 200..299) {
                    error("HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
                val arr = JSONObject(body).optJSONArray("engines") ?: error("Invalid engines payload")
                val byId = mutableMapOf<OmrEngineId, EngineHealthInfo>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = OmrEngineId.fromApiKey(obj.optString("id")) ?: continue
                    byId[id] = EngineHealthInfo(
                        engine = id,
                        available = obj.optBoolean("available", false),
                        detail = obj.optString("detail", "unknown")
                    )
                }
                OmrEngineId.entries.map { id ->
                    byId[id] ?: EngineHealthInfo(id, false, "Not reported by server")
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            listOf(
                EngineHealthInfo(OmrEngineId.SCORE_READER, true, "On-Device fallback ready (server offline)"),
                EngineHealthInfo(OmrEngineId.AUDIVERIS, false, "Server unreachable: ${err.message ?: "error"}"),
                EngineHealthInfo(OmrEngineId.CLARITY_OMR, false, "Server unreachable: ${err.message ?: "error"}")
            )
        }
    }

    suspend fun transcribeFile(
        file: File,
        title: String
    ): List<EngineTranscriptionResult> = withContext(Dispatchers.IO) {
        val baseUrl = getConfiguredBackendUrl()
        if (baseUrl.isBlank()) {
            return@withContext emptyList()
        }
        val boundary = "----PianoStudioOMR${UUID.randomUUID().toString().replace("-", "")}"
        val mime = when (file.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "application/octet-stream"
        }
        val conn = (URL("$baseUrl/api/v1/transcribe").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 190_000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        try {
            DataOutputStream(conn.outputStream).use { out ->
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\n")
                out.writeBytes("Content-Type: $mime\r\n\r\n")
                file.inputStream().use { input -> input.copyTo(out, bufferSize = 16 * 1024) }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use(BufferedReader::readText) }.orEmpty()
            if (code !in 200..299) {
                return@withContext OmrEngineId.entries.map { id ->
                    EngineTranscriptionResult(
                        engine = id,
                        status = EngineRunStatus.ERROR,
                        errorMessage = "Backend HTTP $code: ${body.take(180)}"
                    )
                }
            }
            val root = JSONObject(body)
            val arr = root.optJSONArray("engines") ?: return@withContext emptyList()
            val out = mutableListOf<EngineTranscriptionResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val engine = OmrEngineId.fromApiKey(obj.optString("id")) ?: continue
                val statusStr = obj.optString("status", "unavailable").lowercase()
                val elapsedMs = obj.optLong("elapsed_ms", 0L)
                val rawXml = obj.optString("musicxml", "").takeIf { it.isNotBlank() }
                val errMsg = obj.optString("error", "").takeIf { it.isNotBlank() }
                if (statusStr == "ok" && rawXml != null) {
                    val parsed = runCatching {
                        MusicXmlParser.parseXmlString(rawXml, title)
                    }.getOrNull()
                    if (parsed != null) {
                        out.add(
                            EngineTranscriptionResult(
                                engine = engine,
                                status = EngineRunStatus.OK,
                                elapsedMs = elapsedMs,
                                score = parsed,
                                rawMusicXml = rawXml
                            )
                        )
                    } else {
                        out.add(
                            EngineTranscriptionResult(
                                engine = engine,
                                status = EngineRunStatus.ERROR,
                                elapsedMs = elapsedMs,
                                errorMessage = "Returned MusicXML failed parser validation."
                            )
                        )
                    }
                } else {
                    out.add(
                        EngineTranscriptionResult(
                            engine = engine,
                            status = when (statusStr) {
                                "unavailable" -> EngineRunStatus.UNAVAILABLE
                                "not_configured" -> EngineRunStatus.NOT_CONFIGURED
                                else -> EngineRunStatus.ERROR
                            },
                            elapsedMs = elapsedMs,
                            errorMessage = errMsg ?: "Engine $statusStr"
                        )
                    )
                }
            }
            out
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val KEY_BACKEND_URL = "omr_backend_url"
    }
}
