package com.example.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates app-wide [MediaCodec] creation and teardown so background sample decoding,
 * audio transcription, and stem separation never overlap codec allocations or trigger
 * Android ResourceManager reclamation on emulators and low-codec-budget devices.
 */
object AppMediaCodecCoordinator {

    val codecMutex: Mutex = Mutex()

    @Volatile
    private var lastReleaseTimestampMs: Long = 0L

    @Volatile
    private var batchReleaseHook: (() -> Unit)? = null

    fun registerBatchReleaseHook(hook: (() -> Unit)?) {
        batchReleaseHook = hook
    }

    fun markCodecReleased() {
        lastReleaseTimestampMs = System.currentTimeMillis()
    }

    /**
     * Ensures any idle batch decoder is released and waits briefly if a previous native
     * teardown occurred moments ago before running [block] exclusively.
     */
    suspend fun <T> withExclusiveCodec(block: suspend () -> T): T {
        return codecMutex.withLock {
            batchReleaseHook?.invoke()
            awaitNativeCooldown()
            block()
        }
    }

    suspend fun awaitNativeCooldown(minGapMs: Long = 40L) {
        val elapsed = System.currentTimeMillis() - lastReleaseTimestampMs
        if (lastReleaseTimestampMs > 0L && elapsed in 0 until minGapMs) {
            delay(minGapMs - elapsed)
        }
    }

    /**
     * Prefers software audio decoders (e.g. c2.android.* / OMX.google.*) which are not
     * constrained by scarce hardware DSP codec slots and avoid ResourceManager reclamation.
     */
    fun createPreferredAudioDecoder(mime: String): MediaCodec {
        val softwareCodecName = runCatching {
            val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            infos.firstOrNull { info ->
                !info.isEncoder &&
                    info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                    isSoftwareCodec(info)
            }?.name
        }.getOrNull()

        if (softwareCodecName != null) {
            val created = runCatching { MediaCodec.createByCodecName(softwareCodecName) }.getOrNull()
            if (created != null) return created
        }
        return MediaCodec.createDecoderByType(mime)
    }

    private fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (info.isSoftwareOnly) return true
        }
        val lower = info.name.lowercase()
        return lower.startsWith("c2.android.") || lower.startsWith("omx.google.")
    }
}
