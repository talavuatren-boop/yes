package com.example.music.omr

import android.content.Context
import ai.config.AiTransConfig
import ai.models.ExternalOmrClient
import com.example.music.xml.MusicXmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Self-hosted HTTP client wrapper talking strictly to a user-configured `omr-backend`
 * (Audiveris 5.11.0 primary, optional homr/oemer). Never reports offline heuristic CV
 * as a "ready" neural engine.
 */
class MultiEngineBackendClient(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences("piano_studio_omr", Context.MODE_PRIVATE)
    }

    fun getConfiguredBackendUrl(): String =
        prefs.getString(KEY_BACKEND_URL, "").orEmpty().trim().trimEnd('/')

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
                EngineHealthInfo(OmrEngineId.AUDIVERIS, false, "Server not configured — set Docker URL for accurate OMR"),
                EngineHealthInfo(OmrEngineId.HOMR, false, "Optional photo engine (requires --profile photos)"),
                EngineHealthInfo(OmrEngineId.SCORE_READER, false, "Offline Draft CV fallback only (NOT a trained model)", isOfflineDraftOnly = true),
                EngineHealthInfo(OmrEngineId.CLARITY_OMR, false, "Experimental — disabled by default (terms unverified)")
            )
        }
        val client = ExternalOmrClient(AiTransConfig(omrBackendUrl = baseUrl))
        val health = client.checkHealth(probeTranscribe = true)
        val byId = health.engines.associateBy { OmrEngineId.fromApiKey(it.engineId) }
        OmrEngineId.entries.map { id ->
            val sum = byId[id]
            when {
                sum != null -> EngineHealthInfo(
                    engine = id,
                    available = sum.status == "OK",
                    detail = sum.detail.ifBlank { sum.status },
                    isOfflineDraftOnly = false
                )
                id == OmrEngineId.SCORE_READER -> EngineHealthInfo(
                    engine = id,
                    available = false,
                    detail = health.error ?: "Server worker disabled; Offline Draft CV fallback only",
                    isOfflineDraftOnly = true
                )
                id == OmrEngineId.CLARITY_OMR -> EngineHealthInfo(
                    engine = id,
                    available = false,
                    detail = "Experimental — disabled on server"
                )
                else -> EngineHealthInfo(
                    engine = id,
                    available = false,
                    detail = health.error ?: "Not enabled on server"
                )
            }
        }
    }

    suspend fun transcribeFile(
        file: File,
        title: String,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): List<EngineTranscriptionResult> = withContext(Dispatchers.IO) {
        val baseUrl = getConfiguredBackendUrl()
        if (baseUrl.isBlank()) return@withContext emptyList()
        val client = ExternalOmrClient(AiTransConfig(omrBackendUrl = baseUrl))
        val outcomes = client.runAllConfigured(file, title, onProgress = onProgress)
        outcomes.mapNotNull { o ->
            val eng = OmrEngineId.fromApiKey(o.summary.engineId) ?: return@mapNotNull null
            val st = when (o.summary.status.uppercase()) {
                "OK" -> EngineRunStatus.OK
                "NOT_CONFIGURED" -> EngineRunStatus.NOT_CONFIGURED
                "ERROR" -> EngineRunStatus.ERROR
                else -> EngineRunStatus.UNAVAILABLE
            }
            val doc = o.rawMusicXml?.let { xml ->
                runCatching { MusicXmlParser.parseXmlString(xml, title) }.getOrNull()
            }
            EngineTranscriptionResult(
                engine = eng,
                status = if (st == EngineRunStatus.OK && doc == null) EngineRunStatus.ERROR else st,
                elapsedMs = o.summary.elapsedMs,
                score = doc,
                rawMusicXml = o.rawMusicXml,
                errorMessage = if (st != EngineRunStatus.OK) o.summary.detail else if (doc == null) "MusicXML failed app parser validation." else null,
                executedLocally = false
            )
        }
    }

    companion object {
        private const val KEY_BACKEND_URL = "omr_backend_url"
    }
}
