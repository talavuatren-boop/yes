package com.example

import com.example.studio.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class StudioVocalFilterAndSynthTest {

    private val sampleRate = 44100

    private fun generateStereoSine(
        freqHz: Double,
        durationSec: Double = 0.25,
        leftGain: Double = 0.7,
        rightGain: Double = 0.7
    ): ShortArray {
        val frames = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = sin(2.0 * PI * freqHz * i / sampleRate)
            pcm[i * 2] = (s * leftGain * 32767.0).toInt().toShort()
            pcm[i * 2 + 1] = (s * rightGain * 32767.0).toInt().toShort()
        }
        return pcm
    }

    @Test
    fun instrumentCatalog_containsFullExpandedSetOf66Instruments() {
        val entries = StudioInstrumentType.entries
        assertEquals("Expected 66 expanded Studio instruments", 66, entries.size)
        // Original core 25 instruments remain preserved
        assertTrue(entries.contains(StudioInstrumentType.ACOUSTIC_GRAND))
        assertTrue(entries.contains(StudioInstrumentType.UPRIGHT_PIANO))
        assertTrue(entries.contains(StudioInstrumentType.ACOUSTIC_GUITAR))
        assertTrue(entries.contains(StudioInstrumentType.ELECTRIC_GUITAR_CLEAN))
        assertTrue(entries.contains(StudioInstrumentType.ELECTRIC_GUITAR_DRIVE))
        assertTrue(entries.contains(StudioInstrumentType.VIOLIN))
        assertTrue(entries.contains(StudioInstrumentType.VIOLA))
        assertTrue(entries.contains(StudioInstrumentType.CELLO))
        assertTrue(entries.contains(StudioInstrumentType.BASS))
        assertTrue(entries.contains(StudioInstrumentType.SLAP_BASS))
        assertTrue(entries.contains(StudioInstrumentType.UPRIGHT_BASS))
        assertTrue(entries.contains(StudioInstrumentType.VOCAL_BASS))
        assertTrue(entries.contains(StudioInstrumentType.VOCAL_TENOR))
        assertTrue(entries.contains(StudioInstrumentType.VOCAL_ALTO))
        assertTrue(entries.contains(StudioInstrumentType.VOCAL_SOPRANO))
        assertTrue(entries.contains(StudioInstrumentType.TENOR_SAX))
        assertTrue(entries.contains(StudioInstrumentType.TRUMPET))
        assertTrue(entries.contains(StudioInstrumentType.DRUM_KIT))
        // Vietnamese traditional instruments added
        assertTrue(entries.contains(StudioInstrumentType.DAN_TRANH))
        assertTrue(entries.contains(StudioInstrumentType.DAN_BAU))
        assertTrue(entries.contains(StudioInstrumentType.SAO_TRUC))
        // Honest sample-backed vs DSP distinction
        assertTrue(StudioInstrumentType.ACOUSTIC_GRAND.isSampleBacked)
        assertTrue(StudioInstrumentType.UPRIGHT_PIANO.isSampleBacked)
        assertFalse(StudioInstrumentType.VIOLIN.isSampleBacked)
        assertFalse(StudioInstrumentType.DAN_TRANH.isSampleBacked)
        assertFalse(StudioInstrumentType.DRUM_KIT.isSampleBacked)
    }

    @Test
    fun karaokeRemoveVoice_attenuatesCenterVocalWhilePreservingSideStereo() {
        val centerVocal = generateStereoSine(freqHz = 1000.0, leftGain = 0.7, rightGain = 0.7)
        val sideGuitar = generateStereoSine(freqHz = 1000.0, leftGain = 0.7, rightGain = -0.7)

        val vocalOut = StudioVocalFilter.applyVocalFilter(centerVocal, sampleRate, VocalFilterMode.KARAOKE_REMOVE_VOICE, 1.0f)
        val sideOut = StudioVocalFilter.applyVocalFilter(sideGuitar, sampleRate, VocalFilterMode.KARAOKE_REMOVE_VOICE, 1.0f)

        val vocalRms = StudioVocalFilter.computeRms(vocalOut)
        val sideRms = StudioVocalFilter.computeRms(sideOut)
        assertTrue("Center 1kHz vocal should be strongly attenuated (rms=$vocalRms)", vocalRms < 0.05)
        assertTrue("Out-of-phase stereo side signal should remain strong (rms=$sideRms)", sideRms > 0.35)
    }

    @Test
    fun isolateVoice_keepsCenterVocalAndAttenuatesOppositeSideSignal() {
        val centerVocal = generateStereoSine(freqHz = 1000.0, leftGain = 0.7, rightGain = 0.7)
        val sideWide = generateStereoSine(freqHz = 1000.0, leftGain = 0.7, rightGain = -0.7)

        val vocalOut = StudioVocalFilter.applyVocalFilter(centerVocal, sampleRate, VocalFilterMode.ISOLATE_VOICE, 1.0f)
        val sideOut = StudioVocalFilter.applyVocalFilter(sideWide, sampleRate, VocalFilterMode.ISOLATE_VOICE, 1.0f)

        val vocalRms = StudioVocalFilter.computeRms(vocalOut)
        val sideRms = StudioVocalFilter.computeRms(sideOut)
        assertTrue("Center 1kHz vocal should pass cleanly (rms=$vocalRms)", vocalRms > 0.35)
        assertTrue("Opposite-phase side signal should be canceled (rms=$sideRms)", sideRms < 0.02)
    }

    @Test
    fun satbBandpassFilters_favorIntendedVocalRanges() {
        val bassTone = generateStereoSine(freqHz = 140.0)
        val highTone = generateStereoSine(freqHz = 1800.0)
        val bassPass = StudioVocalFilter.applyVocalFilter(bassTone, sampleRate, VocalFilterMode.BASS_RANGE, 1.0f)
        val bassReject = StudioVocalFilter.applyVocalFilter(highTone, sampleRate, VocalFilterMode.BASS_RANGE, 1.0f)
        assertTrue(
            "Bass filter must pass 140 Hz much stronger than 1800 Hz",
            StudioVocalFilter.computeRms(bassPass) > StudioVocalFilter.computeRms(bassReject) * 5.0
        )

        val tenorTone = generateStereoSine(freqHz = 300.0)
        val veryHighTone = generateStereoSine(freqHz = 2200.0)
        val tenorPass = StudioVocalFilter.applyVocalFilter(tenorTone, sampleRate, VocalFilterMode.TENOR_RANGE, 1.0f)
        val tenorReject = StudioVocalFilter.applyVocalFilter(veryHighTone, sampleRate, VocalFilterMode.TENOR_RANGE, 1.0f)
        assertTrue(
            "Tenor filter must pass 300 Hz much stronger than 2200 Hz",
            StudioVocalFilter.computeRms(tenorPass) > StudioVocalFilter.computeRms(tenorReject) * 5.0
        )
    }

    @Test
    fun wavCodec_roundTripPreservesStereoPcmAndSampleRate() {
        val original = generateStereoSine(freqHz = 440.0, durationSec = 0.05, leftGain = 0.5, rightGain = -0.3)
        val wavBytes = StudioVocalFilter.encodeStereoPcmToWav(original, sampleRate)
        val decoded = StudioVocalFilter.decodeWavToStereoPcm(wavBytes)

        assertNotNull("Decoded WAV must not be null", decoded)
        assertEquals(sampleRate, decoded!!.sampleRate)
        assertEquals(2, decoded.originalChannels)
        assertArrayEquals(original, decoded.stereoPcm)
    }

    @Test
    fun satbProgressionBuilder_createsFiveTracksInsideValidVocalRanges() {
        val tracks = buildSatbTracksForProgression(SatbProgression.POP_C, bars = 4)
        assertEquals("Should create Piano + Soprano + Alto + Tenor + Bass", 5, tracks.size)
        assertEquals(StudioInstrumentType.ACOUSTIC_GRAND, tracks[0].instrument)

        val sopranoNotes = tracks.first { it.instrument == StudioInstrumentType.VOCAL_SOPRANO }.clips.flatMap { it.notes }
        val altoNotes = tracks.first { it.instrument == StudioInstrumentType.VOCAL_ALTO }.clips.flatMap { it.notes }
        val tenorNotes = tracks.first { it.instrument == StudioInstrumentType.VOCAL_TENOR }.clips.flatMap { it.notes }
        val bassNotes = tracks.first { it.instrument == StudioInstrumentType.VOCAL_BASS }.clips.flatMap { it.notes }

        assertTrue(sopranoNotes.isNotEmpty() && sopranoNotes.all { VocalPartRange.SOPRANO.contains(it.midi) })
        assertTrue(altoNotes.isNotEmpty() && altoNotes.all { VocalPartRange.ALTO.contains(it.midi) })
        assertTrue(tenorNotes.isNotEmpty() && tenorNotes.all { VocalPartRange.TENOR.contains(it.midi) })
        assertTrue(bassNotes.isNotEmpty() && bassNotes.all { VocalPartRange.BASS.contains(it.midi) })
    }

    @Test
    fun blankStudioProject_startsCompletelyEmptyWithoutSampleTracks() {
        val blank = createBlankStudioProject()
        assertTrue("Blank project must have no pre-filled demo tracks", blank.tracks.isEmpty())
    }
}
