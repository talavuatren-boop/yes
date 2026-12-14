package com.example.ai

import android.content.Context
import android.net.Uri
import com.example.music.audio.OnDeviceAudioTranscriber
import com.example.music.model.ScoreDocument
import com.example.music.omr.OnDeviceSheetOmrEngine
import java.io.File

/**
 * Pure 100% On-Device AI transcription facade (Audio DSP + Sheet OMR).
 * Zero cloud calls, zero Firebase dependencies, zero API token limits.
 */
class GeminiPianoTranscriber(context: Context) {

    private val audioTranscriber = OnDeviceAudioTranscriber(context)
    private val sheetOmrEngine = OnDeviceSheetOmrEngine(context)

    suspend fun transcribeMedia(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = audioTranscriber.transcribeUri(uri, onProgress)

    suspend fun transcribeSheetFile(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = sheetOmrEngine.transcribeSheetFile(file, title, isPdf, onProgress)
}
