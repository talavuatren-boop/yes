package com.example.studio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.audio.PianoAudioEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.floor

/**
 * Shared zero-drift transport clock driving simultaneous multi-track Studio playback.
 * Acoustic Grand & Upright Piano route directly to [PianoAudioEngine] (Salamander samples);
 * all other instruments route to [StudioSynthEngine] with live peak metering & DSP effects.
 */
class StudioPlaybackClock(
    private val pianoAudioEngine: PianoAudioEngine,
    private val scope: CoroutineScope
) {
    val synthEngine = StudioSynthEngine(44100)

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isRecordingMidi = MutableStateFlow(false)
    val isRecordingMidi: StateFlow<Boolean> = _isRecordingMidi.asStateFlow()

    private val _isRecordingAudio = MutableStateFlow(false)
    val isRecordingAudio: StateFlow<Boolean> = _isRecordingAudio.asStateFlow()

    private val _metronomeEnabled = MutableStateFlow(false)
    val metronomeEnabled: StateFlow<Boolean> = _metronomeEnabled.asStateFlow()

    private val _currentBeat = MutableStateFlow(0.0)
    val currentBeat: StateFlow<Double> = _currentBeat.asStateFlow()

    private val _trackPeaks = MutableStateFlow<Map<String, Float>>(emptyMap())
    val trackPeaks: StateFlow<Map<String, Float>> = _trackPeaks.asStateFlow()

    private val _masterPeak = MutableStateFlow(0f)
    val masterPeak: StateFlow<Float> = _masterPeak.asStateFlow()

    private var playJob: Job? = null
    private var activeProject: StudioProject? = null
    private val activeVoiceIds = HashMap<String, Pair<String, StudioInstrumentType>>()
    private var lastMetronomeBeat = -1

    // AudioRecord state (only started after runtime RECORD_AUDIO permission is confirmed!)
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var recordingFile: File? = null
    private var recordingStartBeat = 0.0
    @Volatile private var audioRecFlag = false

    fun syncProjectParameters(project: StudioProject) {
        activeProject = project
        synthEngine.masterVolume = project.masterVolume
        synthEngine.masterReverbMix = project.masterFx.reverbMix
        synthEngine.masterDelayMix = project.masterFx.delayMix
        synthEngine.masterEqLow = project.masterFx.eqLowGain
        synthEngine.masterEqMid = project.masterFx.eqMidGain
        synthEngine.masterEqHigh = project.masterFx.eqHighGain
        synthEngine.masterCompressor = project.masterFx.compressorAmount
        project.tracks.forEach { t -> synthEngine.setTrackMix(t.id, t.volume, t.pan) }
    }

    fun setMetronome(enabled: Boolean) {
        _metronomeEnabled.value = enabled
    }

    fun seek(beat: Double) {
        stopAllActiveVoices()
        _currentBeat.value = beat.coerceAtLeast(0.0)
        lastMetronomeBeat = -1
    }

    fun auditionNote(
        instrument: StudioInstrumentType,
        trackId: String,
        midi: Int,
        velocity: Int = 96,
        durationMs: Long = 380L
    ) {
        synthEngine.start()
        val vid = "aud_${UUID.randomUUID()}"
        if (instrument == StudioInstrumentType.ACOUSTIC_GRAND || instrument == StudioInstrumentType.UPRIGHT_PIANO) {
            pianoAudioEngine.noteOn(vid, midi, velocity)
            scope.launch {
                delay(durationMs.coerceAtLeast(80L))
                pianoAudioEngine.noteOff(vid)
            }
        } else {
            synthEngine.setTrackMix(trackId, 0.9f, 0f)
            synthEngine.noteOn(vid, trackId, instrument, midi, velocity)
            scope.launch {
                delay(durationMs.coerceAtLeast(80L))
                synthEngine.noteOff(vid)
            }
        }
    }

    fun noteOnHold(voiceId: String, instrument: StudioInstrumentType, trackId: String, midi: Int, velocity: Int = 96) {
        synthEngine.start()
        if (instrument == StudioInstrumentType.ACOUSTIC_GRAND || instrument == StudioInstrumentType.UPRIGHT_PIANO) {
            pianoAudioEngine.noteOn(voiceId, midi, velocity)
        } else {
            synthEngine.setTrackMix(trackId, 0.9f, 0f)
            synthEngine.noteOn(voiceId, trackId, instrument, midi, velocity)
        }
    }

    fun noteOffHold(voiceId: String, instrument: StudioInstrumentType) {
        if (instrument == StudioInstrumentType.ACOUSTIC_GRAND || instrument == StudioInstrumentType.UPRIGHT_PIANO) {
            pianoAudioEngine.noteOff(voiceId)
        } else {
            synthEngine.noteOff(voiceId)
        }
    }

    fun play(project: StudioProject) {
        syncProjectParameters(project)
        synthEngine.start()
        if (_isPlaying.value) return
        _isPlaying.value = true
        lastMetronomeBeat = -1

        val startWallNs = System.nanoTime()
        val startBeat = _currentBeat.value

        playJob = scope.launch(Dispatchers.Default) {
            var localBeat = startBeat
            var prevWall = startWallNs
            while (isActive && _isPlaying.value) {
                val p = activeProject ?: break
                val now = System.nanoTime()
                val dtSec = ((now - prevWall) / 1_000_000_000.0).coerceIn(0.0, 0.05)
                prevWall = now
                localBeat += dtSec * (p.bpm.coerceIn(20, 300) / 60.0)

                val totalEnd = (p.totalBars * p.timeSigNumerator).toDouble().coerceAtLeast(4.0)
                if (p.loopEnabled && p.loopEndBeat > p.loopStartBeat + 0.25 && localBeat >= p.loopEndBeat) {
                    stopAllActiveVoices()
                    localBeat = p.loopStartBeat
                    lastMetronomeBeat = -1
                } else if (localBeat >= totalEnd) {
                    stopAllActiveVoices()
                    _isPlaying.value = false
                    _currentBeat.value = 0.0
                    break
                }

                _currentBeat.value = localBeat

                // Metronome click
                if (_metronomeEnabled.value) {
                    val intBeat = floor(localBeat).toInt()
                    if (intBeat != lastMetronomeBeat) {
                        lastMetronomeBeat = intBeat
                        val accent = intBeat % p.timeSigNumerator.coerceAtLeast(1) == 0
                        pianoAudioEngine.playMetronomeClick(accent)
                    }
                }

                // Determine active sounding notes across ALL tracks simultaneously
                val anySolo = p.tracks.any { it.solo }
                val shouldBeActive = HashMap<String, Triple<StudioTrack, StudioMidiNote, String>>()
                for (t in p.tracks) {
                    if (t.muted || (anySolo && !t.solo)) continue
                    for (clip in t.clips) {
                        for (n in clip.notes) {
                            val gs = clip.startBeat + n.startBeat
                            val ge = gs + n.durationBeats.coerceAtLeast(0.05)
                            if (localBeat >= gs && localBeat < ge) {
                                val vid = "${t.id}_${clip.id}_${n.id}"
                                shouldBeActive[vid] = Triple(t, n, vid)
                            }
                        }
                    }
                }

                // Note-offs for ended voices
                val ended = activeVoiceIds.keys.filter { it !in shouldBeActive }
                for (vid in ended) {
                    val (_, inst) = activeVoiceIds.remove(vid) ?: continue
                    if (inst == StudioInstrumentType.ACOUSTIC_GRAND || inst == StudioInstrumentType.UPRIGHT_PIANO) {
                        pianoAudioEngine.noteOff(vid)
                    } else {
                        synthEngine.noteOff(vid)
                    }
                }

                // Note-ons for newly started voices
                for ((vid, triple) in shouldBeActive) {
                    if (vid !in activeVoiceIds) {
                        val (t, n, _) = triple
                        activeVoiceIds[vid] = t.id to t.instrument
                        if (t.instrument == StudioInstrumentType.ACOUSTIC_GRAND || t.instrument == StudioInstrumentType.UPRIGHT_PIANO) {
                            val vel = (n.velocity * t.volume * p.masterVolume).toInt().coerceIn(12, 127)
                            pianoAudioEngine.noteOn(vid, n.midi, vel)
                        } else {
                            synthEngine.noteOn(vid, t.id, t.instrument, n.midi, n.velocity)
                        }
                    }
                }

                // Update live peak meters
                _trackPeaks.value = p.tracks.associate { t ->
                    t.id to synthEngine.getTrackPeak(t.id)
                }
                _masterPeak.value = synthEngine.masterPeakLevel

                delay(8)
            }
        }
    }

    fun pause() {
        _isPlaying.value = false
        playJob?.cancel()
        playJob = null
        stopAllActiveVoices()
    }

    fun stop() {
        pause()
        _currentBeat.value = 0.0
        _isRecordingMidi.value = false
        stopAudioRecording()
    }

    fun setMidiRecording(active: Boolean) {
        _isRecordingMidi.value = active
    }

    /**
     * Starts real microphone recording to a WAV file inside `outputDir`.
     * Caller MUST verify `RECORD_AUDIO` permission before invoking!
     */
    @SuppressLint("MissingPermission")
    fun startAudioRecording(outputDir: File): Result<File> {
        if (audioRecFlag) return Result.failure(IllegalStateException("Recording already active"))
        val sampleRate = 44100
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return Result.failure(IllegalStateException("Audio input unavailable on this device"))

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf.coerceAtLeast(4096)
            )
        }.getOrNull() ?: return Result.failure(IllegalStateException("Failed to initialize microphone"))

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return Result.failure(IllegalStateException("Microphone not ready"))
        }

        val outFile = File(outputDir, "rec_${System.currentTimeMillis()}.wav")
        recordingFile = outFile
        recordingStartBeat = _currentBeat.value
        audioRecord = recorder
        audioRecFlag = true
        _isRecordingAudio.value = true

        recordThread = Thread({
            val buf = ByteArray(4096)
            var totalBytes = 0L
            runCatching {
                outFile.outputStream().use { os ->
                    os.write(ByteArray(44)) // placeholder WAV header
                    recorder.startRecording()
                    while (audioRecFlag) {
                        val read = recorder.read(buf, 0, buf.size)
                        if (read > 0) {
                            os.write(buf, 0, read)
                            totalBytes += read
                        }
                    }
                    recorder.stop()
                }
                patchMonoWavHeader(outFile, totalBytes.toInt(), sampleRate)
            }
            recorder.release()
            audioRecord = null
            _isRecordingAudio.value = false
        }, "StudioMicRecordThread").apply { isDaemon = true; start() }

        return Result.success(outFile)
    }

    fun stopAudioRecording(): Pair<File, Double>? {
        if (!audioRecFlag) return null
        audioRecFlag = false
        runCatching { recordThread?.join(500) }
        recordThread = null
        val file = recordingFile ?: return null
        recordingFile = null
        _isRecordingAudio.value = false
        return if (file.exists() && file.length() > 44) file to recordingStartBeat else null
    }

    private fun stopAllActiveVoices() {
        for ((vid, pair) in activeVoiceIds) {
            if (pair.second == StudioInstrumentType.ACOUSTIC_GRAND || pair.second == StudioInstrumentType.UPRIGHT_PIANO) {
                pianoAudioEngine.noteOff(vid)
            } else {
                synthEngine.noteOff(vid)
            }
        }
        activeVoiceIds.clear()
        pianoAudioEngine.allNotesOff()
        synthEngine.allNotesOff()
    }

    fun release() {
        stop()
        synthEngine.stop()
    }

    private fun patchMonoWavHeader(file: File, dataLen: Int, sampleRate: Int) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(36 + dataLen)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1) // PCM
                putShort(1) // mono
                putInt(sampleRate)
                putInt(sampleRate * 2)
                putShort(2)
                putShort(16)
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataLen)
            }.array()
            raf.write(hdr)
        }
    }
}
