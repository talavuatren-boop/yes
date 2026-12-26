package com.example.ai

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

private const val VOICE_TAG = "AiLiveVoice"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val WAVEFORM_BAR_COUNT = 28
private const val AUDIO_SAMPLE_RATE = 16_000
private const val MAX_INLINE_AUDIO_BYTES = 8 * 1024 * 1024 // keep well under 20MB inline limit

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class LiveVoiceLanguage(
    val code: String,
    val labelVi: String,
    val englishName: String,
    val bcp47: String,
    val allowAsTarget: Boolean = true
) {
    AUTO("auto", "Tự động", "Auto-detect", "", allowAsTarget = false),
    VI("vi", "Tiếng Việt", "Vietnamese", "vi-VN"),
    EN("en", "English", "English", "en-US"),
    KO("ko", "한국어", "Korean", "ko-KR"),
    JA("ja", "日本語", "Japanese", "ja-JP"),
    ZH("zh", "中文", "Chinese (Simplified)", "zh-CN"),
    FR("fr", "Français", "French", "fr-FR"),
    DE("de", "Deutsch", "German", "de-DE"),
    ES("es", "Español", "Spanish", "es-ES"),
    TH("th", "ไทย", "Thai", "th-TH");

    fun toLocale(): Locale = if (bcp47.isBlank()) Locale.getDefault() else Locale.forLanguageTag(bcp47)

    companion object {
        val sourceOptions: List<LiveVoiceLanguage> = entries
        val targetOptions: List<LiveVoiceLanguage> = entries.filter { it.allowAsTarget }
    }
}

enum class VoiceCaptureMode(val label: String) {
    SPEECH_RECOGNIZER("Nhận giọng nói"),
    AUDIO_AI("Gemini Audio")
}

enum class LiveVoiceStatus {
    IDLE,
    LISTENING,
    PAUSED,
    PROCESSING,
    SPEAKING,
    ERROR
}

data class VoiceTranslationEntry(
    val id: Long,
    val sourceText: String,
    val translatedText: String,
    val sourceLang: LiveVoiceLanguage,
    val targetLang: LiveVoiceLanguage,
    val timestampMs: Long
)

enum class TranslationTone(val labelVi: String, val instruction: String) {
    NATURAL("Tự nhiên", "Use natural, idiomatic everyday speech."),
    POLITE("Lịch sự", "Use polite, respectful phrasing appropriate for a teacher or stranger."),
    CONCISE("Ngắn gọn", "Keep the translation short, direct, and easy to speak aloud."),
    MUSIC_COACH("Nhạc lý", "Preserve accurate piano and music-theory terminology (chords, tempo, key, dynamics, fingering).")
}

data class LiveVoiceUiState(
    val status: LiveVoiceStatus = LiveVoiceStatus.IDLE,
    val captureMode: VoiceCaptureMode = VoiceCaptureMode.SPEECH_RECOGNIZER,
    val sourceLang: LiveVoiceLanguage = LiveVoiceLanguage.VI,
    val targetLang: LiveVoiceLanguage = LiveVoiceLanguage.EN,
    val tone: TranslationTone = TranslationTone.NATURAL,
    val autoSpeak: Boolean = true,
    val speechAvailable: Boolean = true,
    val rmsLevel: Float = 0f,
    val waveformBars: List<Float> = List(WAVEFORM_BAR_COUNT) { 0.08f },
    val partialTranscript: String = "",
    val transcript: String = "",
    val translatedText: String = "",
    val statusDetail: String = "Nhấn micro để bắt đầu nói và dịch trực tiếp",
    val errorMessage: String? = null,
    val history: List<VoiceTranslationEntry> = emptyList(),
    val activeModelLabel: String? = null
)

/** Pure helper: normalizes SpeechRecognizer dB or AudioRecord linear RMS to 0..1 waveform height. */
fun normalizeRmsToBar(dbOrLinear: Float, isDbScale: Boolean): Float {
    val normalized = if (isDbScale) {
        // Android SpeechRecognizer typically delivers roughly -2 dB (quiet) to +10 dB (loud).
        ((dbOrLinear + 2f) / 12f).coerceIn(0f, 1f)
    } else {
        (dbOrLinear * 3.8f).coerceIn(0f, 1f)
    }
    return 0.08f + normalized * 0.92f
}

/** Pure helper: strips stray quotes, markdown wrappers, and accidental "Translation:" prefixes. */
fun cleanTranslatedOutput(raw: String): String {
    var text = raw.trim()
    repeat(3) {
        val before = text
        text = text.removePrefix("```").removeSuffix("```").trim()
        text = text.replace("**", "").trim()
        if (text.length >= 2 && (
                (text.startsWith("\"") && text.endsWith("\"")) ||
                    (text.startsWith("“") && text.endsWith("”")) ||
                    (text.startsWith("'") && text.endsWith("'"))
                )
        ) {
            text = text.substring(1, text.length - 1).trim()
        }
        listOf("TRANSLATION:", "Translation:", "Bản dịch:", "Output:").forEach { prefix ->
            if (text.startsWith(prefix, ignoreCase = true)) {
                text = text.substring(prefix.length).trim()
            }
        }
        if (text == before) return text
    }
    return text.trim()
}

/** Pure helper: builds a deterministic translation prompt for Gemini (backward-compatible 3-arg overload). */
fun buildTranslationPrompt(
    sourceText: String,
    sourceLang: LiveVoiceLanguage,
    targetLang: LiveVoiceLanguage
): String = buildTranslationPrompt(
    sourceText = sourceText,
    sourceLang = sourceLang,
    targetLang = targetLang,
    recentHistory = emptyList(),
    tone = TranslationTone.NATURAL
)

/** Pure helper: context-aware translation prompt preserving pronouns and musical terms across turns. */
fun buildTranslationPrompt(
    sourceText: String,
    sourceLang: LiveVoiceLanguage,
    targetLang: LiveVoiceLanguage,
    recentHistory: List<VoiceTranslationEntry>,
    tone: TranslationTone = TranslationTone.NATURAL
): String {
    val fromPart = if (sourceLang == LiveVoiceLanguage.AUTO) {
        "the detected source language"
    } else {
        sourceLang.englishName
    }
    val contextEntries = recentHistory.take(3).reversed()
    return buildString {
        appendLine("Translate the following spoken text from $fromPart into ${targetLang.englishName}.")
        appendLine("Style: ${tone.instruction}")
        appendLine("Keep pronouns, names, and terminology consistent with prior turns if provided.")
        appendLine("Output ONLY the final translation in ${targetLang.englishName} with no quotes, markdown, notes, or explanations.")
        if (contextEntries.isNotEmpty()) {
            appendLine()
            appendLine("Recent context (do NOT re-translate):")
            contextEntries.forEach { entry ->
                appendLine("- ${entry.sourceLang.code}: ${entry.sourceText.take(120)}")
                appendLine("  ${entry.targetLang.code}: ${entry.translatedText.take(120)}")
            }
        }
        appendLine()
        append("Current utterance: ")
        append(sourceText.trim())
    }
}

/** Pure helper: builds prompt for direct multimodal audio transcription + translation. */
fun buildAudioTranslationPrompt(
    sourceLang: LiveVoiceLanguage,
    targetLang: LiveVoiceLanguage,
    recentHistory: List<VoiceTranslationEntry> = emptyList(),
    tone: TranslationTone = TranslationTone.NATURAL
): String {
    val fromPart = if (sourceLang == LiveVoiceLanguage.AUTO) {
        "the spoken language in the audio"
    } else {
        sourceLang.englishName
    }
    val contextEntries = recentHistory.take(3).reversed()
    return buildString {
        appendLine("Listen carefully to this audio clip.")
        appendLine("1. Transcribe the exact spoken words in $fromPart.")
        appendLine("2. Translate them naturally into ${targetLang.englishName}. ${tone.instruction}")
        if (contextEntries.isNotEmpty()) {
            appendLine("Recent conversation context (keep terms & pronouns consistent, do NOT repeat):")
            contextEntries.forEach { entry ->
                appendLine("- ${entry.sourceText.take(100)} => ${entry.translatedText.take(100)}")
            }
        }
        appendLine("Respond strictly in this two-line format (no markdown, no quotes, no extra commentary):")
        appendLine("TRANSCRIPT: <original spoken text>")
        append("TRANSLATION: <translated text in ${targetLang.englishName}>")
    }
}

/** Pure helper: parses TRANSCRIPT/TRANSLATION response lines from multimodal audio mode. */
fun splitAudioTranscriptPayload(raw: String): Pair<String, String> {
    var transcript = ""
    var translation = ""
    raw.lines().forEach { line ->
        val trimmed = line.trim()
        when {
            trimmed.startsWith("TRANSCRIPT:", ignoreCase = true) ->
                transcript = trimmed.substringAfter(":").trim()
            trimmed.startsWith("TRANSLATION:", ignoreCase = true) ->
                translation = cleanTranslatedOutput(trimmed.substringAfter(":").trim())
        }
    }
    if (transcript.isBlank() && translation.isBlank()) {
        translation = cleanTranslatedOutput(raw)
    }
    return transcript to translation
}

/** Pure helper: wraps mono 16-bit PCM bytes into a standard RIFF/WAVE container. */
fun pcm16ToWavBytes(pcmData: ByteArray, sampleRate: Int = AUDIO_SAMPLE_RATE, channels: Int = 1): ByteArray {
    val byteRate = sampleRate * channels * 2
    val blockAlign = channels * 2
    val dataSize = pcmData.size
    val out = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
    out.put("RIFF".toByteArray(Charsets.US_ASCII))
    out.putInt(36 + dataSize)
    out.put("WAVE".toByteArray(Charsets.US_ASCII))
    out.put("fmt ".toByteArray(Charsets.US_ASCII))
    out.putInt(16) // PCM chunk size
    out.putShort(1) // AudioFormat = PCM
    out.putShort(channels.toShort())
    out.putInt(sampleRate)
    out.putInt(byteRate)
    out.putShort(blockAlign.toShort())
    out.putShort(16) // bits per sample
    out.put("data".toByteArray(Charsets.US_ASCII))
    out.putInt(dataSize)
    out.put(pcmData)
    return out.array()
}

/**
 * End-to-end live voice recognition, Gemini translation via Firebase AI Logic (App Check),
 * and TextToSpeech voice playback. Properly releases microphone and recognizer resources.
 */
class AiLiveVoiceTranslator(
    context: Context
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val speechAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
    private val _uiState = MutableStateFlow(
        LiveVoiceUiState(
            speechAvailable = speechAvailable,
            captureMode = if (speechAvailable) VoiceCaptureMode.SPEECH_RECOGNIZER else VoiceCaptureMode.AUDIO_AI
        )
    )
    val uiState: StateFlow<LiveVoiceUiState> = _uiState.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var audioRecord: AudioRecord? = null
    @Volatile private var isCapturingPcm = false
    private var audioRecordJob: Job? = null
    private var translationJob: Job? = null
    private var ttsFallbackJob: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var activeUtteranceId: String? = null
    private var entrySeq = 1L
    private val pcmBuffer = ByteArrayOutputStream()

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen rejects ThinkingLevel.MINIMAL with HTTP 400; LOW keeps latency fast safely.
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId != null && utteranceId == activeUtteranceId) {
                                _uiState.update { it.copy(status = LiveVoiceStatus.SPEAKING, statusDetail = "Đang đọc bản dịch...") }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null && utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                ttsFallbackJob?.cancel()
                                _uiState.update { st ->
                                    if (st.status == LiveVoiceStatus.SPEAKING) {
                                        st.copy(status = LiveVoiceStatus.IDLE, statusDetail = "Sẵn sàng cho câu tiếp theo")
                                    } else st
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null && utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                ttsFallbackJob?.cancel()
                                _uiState.update { st ->
                                    if (st.status == LiveVoiceStatus.SPEAKING) {
                                        st.copy(status = LiveVoiceStatus.IDLE, statusDetail = "Không đọc được bản dịch")
                                    } else st
                                }
                            }
                        }
                    })
                } else {
                    Log.w(VOICE_TAG, "TextToSpeech init failed with status=$status")
                }
            }
        }.onFailure { err ->
            Log.e(VOICE_TAG, "Unable to initialize TextToSpeech", err)
        }
    }

    fun setSourceLanguage(lang: LiveVoiceLanguage) {
        _uiState.update { it.copy(sourceLang = lang, errorMessage = null) }
    }

    fun setTargetLanguage(lang: LiveVoiceLanguage) {
        if (!lang.allowAsTarget) return
        _uiState.update { it.copy(targetLang = lang, errorMessage = null) }
    }

    fun setTone(tone: TranslationTone) {
        _uiState.update { it.copy(tone = tone) }
    }

    fun swapLanguages() {
        _uiState.update { st ->
            val nextSource = st.targetLang
            val nextTarget = if (st.sourceLang.allowAsTarget) st.sourceLang else LiveVoiceLanguage.VI
            st.copy(sourceLang = nextSource, targetLang = nextTarget, errorMessage = null)
        }
    }

    fun setCaptureMode(mode: VoiceCaptureMode) {
        if (mode == VoiceCaptureMode.SPEECH_RECOGNIZER && !speechAvailable) {
            _uiState.update {
                it.copy(
                    captureMode = VoiceCaptureMode.AUDIO_AI,
                    statusDetail = "Thiết bị không có SpeechRecognizer — chuyển sang Gemini Audio AI"
                )
            }
            return
        }
        stopListeningOnly()
        _uiState.update {
            it.copy(
                captureMode = mode,
                status = LiveVoiceStatus.IDLE,
                errorMessage = null,
                statusDetail = if (mode == VoiceCaptureMode.AUDIO_AI) {
                    "Nhấn micro để ghi âm, nhấn Dừng để Gemini nghe và dịch"
                } else {
                    "Nhấn micro để bắt đầu nói và dịch trực tiếp"
                }
            )
        }
    }

    fun setAutoSpeak(enabled: Boolean) {
        _uiState.update { it.copy(autoSpeak = enabled) }
        if (!enabled) stopSpeaking()
    }

    fun startListening() {
        stopSpeaking()
        translationJob?.cancel()
        stopListeningOnly()
        _uiState.update {
            it.copy(
                errorMessage = null,
                partialTranscript = "",
                status = LiveVoiceStatus.LISTENING,
                statusDetail = if (it.captureMode == VoiceCaptureMode.AUDIO_AI) {
                    "Đang ghi âm... nhấn Dừng khi nói xong để dịch bằng Gemini"
                } else {
                    "Đang lắng nghe giọng nói..."
                }
            )
        }

        if (_uiState.value.captureMode == VoiceCaptureMode.AUDIO_AI || !speechAvailable) {
            startPcmCapture()
        } else {
            startSpeechRecognizer()
        }
    }

    fun pauseListening() {
        val current = _uiState.value
        if (current.status != LiveVoiceStatus.LISTENING) return
        stopListeningOnly()
        _uiState.update {
            it.copy(
                status = LiveVoiceStatus.PAUSED,
                rmsLevel = 0f,
                statusDetail = "Đã tạm dừng — nhấn Tiếp tục hoặc Dừng"
            )
        }
    }

    fun resumeListening() {
        if (_uiState.value.status == LiveVoiceStatus.PAUSED) {
            startListening()
        }
    }

    fun stopAndFinalize() {
        val mode = _uiState.value.captureMode
        val wasListening = _uiState.value.status == LiveVoiceStatus.LISTENING
        if (mode == VoiceCaptureMode.AUDIO_AI && wasListening) {
            val capturedPcm = stopPcmCaptureAndCollect()
            if (capturedPcm.size < AUDIO_SAMPLE_RATE / 2) {
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.IDLE,
                        rmsLevel = 0f,
                        statusDetail = "Đoạn ghi quá ngắn — hãy thử nói lại rõ hơn."
                    )
                }
                return
            }
            val wav = pcm16ToWavBytes(capturedPcm)
            if (wav.size > MAX_INLINE_AUDIO_BYTES) {
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.ERROR,
                        errorMessage = "Đoạn ghi quá dài (>8MB). Hãy ghi câu ngắn hơn.",
                        rmsLevel = 0f
                    )
                }
                return
            }
            translateAudioWav(wav)
            return
        }

        val pendingPartial = _uiState.value.partialTranscript.trim()
        stopListeningOnly()
        if (pendingPartial.isNotEmpty() && _uiState.value.status == LiveVoiceStatus.LISTENING) {
            _uiState.update { it.copy(transcript = pendingPartial, partialTranscript = "") }
            translateText(pendingPartial)
        } else {
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.IDLE,
                    rmsLevel = 0f,
                    statusDetail = "Đã dừng ghi âm"
                )
            }
        }
    }

    fun translateManualText(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        stopListeningOnly()
        stopSpeaking()
        _uiState.update {
            it.copy(
                transcript = cleaned,
                partialTranscript = "",
                errorMessage = null
            )
        }
        translateText(cleaned)
    }

    fun speakTranslation(overrideText: String? = null) {
        val text = (overrideText ?: _uiState.value.translatedText).trim()
        if (text.isEmpty()) return
        val engine = tts
        if (engine == null || !ttsReady) {
            _uiState.update {
                it.copy(statusDetail = "Text-to-Speech chưa sẵn sàng trên thiết bị này.")
            }
            return
        }
        val locale = _uiState.value.targetLang.toLocale()
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(VOICE_TAG, "TTS locale not supported: ${locale.toLanguageTag()}")
            _uiState.update {
                it.copy(statusDetail = "Thiết bị thiếu gói giọng đọc cho ${_uiState.value.targetLang.labelVi}.")
            }
            return
        }
        val utteranceId = "ai_live_voice_${System.currentTimeMillis()}"
        activeUtteranceId = utteranceId
        _uiState.update { it.copy(status = LiveVoiceStatus.SPEAKING, statusDetail = "Đang đọc bản dịch...") }
        val speakRes = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (speakRes == TextToSpeech.ERROR) {
            activeUtteranceId = null
            _uiState.update { it.copy(status = LiveVoiceStatus.IDLE, statusDetail = "Không khởi động được giọng đọc.") }
            return
        }
        // Safety fallback timeout only if device TTS engine silently drops UtteranceProgressListener.onDone
        ttsFallbackJob?.cancel()
        ttsFallbackJob = scope.launch {
            val safetyTimeoutMs = (text.length * 140L).coerceIn(6_000L, 25_000L)
            kotlinx.coroutines.delay(safetyTimeoutMs)
            if (activeUtteranceId == utteranceId) {
                activeUtteranceId = null
                _uiState.update { st ->
                    if (st.status == LiveVoiceStatus.SPEAKING) {
                        st.copy(status = LiveVoiceStatus.IDLE, statusDetail = "Sẵn sàng cho câu tiếp theo")
                    } else st
                }
            }
        }
    }

    fun stopSpeaking() {
        activeUtteranceId = null
        ttsFallbackJob?.cancel()
        runCatching { tts?.stop() }
        _uiState.update { st ->
            if (st.status == LiveVoiceStatus.SPEAKING) {
                st.copy(status = LiveVoiceStatus.IDLE, statusDetail = "Đã dừng đọc")
            } else st
        }
    }

    fun clearSession() {
        translationJob?.cancel()
        stopListeningOnly()
        stopSpeaking()
        _uiState.update {
            it.copy(
                status = LiveVoiceStatus.IDLE,
                rmsLevel = 0f,
                waveformBars = List(WAVEFORM_BAR_COUNT) { 0.08f },
                partialTranscript = "",
                transcript = "",
                translatedText = "",
                errorMessage = null,
                statusDetail = "Đã xóa nội dung — nhấn micro để bắt đầu lại"
            )
        }
    }

    fun clearHistory() {
        _uiState.update { it.copy(history = emptyList()) }
    }

    fun release() {
        translationJob?.cancel()
        ttsFallbackJob?.cancel()
        activeUtteranceId = null
        stopListeningOnly()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ttsReady = false
        scope.cancel()
    }

    private fun pushWaveform(barValue: Float, rawRms: Float) {
        _uiState.update { st ->
            val next = st.waveformBars.toMutableList()
            if (next.isNotEmpty()) {
                next.removeAt(0)
                next.add(barValue.coerceIn(0.08f, 1f))
            }
            st.copy(rmsLevel = rawRms.coerceIn(0f, 1f), waveformBars = next)
        }
    }

    private fun startSpeechRecognizer() {
        try {
            val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also {
                speechRecognizer = it
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _uiState.update { it.copy(status = LiveVoiceStatus.LISTENING, statusDetail = "Đang nghe...") }
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val bar = normalizeRmsToBar(rmsdB, isDbScale = true)
                    pushWaveform(bar, (bar - 0.08f) / 0.92f)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _uiState.update { it.copy(rmsLevel = 0f, statusDetail = "Đang nhận diện câu nói...") }
                }

                override fun onError(error: Int) {
                    val msg = mapSpeechError(error)
                    Log.w(VOICE_TAG, "SpeechRecognizer error=$error ($msg)")
                    // Destroy & reset recognizer when stuck busy/client error so the next attempt succeeds cleanly
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                        runCatching { speechRecognizer?.destroy() }
                        speechRecognizer = null
                    }
                    _uiState.update {
                        it.copy(
                            status = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                                LiveVoiceStatus.IDLE
                            } else {
                                LiveVoiceStatus.ERROR
                            },
                            rmsLevel = 0f,
                            errorMessage = if (error == SpeechRecognizer.ERROR_NO_MATCH) null else msg,
                            statusDetail = msg
                        )
                    }
                }

                override fun onResults(results: Bundle?) {
                    val best = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (best.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                status = LiveVoiceStatus.IDLE,
                                rmsLevel = 0f,
                                statusDetail = "Không nghe rõ — hãy thử lại."
                            )
                        }
                        return
                    }
                    _uiState.update {
                        it.copy(
                            transcript = best,
                            partialTranscript = "",
                            rmsLevel = 0f
                        )
                    }
                    translateText(best)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _uiState.update { it.copy(partialTranscript = partial) }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                val src = _uiState.value.sourceLang
                if (src != LiveVoiceLanguage.AUTO && src.bcp47.isNotBlank()) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, src.bcp47)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, src.bcp47)
                }
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(VOICE_TAG, "Failed to start SpeechRecognizer", e)
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.ERROR,
                    errorMessage = "Không thể khởi động nhận giọng nói: ${e.message ?: "lỗi không xác định"}",
                    rmsLevel = 0f
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startPcmCapture() {
        val minBuf = AudioRecord.getMinBufferSize(
            AUDIO_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.ERROR,
                    errorMessage = "Microphone không hỗ trợ 16kHz PCM trên thiết bị này."
                )
            }
            return
        }
        val bufSize = minBuf.coerceAtLeast(4096)
        pcmBuffer.reset()
        try {
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.ERROR,
                        errorMessage = "Không thể mở Microphone. Hãy kiểm tra quyền RECORD_AUDIO."
                    )
                }
                return
            }
            audioRecord = rec
            isCapturingPcm = true
            rec.startRecording()
            audioRecordJob = scope.launch(Dispatchers.IO) {
                val samples = ShortArray(1024)
                val byteBuf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                while (isCapturingPcm) {
                    val read = rec.read(samples, 0, samples.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        byteBuf.clear()
                        for (i in 0 until read) {
                            val s = samples[i]
                            byteBuf.putShort(s)
                            val f = s / 32768f
                            sumSq += f * f
                        }
                        val rms = sqrt(sumSq / read).toFloat()
                        synchronized(pcmBuffer) {
                            if (pcmBuffer.size() < MAX_INLINE_AUDIO_BYTES - 44) {
                                pcmBuffer.write(byteBuf.array(), 0, read * 2)
                            }
                        }
                        val bar = normalizeRmsToBar(rms, isDbScale = false)
                        withContext(Dispatchers.Main.immediate) {
                            if (_uiState.value.status == LiveVoiceStatus.LISTENING) {
                                pushWaveform(bar, abs(rms * 3.5f))
                            }
                        }
                    } else if (read < 0) {
                        break
                    }
                }
            }
        } catch (e: SecurityException) {
            isCapturingPcm = false
            Log.e(VOICE_TAG, "Mic permission denied", e)
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.ERROR,
                    errorMessage = "Chưa cấp quyền Microphone. Hãy cho phép RECORD_AUDIO."
                )
            }
        } catch (e: Exception) {
            isCapturingPcm = false
            Log.e(VOICE_TAG, "AudioRecord error", e)
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.ERROR,
                    errorMessage = "Lỗi ghi âm: ${e.message ?: "không xác định"}"
                )
            }
        }
    }

    private fun stopPcmCaptureAndCollect(): ByteArray {
        isCapturingPcm = false
        val job = audioRecordJob
        audioRecordJob = null
        val rec = audioRecord
        audioRecord = null
        runCatching {
            rec?.stop()
            rec?.release()
        }
        job?.cancel()
        return synchronized(pcmBuffer) {
            val out = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            out
        }
    }

    private fun stopListeningOnly() {
        runCatching { speechRecognizer?.cancel() }
        if (isCapturingPcm || audioRecord != null || audioRecordJob != null) {
            stopPcmCaptureAndCollect()
        }
    }

    private fun translateText(sourceText: String) {
        val st = _uiState.value
        val src = st.sourceLang
        val dst = st.targetLang
        val prompt = buildTranslationPrompt(
            sourceText = sourceText,
            sourceLang = src,
            targetLang = dst,
            recentHistory = st.history,
            tone = st.tone
        )
        translationJob?.cancel()
        translationJob = scope.launch {
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.PROCESSING,
                    translatedText = "",
                    errorMessage = null,
                    statusDetail = "Đang dịch sang ${dst.labelVi}..."
                )
            }
            try {
                val (result, usedModel) = streamFromGemini(content { text(prompt) }) { partial ->
                    _uiState.update {
                        it.copy(
                            translatedText = cleanTranslatedOutput(partial),
                            status = LiveVoiceStatus.PROCESSING
                        )
                    }
                }
                val finalTranslated = cleanTranslatedOutput(result)
                if (finalTranslated.isEmpty()) {
                    throw IllegalStateException("Gemini không trả về bản dịch.")
                }
                recordEntry(sourceText, finalTranslated, src, dst, usedModel)
                if (_uiState.value.autoSpeak) speakTranslation(finalTranslated)
            } catch (e: TimeoutCancellationException) {
                Log.e(VOICE_TAG, "Translation timed out", e)
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.ERROR,
                        errorMessage = "Quá thời gian chờ máy chủ AI. Hãy kiểm tra mạng và thử lại.",
                        statusDetail = "Hết thời gian chờ"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VOICE_TAG, "Translation failed", e)
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.ERROR,
                        errorMessage = formatAiError(e),
                        statusDetail = "Dịch thất bại"
                    )
                }
            }
        }
    }

    private fun translateAudioWav(wavBytes: ByteArray) {
        val st = _uiState.value
        val src = st.sourceLang
        val dst = st.targetLang
        val prompt = buildAudioTranslationPrompt(
            sourceLang = src,
            targetLang = dst,
            recentHistory = st.history,
            tone = st.tone
        )
        translationJob?.cancel()
        translationJob = scope.launch {
            _uiState.update {
                it.copy(
                    status = LiveVoiceStatus.PROCESSING,
                    rmsLevel = 0f,
                    translatedText = "",
                    partialTranscript = "",
                    errorMessage = null,
                    statusDetail = "Gemini đang nghe và dịch âm thanh..."
                )
            }
            try {
                val inputContent = content {
                    inlineData(wavBytes, "audio/wav")
                    text(prompt)
                }
                val (raw, usedModel) = streamFromGemini(inputContent) { partial ->
                    val (tSrc, tDst) = splitAudioTranscriptPayload(partial)
                    _uiState.update {
                        it.copy(
                            transcript = tSrc.ifBlank { it.transcript },
                            translatedText = tDst.ifBlank { it.translatedText }
                        )
                    }
                }
                val (finalSrc, finalDst) = splitAudioTranscriptPayload(raw)
                val cleanedDst = cleanTranslatedOutput(finalDst)
                if (cleanedDst.isEmpty()) {
                    throw IllegalStateException("Không nhận diện được nội dung giọng nói trong bản ghi.")
                }
                recordEntry(
                    sourceText = finalSrc.ifBlank { "(Âm thanh từ micro)" },
                    translatedText = cleanedDst,
                    src = src,
                    dst = dst,
                    usedModel = usedModel
                )
                if (_uiState.value.autoSpeak) speakTranslation(cleanedDst)
            } catch (e: TimeoutCancellationException) {
                Log.e(VOICE_TAG, "Audio translation timed out", e)
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.ERROR,
                        errorMessage = "Quá thời gian xử lý âm thanh AI. Thử ghi câu ngắn hơn.",
                        statusDetail = "Hết thời gian chờ"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VOICE_TAG, "Audio translation failed", e)
                _uiState.update {
                    it.copy(
                        status = LiveVoiceStatus.ERROR,
                        errorMessage = formatAiError(e),
                        statusDetail = "Xử lý âm thanh thất bại"
                    )
                }
            }
        }
    }

    private fun recordEntry(
        sourceText: String,
        translatedText: String,
        src: LiveVoiceLanguage,
        dst: LiveVoiceLanguage,
        usedModel: String
    ) {
        val entry = VoiceTranslationEntry(
            id = entrySeq++,
            sourceText = sourceText,
            translatedText = translatedText,
            sourceLang = src,
            targetLang = dst,
            timestampMs = System.currentTimeMillis()
        )
        _uiState.update { st ->
            st.copy(
                status = LiveVoiceStatus.IDLE,
                transcript = sourceText,
                translatedText = translatedText,
                activeModelLabel = usedModel,
                statusDetail = "Đã dịch xong ($usedModel)",
                history = (listOf(entry) + st.history).take(20)
            )
        }
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun streamFromGemini(
        input: Content,
        onPartial: (String) -> Unit
    ): Pair<String, String> {
        suspend fun collectStream(model: GenerativeModel, timeoutMs: Long): String =
            withTimeout(timeoutMs) {
                val sb = StringBuilder()
                model.generateContentStream(input).collect { chunk ->
                    val piece = chunk.text
                    if (!piece.isNullOrEmpty()) {
                        sb.append(piece)
                        onPartial(sb.toString())
                    }
                }
                sb.toString()
            }

        return try {
            collectStream(primaryModel, PRIMARY_TIMEOUT_MS) to "gemini-4-hydrogen"
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(VOICE_TAG, "Primary model timed out, failing over to gemini-3.5-flash-lite")
            collectStream(fallbackModel, FALLBACK_TIMEOUT_MS) to "gemini-3.5-flash-lite"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            currentCoroutineContext().ensureActive()
            Log.w(VOICE_TAG, "Primary transient failure (${e.message}), failing over to gemini-3.5-flash-lite")
            collectStream(fallbackModel, FALLBACK_TIMEOUT_MS) to "gemini-3.5-flash-lite"
        }
    }

    private fun formatAiError(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            "403" in msg || "app check" in msg.lowercase() ->
                "Xác thực App Check thất bại (HTTP 403). Hãy kiểm tra kết nối và cấu hình Firebase."
            "429" in msg || e is QuotaExceededException ->
                "Vượt giới hạn tạm thời của dịch vụ AI (429). Vui lòng thử lại sau ít giây."
            "network" in msg.lowercase() || "unable to resolve host" in msg.lowercase() ->
                "Không có kết nối mạng. Hãy kiểm tra Wi-Fi/4G và thử lại."
            else -> msg.ifBlank { "Lỗi gọi Gemini AI. Vui lòng thử lại." }
        }
    }

    private fun mapSpeechError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Lỗi thu âm từ micro."
        SpeechRecognizer.ERROR_CLIENT -> "Lỗi phía ứng dụng khi khởi tạo nhận giọng nói."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Thiếu quyền Microphone (RECORD_AUDIO)."
        SpeechRecognizer.ERROR_NETWORK -> "Lỗi mạng khi nhận giọng nói."
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Hết thời gian kết nối mạng."
        SpeechRecognizer.ERROR_NO_MATCH -> "Không nghe rõ giọng nói — hãy thử nói lại."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Bộ nhận giọng nói đang bận — thử lại sau giây lát."
        SpeechRecognizer.ERROR_SERVER -> "Máy chủ nhận giọng nói gặp lỗi."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Không phát hiện giọng nói."
        else -> "Lỗi nhận giọng nói (mã $code)."
    }
}
