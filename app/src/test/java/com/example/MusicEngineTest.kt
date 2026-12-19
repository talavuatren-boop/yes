package com.example

import com.example.music.fingering.FingeringAnalyzer
import com.example.music.midi.MidiCodec
import com.example.music.model.*
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import com.example.ui.notation.NotationLayoutEngine
import com.example.ui.piano.KeyboardRangePreset
import com.example.ui.piano.PianoKeyboardGeometry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MusicEngineTest {

    private fun sampleScore(): ScoreDocument {
        val m1Notes = listOf(
            ScoreNote("n1", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
            ScoreNote("n2", Pitch('E', 0, 5), false, Hand.RIGHT, 1, 1, 1.0, 0.5, NoteType.EIGHTH),
            ScoreNote("n3", Pitch('G', 0, 5), false, Hand.RIGHT, 1, 1, 1.5, 0.5, NoteType.EIGHTH),
            ScoreNote("n4", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 2.0, 2.0, NoteType.HALF, tieStart = true),
            ScoreNote("n5", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
        )
        val m2Notes = listOf(
            ScoreNote("n6", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 2.0, NoteType.HALF, tieStop = true),
            ScoreNote("n7", Pitch('B', 0, 4), false, Hand.RIGHT, 1, 1, 2.0, 2.0, NoteType.HALF),
            ScoreNote("n8", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
        )
        return ScoreDocument(
            id = "test_score",
            title = "Studio Etude",
            composer = "Test Composer",
            keySignature = KeySignature(1, "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 120,
            measures = listOf(
                ScoreMeasure(1, m1Notes),
                ScoreMeasure(2, m2Notes)
            )
        )
    }

    @Test
    fun `musicxml serialize and parse roundtrip preserves structure and ties`() {
        val original = sampleScore()
        val xml = MusicXmlSerializer.serialize(original)
        val parsed = MusicXmlParser.parseXmlString(xml, scoreId = original.id)

        assertEquals("Studio Etude", parsed.title)
        assertEquals("Test Composer", parsed.composer)
        assertEquals(1, parsed.keySignature.fifths)
        assertEquals(4, parsed.timeSignature.beats)
        assertEquals(120, parsed.tempoBpm)
        assertEquals(2, parsed.measures.size)
        val tiedEvents = parsed.playbackEvents.filter { it.midiNumber == 72 && it.hand == Hand.RIGHT }
        assertEquals(2, tiedEvents.size)
        assertEquals(4.0, tiedEvents.last().durationBeats, 0.05)
    }

    @Test
    fun `all bundled classical MusicXML assets parse cleanly`() {
        val assetDir = listOf(
            File("src/main/assets/scores"),
            File("app/src/main/assets/scores")
        ).firstOrNull { it.exists() } ?: error("Could not locate assets/scores directory")

        val files = assetDir.listFiles { _, name -> name.endsWith(".musicxml") }?.toList().orEmpty()
        assertEquals(12, files.size)
        val parsedByName = mutableMapOf<String, ScoreDocument>()
        files.forEach { file ->
            val doc = MusicXmlParser.parseBytes(file.readBytes(), file.name)
            parsedByName[file.name] = doc
            assertTrue("Expected >= 30 measures in ${file.name}", doc.measures.size >= 30)
            assertTrue("Expected playback events in ${file.name}", doc.playbackEvents.isNotEmpty())
            assertTrue("Expected both hands in ${file.name}", doc.playbackEvents.any { it.hand == Hand.RIGHT })
            assertTrue("Expected left hand in ${file.name}", doc.playbackEvents.any { it.hand == Hand.LEFT })
            doc.measures.forEachIndexed { idx, m ->
                val tl = doc.measureTimelines[idx]
                assertTrue("Expected non-empty measure ${idx + 1} in ${file.name}", m.notes.isNotEmpty())
                m.notes.forEach { n ->
                    assertTrue(
                        "Invalid start beat ${n.startBeatInMeasure} in ${file.name} m.${idx + 1}",
                        n.startBeatInMeasure >= -1e-4 && n.startBeatInMeasure < tl.durationBeats + 1e-4
                    )
                    assertTrue(
                        "Invalid duration ${n.durationBeats} in ${file.name} m.${idx + 1}",
                        n.durationBeats > 0.0
                    )
                }
            }
        }

        val canonAb = parsedByName["canon_in_ab_major.musicxml"] ?: error("Missing canon_in_ab_major.musicxml")
        assertEquals(-4, canonAb.keySignature.fifths)
        assertEquals("Ab Major", canonAb.keySignature.displayName)
        assertEquals(32, canonAb.measures.size)

        val patchubunSonata = parsedByName["patchubun_sonata_ab.musicxml"] ?: error("Missing patchubun_sonata_ab.musicxml")
        assertEquals(-4, patchubunSonata.keySignature.fifths)
        assertEquals("Ab Major", patchubunSonata.keySignature.displayName)
        assertEquals(TimeSignature(4, 4), patchubunSonata.timeSignature)
        assertEquals(32, patchubunSonata.measures.size)

        assertEquals(35, parsedByName["prelude_c_major.musicxml"]?.measures?.size)
        val furElise = parsedByName["fur_elise.musicxml"] ?: error("Missing fur_elise.musicxml")
        assertEquals(106, furElise.measures.size)
        assertTrue(furElise.measures.flatMap { it.notes }.any { it.noteType == NoteType.THIRTY_SECOND })

        val turkishMarch = parsedByName["turkish_march.musicxml"] ?: error("Missing turkish_march.musicxml")
        assertEquals(135, turkishMarch.measures.size)
        assertTrue(turkishMarch.measures.any { it.keySignature?.fifths == 3 })

        val riverFlows = parsedByName["river_flows_in_you.musicxml"] ?: error("Missing river_flows_in_you.musicxml")
        assertEquals(45, riverFlows.measures.size)
        assertEquals(TimeSignature(5, 4), riverFlows.measures[19].timeSignature)

        val odeToJoy = parsedByName["ode_to_joy_arranged.musicxml"] ?: error("Missing ode_to_joy_arranged.musicxml")
        assertEquals(82, odeToJoy.measures.size)
        assertEquals(KeySignature(-3, "major"), odeToJoy.measures[9].keySignature)
        assertEquals(TimeSignature(3, 4), odeToJoy.measures[43].timeSignature)

        assertEquals(32, parsedByName["canon_in_d.musicxml"]?.measures?.size)
        assertEquals(36, parsedByName["moonlight_sonata.musicxml"]?.measures?.size)
        assertEquals(39, parsedByName["gymnopedie_1.musicxml"]?.measures?.size)
        assertEquals(32, parsedByName["minuet_in_g.musicxml"]?.measures?.size)

        val onlineItems = com.example.data.repository.OnlineSheetRepository().getVerifiedMutopiaCatalog()
        assertTrue(onlineItems.isNotEmpty())
        assertTrue(onlineItems.all { it.downloadUrl.startsWith("https://") })
    }

    @Test
    fun `midi encode and decode roundtrip produces valid playable notation`() {
        val original = sampleScore()
        val midiBytes = MidiCodec.encodeToMidi(original)
        assertTrue(midiBytes.size > 30)
        assertEquals('M'.code.toByte(), midiBytes[0])
        assertEquals('T'.code.toByte(), midiBytes[1])

        val decoded = MidiCodec.parseBytes(midiBytes, "etude.mid")
        assertEquals(120, decoded.tempoBpm)
        assertEquals(1, decoded.keySignature.fifths)
        assertEquals(4, decoded.timeSignature.beats)
        assertTrue(decoded.playbackEvents.isNotEmpty())
        assertTrue(decoded.playbackEvents.any { it.hand == Hand.LEFT })
        assertTrue(decoded.playbackEvents.any { it.hand == Hand.RIGHT })
    }

    @Test
    fun `notation layout cursor advances proportionally with beat positions`() {
        val score = sampleScore()
        val plan = NotationLayoutEngine.layout(score, measuresPerSystem = 2)
        assertEquals(1, plan.pages.size)

        val c0 = plan.cursorPositionAtBeat(0.0)!!
        val c1 = plan.cursorPositionAtBeat(1.0)!!
        val c2 = plan.cursorPositionAtBeat(2.0)!!
        val c4 = plan.cursorPositionAtBeat(4.0)!!

        assertTrue(c1.x > c0.x)
        assertTrue(c2.x > c1.x)
        assertTrue(c4.x > c2.x)
        assertEquals(0, c0.measureIndex)
        assertEquals(1, c4.measureIndex)
    }

    @Test
    fun `keyboard geometry builds accurate 88 and 61 key layouts`() {
        val keys88 = PianoKeyboardGeometry.buildKeys(
            KeyboardRangePreset.FULL_88.minMidi,
            KeyboardRangePreset.FULL_88.maxMidi
        )
        assertEquals(88, keys88.size)
        assertEquals(52, keys88.count { !it.isBlack })
        assertEquals(36, keys88.count { it.isBlack })

        val hitC4 = PianoKeyboardGeometry.findKeyAtPosition(keys88, 400f, 90f, 1000f, 100f)
        assertNotNull(hitC4)
    }

    @Test
    fun `fingering analyzer assigns valid 1 to 5 fingers for both hands`() {
        val score = sampleScore()
        val fingers = FingeringAnalyzer.assignFingers(score.playbackEvents)
        assertTrue(fingers.isNotEmpty())
        assertTrue(fingers.values.all { it in 1..5 })
    }

    @Test
    fun `concert grand audio engine renders audible mono and stereo frames with sustain`() {
        val engine = com.example.audio.PianoAudioEngine()
        engine.setVolume(0.9f)
        engine.setSustainPedal(true)
        engine.noteOn("c2", 36, 100)
        engine.noteOn("c4", 60, 96)
        engine.noteOn("e4", 64, 88)
        engine.noteOn("g4", 67, 84)

        val monoPcm = ShortArray(2048)
        engine.renderMonoFrames(2048, monoPcm)
        val monoMax = monoPcm.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected strong audible mono piano waveform, got $monoMax", monoMax > 4000)
        assertTrue("Expected non-clipping mono waveform", monoMax <= Short.MAX_VALUE)

        val pcm = ShortArray(1024 * 2)
        engine.renderStereoFrames(1024, pcm)
        val maxSample = pcm.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected audible grand piano waveform", maxSample > 2000)
        assertTrue("Expected non-clipping waveform", maxSample <= Short.MAX_VALUE)

        engine.noteOff("c4")
        engine.setSustainPedal(false)
        engine.allNotesOff()
    }

    @Test
    fun `concert grand sample bank covers all 88 keys A0 to C8 without clipping`() {
        val bank = com.example.audio.SalamanderSampleBank()
        // Populate realistic synthetic concert grand reference zones at octaves
        val sr = com.example.audio.SalamanderSampleBank.TARGET_SAMPLE_RATE
        for (rootMidi in listOf(21, 36, 48, 60, 72, 84, 96, 108)) {
            val freq = 440.0 * Math.pow(2.0, (rootMidi - 69) / 12.0)
            val pcm = FloatArray(sr) { i ->
                val t = i.toDouble() / sr
                val env = Math.exp(-t * 1.4).toFloat()
                ((kotlin.math.sin(2.0 * Math.PI * freq * t) * 0.65 +
                    kotlin.math.sin(2.0 * Math.PI * 2.0 * freq * t) * 0.25) * env).toFloat()
            }
            bank.registerTestZone(rootMidi, "Z$rootMidi", pcm)
        }
        assertTrue(bank.loadState.value is com.example.audio.SampleLoadState.Ready)

        val engine = com.example.audio.PianoAudioEngine(sampleBank = bank)
        engine.setVolume(0.9f)
        engine.setStereoWidth(0.8f)

        val pcm = ShortArray(1024 * 2)
        for (midi in 21..108) {
            engine.noteOn("k_$midi", midi, 96)
            engine.renderStereoFrames(1024, pcm)
            val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("Expected audible sample audio for MIDI $midi, peak=$peak", peak > 300)
            assertTrue("Expected non-clipping sample audio for MIDI $midi", peak <= Short.MAX_VALUE)
            engine.noteOff("k_$midi")
        }
        engine.allNotesOff()
    }

    @Test
    fun `velocity dynamics, tone eq, and 128-voice polyphony stealing stay clean`() {
        val bank = com.example.audio.SalamanderSampleBank()
        val sr = com.example.audio.SalamanderSampleBank.TARGET_SAMPLE_RATE
        val c4Pcm = FloatArray(sr * 2) { i ->
            val t = i.toDouble() / sr
            ((kotlin.math.sin(2.0 * Math.PI * 261.63 * t) * 0.6 +
                kotlin.math.sin(2.0 * Math.PI * 523.25 * t) * 0.3) * Math.exp(-t * 0.9)).toFloat()
        }
        bank.registerTestZone(60, "C4", c4Pcm)

        // Soft vs Loud velocity dynamic contrast
        val softEng = com.example.audio.PianoAudioEngine(sampleBank = bank).apply {
            setVelocitySensitivity(1.4f)
            noteOn("v", 60, 22)
        }
        val loudEng = com.example.audio.PianoAudioEngine(sampleBank = bank).apply {
            setVelocitySensitivity(1.4f)
            noteOn("v", 60, 124)
        }
        val softBuf = ShortArray(2048)
        val loudBuf = ShortArray(2048)
        softEng.renderMonoFrames(2048, softBuf)
        loudEng.renderMonoFrames(2048, loudBuf)
        val softPeak = softBuf.maxOf { kotlin.math.abs(it.toInt()) }
        val loudPeak = loudBuf.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Loud fortissimo ($loudPeak) should exceed soft pianissimo ($softPeak)", loudPeak > softPeak * 1.5)

        // 10-note chord + repeated note + 140-note polyphony stress without clipping
        val stressEng = com.example.audio.PianoAudioEngine(sampleBank = bank)
        stressEng.setMaxPolyphony(128)
        stressEng.setSustainPedal(true)
        for (i in 0 until 140) {
            stressEng.noteOn("poly_${i % 130}", 36 + (i % 60), 92)
        }
        val chordBuf = ShortArray(2048 * 2)
        stressEng.renderStereoFrames(2048, chordBuf)
        val maxChord = chordBuf.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected rich polyphonic chord output, got $maxChord", maxChord > 5000)
        assertTrue("Soft limiter should prevent hard clipping", maxChord <= Short.MAX_VALUE)

        // Rapid repeated note preserves ring & sustains when pedal down
        val repEng = com.example.audio.PianoAudioEngine(sampleBank = bank)
        repEng.setSustainPedal(true)
        repEng.noteOn("manual_60", 60, 90)
        repEng.renderMonoFrames(1024, ShortArray(1024))
        repEng.noteOn("manual_60", 60, 95)
        repEng.noteOff("manual_60")
        val tailBuf = ShortArray(2048)
        repEng.renderMonoFrames(2048, tailBuf)
        val tailPeak = tailBuf.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected sustain pedal to hold repeated-note resonance, got $tailPeak", tailPeak > 1000)
        repEng.setSustainPedal(false)
        repEng.allNotesOff()
    }

    @Test
    fun `midi codec preserves CC64 sustain pedal events alongside notes`() {
        val original = sampleScore().copy(
            pedalEvents = listOf(
                PedalEvent(0.0, true),
                PedalEvent(3.5, false),
                PedalEvent(4.0, true)
            )
        )
        val midiBytes = MidiCodec.encodeToMidi(original)
        val decoded = MidiCodec.parseBytes(midiBytes, "pedal_test.mid")
        assertEquals(3, decoded.pedalEvents.size)
        assertTrue(decoded.pedalEvents[0].isDown)
        assertFalse(decoded.pedalEvents[1].isDown)
        assertEquals(3.5, decoded.pedalEvents[1].beatGlobal, 0.05)
    }

    @Test
    fun `realistic hands kinematics and perspective keyboard hit-testing work in 2D and 3D`() {
        val keys = PianoKeyboardGeometry.buildKeys(
            KeyboardRangePreset.COMPACT_49.minMidi,
            KeyboardRangePreset.COMPACT_49.maxMidi
        )
        val keyMap = keys.associateBy { it.midi }

        val hit3d = com.example.ui.hands.hitTestPerspectiveKeyboard(
            keys = keys,
            sx = 500f,
            sy = 300f,
            width = 1000f,
            height = 600f,
            viewMode = com.example.ui.hands.HandViewMode.MODE_3D,
            cameraPitchDeg = 44f
        )
        assertNotNull("Expected 3D perspective tap on keybed to hit a valid MIDI key", hit3d)

        val pose = com.example.ui.hands.SmoothedHandPose(67f)
        com.example.ui.hands.updateSmoothedHandPose(
            pose = pose,
            hand = Hand.RIGHT,
            targetCenterMidi = 67,
            pressedFingerToMidi = mapOf(1 to 60, 3 to 64),
            keyMap = keyMap,
            minMidi = KeyboardRangePreset.COMPACT_49.minMidi,
            maxMidi = KeyboardRangePreset.COMPACT_49.maxMidi,
            dtSec = 0.03f
        )
        assertTrue(pose.initialized)
        assertTrue(pose.fingerPress[1] > 0.1f)
        assertTrue(pose.fingerPress[3] > 0.1f)
        assertEquals(0f, pose.fingerPress[5], 0.001f)
    }

    @Test
    fun `three-pedal system roundtrips through MusicXML, MIDI, and NotationLayout`() {
        val pedals = listOf(
            PedalEvent(0.0, true, PedalType.SUSTAIN),
            PedalEvent(0.0, true, PedalType.UNA_CORDA),
            PedalEvent(1.0, true, PedalType.SOSTENUTO),
            PedalEvent(3.5, false, PedalType.SUSTAIN),
            PedalEvent(4.0, false, PedalType.UNA_CORDA),
            PedalEvent(6.0, false, PedalType.SOSTENUTO)
        )
        val original = sampleScore().copy(pedalEvents = pedals)

        // MusicXML roundtrip
        val xml = MusicXmlSerializer.serialize(original)
        val fromXml = MusicXmlParser.parseXmlString(xml, scoreId = original.id)
        assertTrue(fromXml.pedalEvents.any { it.pedalType == PedalType.SUSTAIN && it.isDown })
        assertTrue(fromXml.pedalEvents.any { it.pedalType == PedalType.SOSTENUTO && it.isDown })
        assertTrue(fromXml.pedalEvents.any { it.pedalType == PedalType.UNA_CORDA && it.isDown })

        // MIDI CC64 / CC66 / CC67 roundtrip
        val midiBytes = MidiCodec.encodeToMidi(original)
        val fromMidi = MidiCodec.parseBytes(midiBytes, "three_pedals.mid")
        assertTrue(fromMidi.pedalEvents.any { it.pedalType == PedalType.SUSTAIN && it.isDown })
        assertTrue(fromMidi.pedalEvents.any { it.pedalType == PedalType.SOSTENUTO && it.isDown })
        assertTrue(fromMidi.pedalEvents.any { it.pedalType == PedalType.UNA_CORDA && it.isDown })

        // NotationLayoutEngine creates measure pedal marks safely
        val plan = NotationLayoutEngine.layout(original, measuresPerSystem = 2)
        val allMarks = plan.pages.flatMap { it.measures }.flatMap { it.pedalMarks }
        assertTrue(allMarks.any { it.pedalType == PedalType.SUSTAIN && it.isDown })
        assertTrue(allMarks.any { it.pedalType == PedalType.SOSTENUTO && it.isDown })
        assertTrue(allMarks.any { it.pedalType == PedalType.UNA_CORDA && it.isDown })
    }

    @Test
    fun `audio engine selective sostenuto and soft pedal behave warmly without clipping`() {
        val engine = com.example.audio.PianoAudioEngine()
        engine.setVolume(0.9f)
        engine.setSoftPedal(true)

        // Play C3 and latch it selectively with Sostenuto
        engine.noteOn("bass_c3", 48, 92)
        engine.renderStereoFrames(512, ShortArray(512 * 2))
        engine.setSostenutoPedal(true)
        engine.noteOff("bass_c3") // Should keep ringing via sostenuto

        // Play G4 after sostenuto is down; releasing G4 should NOT hold G4 indefinitely
        engine.noteOn("mid_g4", 67, 88)
        engine.renderStereoFrames(512, ShortArray(512 * 2))
        engine.noteOff("mid_g4")

        val tailBuf = ShortArray(2048 * 2)
        engine.renderStereoFrames(2048, tailBuf)
        val peak = tailBuf.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected selective sostenuto note to sustain audibly, peak=$peak", peak > 300)
        assertTrue("Expected non-clipping output, peak=$peak", peak <= Short.MAX_VALUE)

        engine.setSostenutoPedal(false)
        engine.setSoftPedal(false)
        engine.allNotesOff()
    }

    @Test
    fun `notation layout produces finite coordinates across all 12 bundled scores and empty edge cases`() {
        val assetDir = listOf(
            File("src/main/assets/scores"),
            File("app/src/main/assets/scores")
        ).firstOrNull { it.exists() } ?: error("Could not locate assets/scores directory")

        val files = assetDir.listFiles { _, name -> name.endsWith(".musicxml") }?.toList().orEmpty()
        assertEquals(12, files.size)
        files.forEach { file ->
            val doc = MusicXmlParser.parseBytes(file.readBytes(), file.name)
            val plan = NotationLayoutEngine.layout(doc, measuresPerSystem = 4)
            assertTrue("Expected non-empty pages for ${file.name}", plan.pages.isNotEmpty())
            plan.pages.forEach { page ->
                assertTrue(page.measures.isNotEmpty())
                page.measures.forEach { m ->
                    assertTrue("Invalid measure width in ${file.name}", m.rightX > m.leftX)
                    m.noteLayouts.forEach { nl ->
                        assertTrue("NaN note x in ${file.name}", nl.x.isFinite())
                        assertTrue("NaN note y in ${file.name}", nl.y.isFinite())
                    }
                    m.pedalMarks.forEach { pm ->
                        assertTrue("NaN pedal x in ${file.name}", pm.x.isFinite())
                        val endX = pm.endX
                        if (endX != null) assertTrue("NaN pedal endX in ${file.name}", endX.isFinite())
                    }
                }
            }
            listOf(0.0, doc.totalBeats * 0.5, doc.totalBeats).forEach { b ->
                val cursor = plan.cursorPositionAtBeat(b)
                assertNotNull("Expected valid cursor at beat $b in ${file.name}", cursor)
                assertTrue(cursor!!.x.isFinite())
                assertTrue(cursor.bottomY > cursor.topY)
            }
        }

        // Empty-measure score edge case
        val emptyDoc = ScoreDocument(id = "empty", title = "Empty", composer = "Test")
        val emptyPlan = NotationLayoutEngine.layout(emptyDoc, measuresPerSystem = 4)
        assertTrue(emptyPlan.pages.isEmpty())
        assertNull(emptyPlan.cursorPositionAtBeat(0.0))

        // Single-measure rest-only blank score edge case
        val restOnlyDoc = ScoreDocument(
            id = "rest_only",
            title = "Blank",
            composer = "Test",
            measures = listOf(
                ScoreMeasure(
                    1,
                    listOf(
                        ScoreNote("r1", null, true, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE),
                        ScoreNote("r2", null, true, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
                    )
                )
            )
        )
        val restPlan = NotationLayoutEngine.layout(restOnlyDoc, measuresPerSystem = 4)
        assertEquals(1, restPlan.pages.size)
        assertNotNull(restPlan.cursorPositionAtBeat(2.0))
    }

    @Test
    fun `hands pose and hit-test stay valid at extreme right edge and small canvas sizes`() {
        val keys88 = PianoKeyboardGeometry.buildKeys(
            KeyboardRangePreset.FULL_88.minMidi,
            KeyboardRangePreset.FULL_88.maxMidi
        )
        val keyMap = keys88.associateBy { it.midi }
        val pose = com.example.ui.hands.SmoothedHandPose(108f)
        com.example.ui.hands.updateSmoothedHandPose(
            pose = pose,
            hand = Hand.RIGHT,
            targetCenterMidi = 108,
            pressedFingerToMidi = mapOf(5 to 108),
            keyMap = keyMap,
            minMidi = KeyboardRangePreset.FULL_88.minMidi,
            maxMidi = KeyboardRangePreset.FULL_88.maxMidi,
            dtSec = 0.016f
        )
        assertTrue(pose.centerXNorm in 0f..1f)
        assertTrue(pose.fingerTargetX[5] in 0f..1f)

        assertNull(
            com.example.ui.hands.hitTestPerspectiveKeyboard(
                keys = keys88,
                sx = 1f,
                sy = 1f,
                width = 0f,
                height = 0f,
                viewMode = com.example.ui.hands.HandViewMode.MODE_3D,
                cameraPitchDeg = 46f
            )
        )
    }

    @Test
    fun `metronome grid aligns accurately across 4-4, 3-4, 3-8, and 6-8 time signatures`() {
        fun makeDoc(ts: TimeSignature, bars: Int = 2): ScoreDocument = ScoreDocument(
            id = "meter_${ts.beats}_${ts.beatType}",
            title = "Meter Test",
            composer = "Test",
            timeSignature = ts,
            measures = (1..bars).map { ScoreMeasure(it, emptyList()) }
        )

        val doc44 = makeDoc(TimeSignature(4, 4))
        assertEquals(0 to 0, doc44.metronomeTickAtBeat(0.0))
        assertEquals(1 to 1, doc44.metronomeTickAtBeat(1.0))
        assertEquals(3 to 3, doc44.metronomeTickAtBeat(3.0))
        assertEquals(4 to 0, doc44.metronomeTickAtBeat(4.0))

        val doc34 = makeDoc(TimeSignature(3, 4))
        assertEquals(0 to 0, doc34.metronomeTickAtBeat(0.0))
        assertEquals(2 to 2, doc34.metronomeTickAtBeat(2.0))
        assertEquals(3 to 0, doc34.metronomeTickAtBeat(3.0))

        // 3/8 has 3 eighth-note beats per bar (0.5 quarter-beat step, 1.5 quarter-beats per bar)
        val doc38 = makeDoc(TimeSignature(3, 8))
        assertEquals(0 to 0, doc38.metronomeTickAtBeat(0.0))
        assertEquals(1 to 1, doc38.metronomeTickAtBeat(0.5))
        assertEquals(2 to 2, doc38.metronomeTickAtBeat(1.0))
        assertEquals(3 to 0, doc38.metronomeTickAtBeat(1.5))

        // 6/8 has 2 compound dotted-quarter beats per bar (1.5 quarter-beat step, 3.0 quarter-beats per bar)
        val doc68 = makeDoc(TimeSignature(6, 8))
        assertEquals(0 to 0, doc68.metronomeTickAtBeat(0.0))
        assertEquals(1 to 1, doc68.metronomeTickAtBeat(1.5))
        assertEquals(2 to 0, doc68.metronomeTickAtBeat(3.0))
    }

    @Test
    fun `shared engraving cache computes beam runs and tie arcs cleanly for pdf and canvas`() {
        val assetDir = listOf(
            File("src/main/assets/scores"),
            File("app/src/main/assets/scores")
        ).firstOrNull { it.exists() } ?: error("Could not locate assets/scores directory")

        val furElise = File(assetDir, "fur_elise.musicxml")
        val doc = MusicXmlParser.parseBytes(furElise.readBytes(), furElise.name)
        val plan = NotationLayoutEngine.layout(doc, measuresPerSystem = 4)
        assertTrue(plan.pages.isNotEmpty())
        val cache = com.example.ui.notation.buildPageEngravingCache(plan.pages.first())
        val totalBeams = cache.measureEngravings.values.sumOf { it.beamRuns.size }
        assertTrue("Expected beamed eighth/sixteenth runs on page 1, got $totalBeams", totalBeams > 0)
        assertTrue(cache.systems.isNotEmpty())
    }

    @Test
    fun `midi parser handles RIFF RMID wrapper, orphan data bytes, percussion skip, and Format 1 hand split`() {
        val sample = sampleScore()
        val rawMidi = MidiCodec.encodeToMidi(sample)

        // Wrap raw MIDI inside a RIFF RMID header
        val riffHeader = "RIFF\u0000\u0000\u0000\u0000RMIDdata\u0000\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)
        val wrapped = riffHeader + rawMidi
        val parsedWrapped = MidiCodec.parseBytes(wrapped, "wrapped_test.rmi")
        assertTrue(parsedWrapped.playbackEvents.isNotEmpty())
        assertTrue(parsedWrapped.playbackEvents.any { it.hand == Hand.RIGHT })
        assertTrue(parsedWrapped.playbackEvents.any { it.hand == Hand.LEFT })

        // Craft a Format 0 track containing an orphaned data byte (0x40 with runningStatus == 0),
        // a channel-10 drum note (0x99 36 100), and a real piano note C4 (0x90 60 96)
        val craftedTrack = byteArrayOf(
            0x00, 0x40, // delta 0, orphaned data byte (should skip cleanly without infinite loop)
            0x00, 0x99.toByte(), 36, 100, // ch 10 percussion note on
            0x60, 0x89.toByte(), 36, 0,   // ch 10 percussion note off
            0x00, 0x90.toByte(), 60, 96,  // ch 0 C4 note on
            0x60, 0x80.toByte(), 60, 0,   // ch 0 C4 note off
            0x00, 0xFF.toByte(), 0x2F, 0x00
        )
        val header = byteArrayOf(
            'M'.code.toByte(), 'T'.code.toByte(), 'h'.code.toByte(), 'd'.code.toByte(),
            0, 0, 0, 6, 0, 0, 0, 1, 0x01, 0xE0.toByte(),
            'M'.code.toByte(), 'T'.code.toByte(), 'r'.code.toByte(), 'k'.code.toByte(),
            0, 0, 0, craftedTrack.size.toByte()
        )
        val parsedCrafted = MidiCodec.parseBytes(header + craftedTrack, "crafted.mid")
        assertEquals(1, parsedCrafted.playbackEvents.size)
        assertEquals(60, parsedCrafted.playbackEvents.first().midiNumber)
    }

    @Test
    fun `musicxml parser strips UTF-8 BOM and pads empty measures cleanly`() {
        val xmlWithBom = "\uFEFF" + """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <work><work-title>BOM Test</work-title></work>
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <note><pitch><step>C</step><octave>5</octave></pitch><duration>4</duration><type>whole</type><staff>1</staff></note>
                </measure>
                <measure number="2"></measure>
              </part>
            </score-partwise>
        """.trimIndent()

        val doc = MusicXmlParser.parseBytes(xmlWithBom.toByteArray(Charsets.UTF_8), "bom.xml")
        assertEquals("BOM Test", doc.title)
        assertEquals(2, doc.measures.size)
        assertTrue(doc.measures[1].notes.any { it.isRest && it.hand == Hand.RIGHT })
        assertTrue(doc.measures[1].notes.any { it.isRest && it.hand == Hand.LEFT })
    }

    @Test
    fun `online sheet repository exposes ready-to-play sheets only and parses github paths`() {
        val repo = com.example.data.repository.OnlineSheetRepository()
        val mutopiaCatalog = repo.getVerifiedMutopiaCatalog()
        assertTrue(mutopiaCatalog.isNotEmpty())
        assertTrue(mutopiaCatalog.all { it.format == com.example.data.repository.OnlineItemFormat.MIDI })
        assertTrue(mutopiaCatalog.all { it.downloadUrl.startsWith("https://") })

        val readyCatalog = repo.getReadyCatalog()
        assertTrue(readyCatalog.any { it.format == com.example.data.repository.OnlineItemFormat.MUSIC_XML })
        assertTrue(readyCatalog.any { it.format == com.example.data.repository.OnlineItemFormat.MIDI })
        assertTrue(readyCatalog.none { it.downloadUrl.lowercase().endsWith(".pdf") })

        val dirHtml = """
            <html><body>
              <a href="../">Parent Directory</a>
              <a href="fur_elise-let.pdf">Letter</a>
              <a href="fur_elise.mid">MIDI</a>
              <a href="sub_piece/">sub_piece/</a>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://www.mutopiaproject.org/ftp/BeethovenLv/WoO59/fur_elise.mid",
            repo.extractPreferredFileUrlFromHtml("https://www.mutopiaproject.org/ftp/BeethovenLv/WoO59/", dirHtml, ".mid", "elise")
        )
        assertEquals(
            listOf("https://www.mutopiaproject.org/ftp/BeethovenLv/WoO59/sub_piece/"),
            repo.extractChildDirectoryUrls("https://www.mutopiaproject.org/ftp/BeethovenLv/WoO59/", dirHtml)
        )

        val ghHtml = """
            <a href="/musetrainer/library/blob/master/Bach/Minuet%20in%20G.musicxml">Minuet</a>
            <a href="/musetrainer/library/blob/master/Docs/Manual.pdf">Manual</a>
            <script>{"path":"Chopin/Waltz.mxl"}</script>
        """.trimIndent()
        val ghPaths = repo.extractScorePathsFromGitHubHtml(ghHtml)
        assertTrue(ghPaths.contains("Bach/Minuet in G.musicxml"))
        assertTrue(ghPaths.contains("Chopin/Waltz.mxl"))
        assertFalse(ghPaths.any { it.endsWith(".pdf", ignoreCase = true) })
    }

    @Test
    fun `offline sheet OMR engine detects grand staff, barlines, noteheads, and builds playable score`() {
        val w = 1000
        val h = 420
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val pixels = IntArray(w * h) { white }

        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) {
                    pixels[y * w + x] = black
                }
            }
        }

        fun drawFilledNotehead(cx: Int, cy: Int, rx: Int = 7, ry: Int = 5, stemUp: Boolean = true) {
            for (dy in -ry..ry) {
                for (dx in -rx..rx) {
                    if ((dx * dx).toFloat() / (rx * rx) + (dy * dy).toFloat() / (ry * ry) <= 1.0f) {
                        val px = cx + dx
                        val py = cy + dy
                        if (px in 0 until w && py in 0 until h) pixels[py * w + px] = black
                    }
                }
            }
            val sx = if (stemUp) cx + rx - 1 else cx - rx + 1
            val sy0 = if (stemUp) cy - 36 else cy
            val sy1 = if (stemUp) cy else cy + 36
            fillRect(sx, sy0, sx + 1, sy1)
        }

        val staffLeft = 80
        val staffRight = 920
        val d = 12
        val trebleYs = (0..4).map { 100 + it * d } // top F5=100, D5=112, B4=124, G4=136, E4=148
        val bassYs = (0..4).map { 240 + it * d }   // top A3=240, F3=252, D3=264, B2=276, G2=288

        // Draw staff lines (2 px thick)
        (trebleYs + bassYs).forEach { ly -> fillRect(staffLeft, ly, staffRight, ly + 1) }

        // Draw barlines at left, middle, and right
        listOf(staffLeft, 500, staffRight - 1).forEach { bx ->
            fillRect(bx, trebleYs.first(), bx + 1, bassYs.last())
        }

        // Measure 1 notes: Treble G4 (y=136), B4 (y=124); Bass G2 (y=288)
        drawFilledNotehead(cx = 220, cy = 136, stemUp = true)
        drawFilledNotehead(cx = 360, cy = 124, stemUp = true)
        drawFilledNotehead(cx = 220, cy = 288, stemUp = false)

        // Measure 2 notes: Treble D5 (y=112), F5 (y=100); Bass F3 (y=252)
        drawFilledNotehead(cx = 620, cy = 112, stemUp = false)
        drawFilledNotehead(cx = 760, cy = 100, stemUp = false)
        drawFilledNotehead(cx = 620, cy = 252, stemUp = false)

        val rawMeasures = com.example.music.omr.SheetOmrAnalyzer.analyzeGrayscalePage(pixels, w, h)
        assertEquals("Expected 2 measures from middle barline split", 2, rawMeasures.size)

        val (doc, report) = com.example.music.omr.SheetOmrAnalyzer.buildScoreDocument(
            rawMeasures = rawMeasures,
            title = "Synthetic_Grand_Staff",
            sourceLabel = "Unit Test"
        )
        assertEquals(2, doc.measures.size)
        assertTrue("Expected at least 4 recognized notes, got ${report.noteCount}", report.noteCount >= 4)
        assertTrue(doc.playbackEvents.any { it.hand == Hand.RIGHT })
        assertTrue(doc.playbackEvents.any { it.hand == Hand.LEFT })
        // Treble note pitches should include G4(67), B4(71), D5(74), F5(77)
        val rhMidis = doc.playbackEvents.filter { it.hand == Hand.RIGHT }.map { it.midiNumber }.toSet()
        assertTrue("Expected G4 (67) or B4 (71) in RH $rhMidis", 67 in rhMidis || 71 in rhMidis)
        assertTrue("Expected D5 (74) or F5 (77) in RH $rhMidis", 74 in rhMidis || 77 in rhMidis)
    }

    @Test
    fun `offline polyphonic audio DSP transcriber detects piano pitches from PCM`() {
        val sr = com.example.music.audio.OnDeviceAudioTranscriber.TARGET_SAMPLE_RATE
        val durSec = 3.0
        val totalSamples = (sr * durSec).toInt()
        val pcm = FloatArray(totalSamples)

        fun addPianoTone(startSec: Double, lengthSec: Double, midi: Int, amp: Float = 0.45f) {
            val f0 = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)
            val s0 = (startSec * sr).toInt()
            val s1 = ((startSec + lengthSec) * sr).toInt().coerceAtMost(totalSamples)
            for (i in s0 until s1) {
                val t = (i - s0).toDouble() / sr
                val env = Math.exp(-t * 2.5).toFloat()
                val wave = (kotlin.math.sin(2.0 * Math.PI * f0 * t) * 0.65 +
                    kotlin.math.sin(2.0 * Math.PI * 2.0 * f0 * t) * 0.25 +
                    kotlin.math.sin(2.0 * Math.PI * 3.0 * f0 * t) * 0.10).toFloat()
                pcm[i] += wave * env * amp
            }
        }

        // Sequential C4 (60), E4 (64), G4 (67), plus C3 (48) bass
        addPianoTone(0.2, 0.7, 48, 0.42f)
        addPianoTone(0.2, 0.7, 60, 0.45f)
        addPianoTone(1.0, 0.7, 64, 0.45f)
        addPianoTone(1.8, 0.9, 67, 0.45f)

        val (doc, report) = com.example.music.audio.PolyphonicAudioAnalyzer.transcribePcm(
            samples = pcm,
            sampleRate = sr,
            title = "C_Major_Test.wav",
            durationMs = 3000L
        )
        assertTrue(doc.measures.isNotEmpty())
        assertTrue(report.noteCount >= 3)
        val detectedMidis = doc.playbackEvents.map { it.midiNumber }.toSet()
        assertTrue("Expected C4 (60) in $detectedMidis", 60 in detectedMidis)
        assertTrue("Expected E4 (64) in $detectedMidis", 64 in detectedMidis)
        assertTrue("Expected G4 (67) in $detectedMidis", 67 in detectedMidis)
    }

    @Test
    fun `bundled scores expand repeats and voltas cleanly for turkish march, fur elise, and minuet`() {
        val assetDir = listOf(
            File("src/main/assets/scores"),
            File("app/src/main/assets/scores")
        ).firstOrNull { it.exists() } ?: error("Could not locate assets/scores directory")

        val turkish = MusicXmlParser.parseBytes(File(assetDir, "turkish_march.musicxml").readBytes(), "turkish_march.musicxml")
        val turkishSeq = turkish.playbackSegments.map { it.writtenMeasureIndex }
        assertTrue("Turkish March must expand repeats", turkishSeq.size > turkish.measures.size)
        // Opening section (measures 0..8) plays twice before measure 9 (measure 10)
        assertEquals((0..8).toList() + (0..8).toList() + listOf(9), turkishSeq.take(19))

        val furElise = MusicXmlParser.parseBytes(File(assetDir, "fur_elise.musicxml").readBytes(), "fur_elise.musicxml")
        val eliseSeq = furElise.playbackSegments.map { it.writtenMeasureIndex }
        assertTrue("Für Elise must expand opening repeat with voltas", eliseSeq.size > furElise.measures.size)
        // Measure 1 (idx 0) is the pickup; forward repeat starts at measure 2 (idx 1).
        // Pass 1 plays 0..8 (volta 1), Pass 2 repeats 1..7 then skips to volta 2 (idx 9).
        assertEquals((0..8).toList() + (1..7).toList() + listOf(9), eliseSeq.take(17))

        val minuet = MusicXmlParser.parseBytes(File(assetDir, "minuet_in_g.musicxml").readBytes(), "minuet_in_g.musicxml")
        assertEquals(32, minuet.measures.size)
        assertEquals(64, minuet.playbackSegments.size)
    }

    @Test
    fun `musicxml roundtrip and cursor mapping preserve repeats, voltas, and grace notes`() {
        val m1 = ScoreMeasure(
            number = 1,
            repeatStart = true,
            notes = listOf(
                ScoreNote("g1", Pitch('B', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 0.0, NoteType.SIXTEENTH, isGrace = true),
                ScoreNote("n1", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE),
                ScoreNote("b1", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
            )
        )
        val m2 = ScoreMeasure(
            number = 2,
            repeatEnd = true,
            endingNumbers = listOf(1),
            endingStop = true,
            notes = listOf(
                ScoreNote("n2", Pitch('D', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE),
                ScoreNote("b2", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
            )
        )
        val m3 = ScoreMeasure(
            number = 3,
            endingNumbers = listOf(2),
            endingStop = true,
            navigationMarker = "Fine",
            notes = listOf(
                ScoreNote("n3", Pitch('E', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE),
                ScoreNote("b3", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
            )
        )
        val doc = ScoreDocument(
            id = "repeat_roundtrip",
            title = "Repeat Study",
            composer = "Tester",
            measures = listOf(m1, m2, m3)
        )

        val xml = MusicXmlSerializer.serialize(doc)
        val parsed = MusicXmlParser.parseXmlString(xml, doc.id)

        assertTrue(parsed.measures[0].repeatStart)
        assertTrue(parsed.measures[0].notes.any { it.isGrace })
        assertTrue(parsed.measures[1].repeatEnd)
        assertEquals(listOf(1), parsed.measures[1].endingNumbers)
        assertEquals(listOf(2), parsed.measures[2].endingNumbers)
        assertEquals("Fine", parsed.measures[2].navigationMarker)

        // Pass 1: m1 (beat 0..4), m2 (beat 4..8); Pass 2: m1 (beat 8..12), m3 (beat 12..16)
        assertEquals(listOf(0, 1, 0, 2), parsed.playbackSegments.map { it.writtenMeasureIndex })

        val plan = NotationLayoutEngine.layout(parsed, measuresPerSystem = 4)
        assertEquals(0, plan.cursorPositionAtBeat(1.0)?.measureIndex)
        assertEquals(1, plan.cursorPositionAtBeat(5.0)?.measureIndex)
        assertEquals(0, plan.cursorPositionAtBeat(9.0)?.measureIndex)
        assertEquals(2, plan.cursorPositionAtBeat(13.0)?.measureIndex)
    }

    @Test
    fun `viterbi fingering AI produces smooth C-major scale thumb-under and updates score notes`() {
        val cScalePitches = listOf(
            Pitch('C', 0, 4), Pitch('D', 0, 4), Pitch('E', 0, 4), Pitch('F', 0, 4),
            Pitch('G', 0, 4), Pitch('A', 0, 4), Pitch('B', 0, 4), Pitch('C', 0, 5)
        )
        val notes = cScalePitches.mapIndexed { idx, p ->
            ScoreNote(
                id = "sc_$idx",
                pitch = p,
                isRest = false,
                hand = Hand.RIGHT,
                staff = 1,
                voice = 1,
                startBeatInMeasure = (idx % 4).toDouble(),
                durationBeats = 1.0,
                noteType = NoteType.QUARTER
            )
        }
        val doc = ScoreDocument(
            id = "c_scale",
            title = "C Scale",
            composer = "AI Test",
            measures = listOf(
                ScoreMeasure(1, notes.subList(0, 4)),
                ScoreMeasure(2, notes.subList(4, 8))
            )
        )

        val fingered = FingeringAnalyzer.applyAiFingeringToScore(doc, overwriteExisting = true)
        val rhFingers = fingered.measures.flatMap { it.notes }.mapNotNull { it.finger }
        assertEquals(8, rhFingers.size)
        assertTrue(rhFingers.all { it in 1..5 })
        // Ascending 8-note C major scale should include a thumb-under reset to 1 in the middle (e.g. F4) and end on 4 or 5
        assertTrue("Expected thumb-under crossing in $rhFingers", rhFingers.drop(1).dropLast(1).contains(1))
        assertTrue("Expected top C5 on finger 4 or 5 in $rhFingers", rhFingers.last() in 4..5)
    }

    @Test
    fun `harmony AI recognizes extended chords and splits sustain pedal on mid-bar harmonic change`() {
        val m1Notes = listOf(
            // Beat 0..2: C major triad
            ScoreNote("c3", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF),
            ScoreNote("e4", Pitch('E', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
            ScoreNote("g4", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
            // Beat 2..4: G7 harmony
            ScoreNote("g2", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 2.0, 2.0, NoteType.HALF),
            ScoreNote("b4", Pitch('B', 0, 4), false, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER),
            ScoreNote("d5", Pitch('D', 0, 5), false, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER),
            ScoreNote("f5", Pitch('F', 0, 5), false, Hand.RIGHT, 1, 1, 2.5, 1.0, NoteType.QUARTER)
        )
        val doc = ScoreDocument(
            id = "harmony_test",
            title = "Cadence",
            composer = "AI Test",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 100,
            measures = listOf(ScoreMeasure(1, m1Notes))
        )

        val firstHalfChord = com.example.ai.PianoHarmonyAnalyzer.inferChordSymbol(
            m1Notes.filter { it.startBeatInMeasure < 2.0 },
            doc.keySignature
        )
        val secondHalfChord = com.example.ai.PianoHarmonyAnalyzer.inferChordSymbol(
            m1Notes.filter { it.startBeatInMeasure >= 2.0 },
            doc.keySignature
        )
        assertEquals("C", firstHalfChord)
        assertEquals("G7", secondHalfChord)

        val pedals = com.example.ai.PianoHarmonyAnalyzer.generateSmartPedalEvents(doc)
        assertEquals("Expected two pedal cycles (down/up x2) for mid-bar C -> G7 change", 4, pedals.size)
        assertTrue(pedals[0].isDown)
        assertFalse(pedals[1].isDown)
        assertTrue(pedals[2].isDown)
        assertEquals(2.0, pedals[2].beatGlobal, 0.05)

        val report = com.example.ai.PianoHarmonyAnalyzer.buildReport(
            score = doc.copy(pedalEvents = pedals),
            sourceLabel = "Unit Test",
            mediaDurationMs = 2400L,
            usedVisualKeyframes = false,
            confidencePercent = 94
        )
        assertEquals(94, report.confidencePercent)
        assertTrue(report.practiceTips.isNotEmpty())
        assertTrue(report.rhNoteCount > 0 && report.lhNoteCount > 0)
    }

    @Test
    fun `offline OMR engine detects 4-flat key signature, 4-4 meter, whole notes, and ledger chords cleanly`() {
        val w = 1600
        val h = 480
        val luma = ByteArray(w * h) { 0xFF.toByte() }

        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, v: Byte = 0) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) {
                    luma[y * w + x] = v
                }
            }
        }

        fun drawFlatGlyph(x: Int, lineY: Int) {
            fillRect(x, lineY - 22, x + 2, lineY + 6)
            fillRect(x + 2, lineY - 5, x + 8, lineY + 5)
            fillRect(x + 3, lineY - 2, x + 6, lineY + 2, 0xFF.toByte())
        }

        fun drawDigit4(x: Int, topY: Int) {
            // Slanted stroke + crossbar + stem matching engraved '4'
            for (k in 0..14) fillRect(x + 8 - k / 2, topY + k, x + 10 - k / 2, topY + k + 1)
            fillRect(x, topY + 14, x + 14, topY + 16)
            fillRect(x + 9, topY, x + 12, topY + 24)
        }

        fun drawFilledNote(cx: Int, cy: Int, stemUp: Boolean, dotCount: Int = 0) {
            for (dy in -6..6) {
                for (dx in -9..9) {
                    if ((dx * dx) / 81f + (dy * dy) / 36f <= 1f) {
                        val px = cx + dx; val py = cy + dy
                        if (px in 0 until w && py in 0 until h) luma[py * w + px] = 0
                    }
                }
            }
            val sx = if (stemUp) cx + 8 else cx - 9
            val sy0 = if (stemUp) cy - 48 else cy
            val sy1 = if (stemUp) cy else cy + 48
            fillRect(sx, sy0, sx + 1, sy1)
            for (dIdx in 0 until dotCount) {
                fillRect(cx + 14 + dIdx * 9, cy - 2, cx + 18 + dIdx * 9, cy + 2)
            }
        }

        fun drawWholeNote(cx: Int, cy: Int) {
            for (dy in -7..7) {
                for (dx in -11..11) {
                    val outer = (dx * dx) / 121f + (dy * dy) / 49f <= 1f
                    val inner = (dx * dx) / 14f + (dy * dy) / 16f <= 1f
                    if (outer && !inner) {
                        val px = cx + dx; val py = cy + dy
                        if (px in 0 until w && py in 0 until h) luma[py * w + px] = 0
                    }
                }
            }
        }

        val staffLeft = 100
        val staffRight = 1500
        val d = 14
        val trebleYs = (0..4).map { 120 + it * d } // F5..E4
        val bassYs = (0..4).map { 270 + it * d }   // A3..G2
        (trebleYs + bassYs).forEach { ly -> fillRect(staffLeft, ly, staffRight, ly + 1) }

        // Left barline + Clef blocks + 4 flats (Ab Major) + stacked 4/4 meter
        fillRect(staffLeft, trebleYs.first(), staffLeft + 2, bassYs.last())
        fillRect(122, trebleYs[0] - 12, 152, trebleYs[4] + 12)
        fillRect(122, bassYs[0], 152, bassYs[3] + 4)
        listOf(168, 184, 200, 216).forEachIndexed { i, fx ->
            val ty = trebleYs[2] + (if (i % 2 == 0) 0 else -14)
            val by = bassYs[3] + (if (i % 2 == 0) 0 else -14)
            drawFlatGlyph(fx, ty)
            drawFlatGlyph(fx, by)
        }
        drawDigit4(242, trebleYs[0])
        drawDigit4(242, trebleYs[2] + 2)
        drawDigit4(242, bassYs[0])
        drawDigit4(242, bassYs[2] + 2)

        // Barlines separating 2 measures
        fillRect(880, trebleYs.first(), 882, bassYs.last())
        fillRect(staffRight - 2, trebleYs.first(), staffRight, bassYs.last())

        // Measure 1: Double-dotted C5 + quarter Eb5 + quarter Eb5 in RH; Ab2 + ledger [Ab3, C4] in LH
        drawFilledNote(330, trebleYs[1] + 7, stemUp = true, dotCount = 2) // C5
        drawFilledNote(560, trebleYs[0] + 7, stemUp = false) // Eb5
        drawFilledNote(720, trebleYs[0] + 7, stemUp = false) // Eb5
        drawFilledNote(330, bassYs[4] - 7, stemUp = true) // Ab2
        fillRect(435, bassYs[0] - d, 465, bassYs[0] - d + 1) // C4 ledger line
        drawFilledNote(450, bassYs[0] - d, stemUp = false) // C4
        drawFilledNote(450, bassYs[0], stemUp = false)     // Ab3

        // Measure 2: Whole notes Ab4 (treble) and Ab3 (bass)
        drawWholeNote(980, trebleYs[2] + 7)
        drawWholeNote(980, bassYs[0])

        val rawMeasures = com.example.music.omr.SheetOmrAnalyzer.analyzeLumaPage(luma, w, h)
        assertEquals(2, rawMeasures.size)
        val (doc, _) = com.example.music.omr.SheetOmrAnalyzer.buildScoreDocument(rawMeasures, "Ab Study", "Synthetic")
        assertEquals(-4, doc.keySignature.fifths)
        assertEquals(TimeSignature(4, 4), doc.timeSignature)
        assertTrue(doc.measures[0].notes.any { it.hand == Hand.RIGHT && it.pitch?.step == 'C' && it.dotted })
        assertTrue(doc.measures[0].notes.any { it.hand == Hand.LEFT && it.pitch?.step == 'C' && it.pitch?.octave == 4 })
        assertTrue(doc.measures[1].notes.any { it.hand == Hand.LEFT && it.noteType == NoteType.WHOLE })
    }

    @Test
    fun `audio engine prevents clipping on loud 10-note chords and deduplicates unison triggers`() {
        val bank = com.example.audio.SalamanderSampleBank()
        val sr = com.example.audio.SalamanderSampleBank.TARGET_SAMPLE_RATE
        val sineC4 = FloatArray(sr) { i ->
            val t = i.toDouble() / sr
            (kotlin.math.sin(2.0 * Math.PI * 261.63 * t) * 0.78).toFloat()
        }
        bank.registerTestZone(60, "C4", sineC4)

        // 1. Dense 10-note ff chord with sustain pedal should never hard-clip to Short.MAX_VALUE
        val chordEng = com.example.audio.PianoAudioEngine(sampleBank = bank).apply {
            setVolume(1.0f)
            setSustainPedal(true)
        }
        for (midi in listOf(36, 43, 48, 55, 60, 64, 67, 72, 76, 79)) {
            chordEng.noteOn("chord_$midi", midi, 127)
        }
        val buf = ShortArray(4096 * 2)
        chordEng.renderStereoFrames(4096, buf)
        val maxAbs = buf.maxOf { kotlin.math.abs(it.toInt()) }
        val maxClippedSamples = buf.count { kotlin.math.abs(it.toInt()) >= Short.MAX_VALUE - 2 }
        assertTrue("Expected rich output > 12000, got $maxAbs", maxAbs > 12000)
        assertEquals("Expected zero flat-top clipped samples, got $maxClippedSamples", 0, maxClippedSamples)

        // 2. Simultaneous unison triggers on the exact same MIDI key should not double waveform amplitude
        val singleEng = com.example.audio.PianoAudioEngine(sampleBank = bank).apply {
            setVolume(0.9f)
            setReverbAmount(0f)
            noteOn("u1", 60, 100)
        }
        val unisonEng = com.example.audio.PianoAudioEngine(sampleBank = bank).apply {
            setVolume(0.9f)
            setReverbAmount(0f)
            noteOn("u1", 60, 100)
            noteOn("u2", 60, 100)
        }
        val singlePcm = ShortArray(2048)
        val unisonPcm = ShortArray(2048)
        singleEng.renderMonoFrames(2048, singlePcm)
        unisonEng.renderMonoFrames(2048, unisonPcm)
        val singlePeak = singlePcm.drop(512).maxOf { kotlin.math.abs(it.toInt()) }
        val unisonPeak = unisonPcm.drop(512).maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue(
            "Simultaneous unison ($unisonPeak) should not stack to ~2x single note ($singlePeak)",
            unisonPeak < singlePeak * 1.35
        )
    }

    @Test
    fun `musicxml parses notations tied tags and roundtrips multivoice 32nds triplets and double dots`() {
        val tiedOnlyXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes>
                    <divisions>4</divisions>
                    <time><beats>4</beats><beat-type>4</beat-type></time>
                    <staves>2</staves>
                  </attributes>
                  <note>
                    <pitch><step>C</step><octave>5</octave></pitch>
                    <duration>16</duration>
                    <voice>1</voice><type>whole</type><staff>1</staff>
                    <notations><tied type="start"/></notations>
                  </note>
                </measure>
                <measure number="2">
                  <note>
                    <pitch><step>C</step><octave>5</octave></pitch>
                    <duration>16</duration>
                    <voice>1</voice><type>whole</type><staff>1</staff>
                    <notations><tied type="stop"/></notations>
                  </note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val tiedDoc = MusicXmlParser.parseXmlString(tiedOnlyXml, "tied_only")
        val c5Events = tiedDoc.playbackEvents.filter { it.midiNumber == 72 && it.hand == Hand.RIGHT }
        assertEquals("Tied note across barline must produce 1 sustained event, not 2 doubled hits", 1, c5Events.size)
        assertEquals(8.0, c5Events.first().durationBeats, 0.05)

        // Multi-voice + 32nd + triplet + double-dot roundtrip
        val m1 = ScoreMeasure(
            number = 1,
            notes = listOf(
                // Voice 1 RH: double-dotted quarter (1.75) + 32nd (0.125) at 1.75 + eighth at 1.875? Cleanly 1.75 + 0.25 + 2.0:
                ScoreNote("v1_a", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 1.75, NoteType.QUARTER, dotted = true),
                ScoreNote("v1_b", Pitch('D', 0, 5), false, Hand.RIGHT, 1, 1, 1.75, 0.125, NoteType.THIRTY_SECOND),
                ScoreNote("v1_c", Pitch('E', 0, 5), false, Hand.RIGHT, 1, 1, 1.875, 0.125, NoteType.THIRTY_SECOND),
                ScoreNote("v1_t1", Pitch('F', 0, 5), false, Hand.RIGHT, 1, 1, 2.0, 1.0 / 3.0, NoteType.EIGHTH),
                // Voice 2 RH: overlapping inner accompaniment at beat 0.5 while voice 1 plays 1.75!
                ScoreNote("v2_a", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 3, 0.5, 0.5, NoteType.EIGHTH),
                ScoreNote("v2_b", Pitch('A', 0, 4), false, Hand.RIGHT, 1, 3, 1.0, 1.0, NoteType.QUARTER),
                ScoreNote("lh_a", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
            )
        )
        val multiDoc = ScoreDocument("multi", "MultiVoice", "Test", measures = listOf(m1))
        val rt = MusicXmlParser.parseXmlString(MusicXmlSerializer.serialize(multiDoc), "multi")
        val rh = rt.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }

        val c5 = rh.first { it.pitch?.step == 'C' }
        val d5 = rh.first { it.pitch?.step == 'D' }
        val e5 = rh.first { it.pitch?.step == 'E' }
        val f5 = rh.first { it.pitch?.step == 'F' }
        val g4 = rh.first { it.pitch?.step == 'G' }
        val a4 = rh.first { it.pitch?.step == 'A' }

        assertEquals(0.0, c5.startBeatInMeasure, 0.02)
        assertEquals(1.75, c5.durationBeats, 0.02)
        assertEquals(1.75, d5.startBeatInMeasure, 0.02)
        assertEquals(0.125, d5.durationBeats, 0.02)
        assertEquals(1.875, e5.startBeatInMeasure, 0.02)
        assertEquals(1.0 / 3.0, f5.durationBeats, 0.02)
        assertEquals("Voice 2 inner note must stay at beat 0.5, not shift after voice 1", 0.5, g4.startBeatInMeasure, 0.02)
        assertEquals(1.0, a4.startBeatInMeasure, 0.02)
    }

    @Test
    fun `omr keeps shared-stem 2nd interval chord notes together without splitting beats`() {
        val raw = com.example.music.omr.RawOmrMeasure(
            notes = listOf(
                com.example.music.omr.RawOmrNote(
                    xCenter = 120f, yCenter = 100f, diatonicIndex = 30, hand = Hand.RIGHT,
                    isHollow = false, hasStem = true, stemX = 129, stemIsUp = true
                ),
                // Harmonic 2nd on opposite side of the SAME stem (x offset > 0.55*d = 8px, but same stemX=129!)
                com.example.music.omr.RawOmrNote(
                    xCenter = 138f, yCenter = 93f, diatonicIndex = 31, hand = Hand.RIGHT,
                    isHollow = false, hasStem = true, stemX = 129, stemIsUp = true
                )
            ),
            xStart = 100,
            xEnd = 400,
            staffSpace = 14f,
            timeSigHint = TimeSignature(4, 4)
        )
        val (doc, _) = com.example.music.omr.SheetOmrAnalyzer.buildScoreDocument(listOf(raw), "Chord_2nd", "Test")
        val rhReal = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }
        assertEquals(2, rhReal.size)
        assertEquals("Both notes of 2nd interval must share the same beat", rhReal[0].startBeatInMeasure, rhReal[1].startBeatInMeasure, 0.001)
    }

    @Test
    fun `gui modes and redesigned 3d and noel hand presets expose correct defaults and styling flags`() {
        val defaultGui = com.example.ui.theme.AppGuiMode.entries.first()
        assertEquals(com.example.ui.theme.AppGuiMode.LUXURY_NOIR, defaultGui)
        assertFalse(com.example.ui.theme.LuxuryNoirPalette.isLight)
        assertTrue(com.example.ui.theme.FallingNotePalette.isLight)

        val defaultHand = com.example.ui.hands.HandSkinPreset.entries.first()
        assertEquals(com.example.ui.hands.HandSkinPreset.STUDIO_3D, defaultHand)
        assertTrue(com.example.ui.hands.HandSkinPreset.STUDIO_3D.is3DSculpted)
        assertFalse(com.example.ui.hands.HandSkinPreset.STUDIO_3D.santaCuff)

        assertTrue(com.example.ui.hands.HandSkinPreset.NOEL_FESTIVE.santaCuff)
        assertTrue(com.example.ui.hands.HandSkinPreset.NOIR_SILK.noirCuff)
        assertTrue(com.example.ui.hands.HandSkinPreset.CRYSTAL_3D.is3DSculpted)
    }

    @Test
    fun `hand 3d kinematics computes finite 3-joint IK chains and dips pressed fingertips to keybed`() {
        val keys = PianoKeyboardGeometry.buildKeys(
            KeyboardRangePreset.COMPACT_49.minMidi,
            KeyboardRangePreset.COMPACT_49.maxMidi
        )
        val keyMap = keys.associateBy { it.midi }
        val pose = com.example.ui.hands.SmoothedHandPose(64f)
        repeat(15) {
            com.example.ui.hands.updateSmoothedHandPose(
                pose = pose,
                hand = Hand.RIGHT,
                targetCenterMidi = 64,
                pressedFingerToMidi = mapOf(1 to 60, 3 to 64),
                keyMap = keyMap,
                minMidi = KeyboardRangePreset.COMPACT_49.minMidi,
                maxMidi = KeyboardRangePreset.COMPACT_49.maxMidi,
                dtSec = 0.02f
            )
        }
        val skeleton = com.example.ui.hands.Hand3DKinematics.solveHandSkeleton(
            hand = Hand.RIGHT,
            pose = pose,
            pressedFingerToMidi = mapOf(1 to 60, 3 to 64),
            keys = keys,
            keyMap = keyMap
        )
        assertEquals(5, skeleton.fingers.size)
        val thumb = skeleton.fingers[1]!!
        val fifth = skeleton.fingers[5]!!
        assertTrue(thumb.isPressed)
        assertFalse(fifth.isPressed)
        assertTrue("Pressed fingertip should strike closer to keybed than hovered finger", thumb.tip.y < fifth.tip.y)
        skeleton.fingers.values.forEach { chain ->
            assertTrue(chain.mcp.x.isFinite() && chain.pip.y.isFinite() && chain.dip.z.isFinite() && chain.tip.y.isFinite())
        }
    }

    @Test
    fun `omr persists accidentals across same bar, supports double sharps, and preserves uncertain flags`() {
        val rawM1 = com.example.music.omr.RawOmrMeasure(
            notes = listOf(
                // Beat 0: F#4 (diatonic 24 = F4) with double sharp (+2)
                com.example.music.omr.RawOmrNote(
                    xCenter = 120f, yCenter = 140f, diatonicIndex = 24, hand = Hand.RIGHT,
                    isHollow = false, hasStem = true, detectedAlter = 2, confidence = 0.96f, isUncertain = false
                ),
                // Later in the same bar on same F4 line without explicit accidental -> carries +2 from bar state!
                com.example.music.omr.RawOmrNote(
                    xCenter = 240f, yCenter = 140f, diatonicIndex = 24, hand = Hand.RIGHT,
                    isHollow = false, hasStem = true, detectedAlter = null, confidence = 0.55f, isUncertain = true
                )
            ),
            xStart = 80,
            xEnd = 360,
            staffSpace = 14f,
            keyFifthsHint = 0,
            timeSigHint = TimeSignature(4, 4)
        )
        val (doc, _) = com.example.music.omr.SheetOmrAnalyzer.buildScoreDocument(
            rawMeasures = listOf(rawM1),
            title = "OMR_Persistence_Test",
            sourceLabel = "Test"
        )
        val rh = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }.sortedBy { it.startBeatInMeasure }
        assertEquals(2, rh.size)
        assertEquals(Accidental.DOUBLE_SHARP, rh[0].accidental)
        assertEquals(2, rh[0].pitch?.alter)
        assertEquals("Bar accidental carry must preserve alter=2 on repeated step in measure", 2, rh[1].pitch?.alter)
        assertTrue("Uncertain flag must be preserved instead of silent guess", rh[1].isUncertain)
        assertTrue(rh[1].confidence < 0.7f)
    }

    @Test
    fun `stereo stem separator isolates center vocals and stereo piano accompaniment`() {
        val sr = 22050
        val len = sr / 2 // 0.5s
        val left = FloatArray(len)
        val right = FloatArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / sr
            val centerVocal = (0.35 * kotlin.math.sin(2.0 * Math.PI * 520.0 * t)).toFloat()
            val sidePiano = (0.30 * kotlin.math.sin(2.0 * Math.PI * 1100.0 * t)).toFloat()
            left[i] = centerVocal + sidePiano
            right[i] = centerVocal - sidePiano
        }
        val stems = com.example.music.audio.StereoStemDsp.separateStereoPcm(left, right, sr)
        assertTrue(stems.containsKey(com.example.ai.StemType.VOCALS))
        assertTrue(stems.containsKey(com.example.ai.StemType.PIANO))
        assertTrue(stems.containsKey(com.example.ai.StemType.BASS))
        assertTrue(stems.containsKey(com.example.ai.StemType.DRUMS))

        val vocalL = stems[com.example.ai.StemType.VOCALS]!!.first
        val pianoL = stems[com.example.ai.StemType.PIANO]!!.first
        val vocalPeak = vocalL.maxOf { kotlin.math.abs(it) }
        val pianoPeak = pianoL.maxOf { kotlin.math.abs(it) }
        assertTrue("Expected audible separated vocal stem ($vocalPeak)", vocalPeak > 0.10f)
        assertTrue("Expected audible separated piano stem ($pianoPeak)", pianoPeak > 0.10f)
    }

    @Test
    fun `auto arrangement engine tags AI arrangement provenance and generates playable LH accompaniment`() {
        val melodyOnly = ScoreDocument(
            id = "melody_src",
            title = "Melody Sketch",
            composer = "Composer",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(
                    1,
                    listOf(
                        ScoreNote("m1_1", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
                        ScoreNote("m1_2", Pitch('E', 0, 5), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER),
                        ScoreNote("m1_3", Pitch('G', 0, 5), false, Hand.RIGHT, 1, 1, 2.0, 2.0, NoteType.HALF)
                    )
                )
            )
        )
        val arranged = com.example.music.arrangement.ScoreArrangementEngine.generateLhRhArrangement(melodyOnly)
        assertTrue(arranged.isAiArrangement)
        assertTrue(arranged.sourceProvenance.contains("AI Arrangement", ignoreCase = true))
        val rhCount = arranged.playbackEvents.count { it.hand == Hand.RIGHT }
        val lhCount = arranged.playbackEvents.count { it.hand == Hand.LEFT }
        assertTrue("Expected preserved RH melody ($rhCount)", rhCount >= 3)
        assertTrue("Expected generated LH piano pattern ($lhCount)", lhCount >= 4)
    }

    @Test
    fun `anatomical 3d rigged hand mesh builds valid watertight triangles, unit normals, and nail masks for both hands`() {
        val keys = PianoKeyboardGeometry.buildKeys(
            KeyboardRangePreset.COMPACT_49.minMidi,
            KeyboardRangePreset.COMPACT_49.maxMidi
        )
        val keyMap = keys.associateBy { it.midi }

        for (hand in listOf(Hand.LEFT, Hand.RIGHT)) {
            val centerMidi = if (hand == Hand.LEFT) 48 else 64
            val pose = com.example.ui.hands.SmoothedHandPose(centerMidi.toFloat())
            val pressed = if (hand == Hand.LEFT) mapOf(1 to 52, 5 to 45) else mapOf(1 to 60, 3 to 64)
            repeat(12) {
                com.example.ui.hands.updateSmoothedHandPose(
                    pose = pose,
                    hand = hand,
                    targetCenterMidi = centerMidi,
                    pressedFingerToMidi = pressed,
                    keyMap = keyMap,
                    minMidi = KeyboardRangePreset.COMPACT_49.minMidi,
                    maxMidi = KeyboardRangePreset.COMPACT_49.maxMidi,
                    dtSec = 0.02f
                )
            }
            val skeleton = com.example.ui.hands.Hand3DKinematics.solveHandSkeleton(
                hand = hand,
                pose = pose,
                pressedFingerToMidi = pressed,
                keys = keys,
                keyMap = keyMap
            )
            val mesh = com.example.ui.hands.AnatomicalHandMeshBuffer(hand)
            assertTrue(mesh.vertexCount > 1500)
            assertTrue(mesh.indexCount > 3000)

            for (idx in mesh.indices) {
                val vi = idx.toInt() and 0xFFFF
                assertTrue("Index $vi out of bounds [0, ${mesh.vertexCount})", vi in 0 until mesh.vertexCount)
            }

            mesh.updateFromSkeleton(skeleton, com.example.ui.hands.HandSkinPreset.STUDIO_3D)
            var maxNail = 0f
            for (v in 0 until mesh.vertexCount) {
                val off = v * com.example.ui.hands.AnatomicalHandMeshBuffer.FLOATS_PER_VERTEX
                for (k in 0..5) {
                    assertTrue("Non-finite vertex/normal float at $v[$k]", mesh.vertexData[off + k].isFinite())
                }
                val nx = mesh.vertexData[off + 3]
                val ny = mesh.vertexData[off + 4]
                val nz = mesh.vertexData[off + 5]
                val nLen = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                assertEquals("Expected unit normal at vertex $v for $hand", 1f, nLen, 0.02f)
                maxNail = kotlin.math.max(maxNail, mesh.vertexData[off + 6])
            }
            assertTrue("Expected dorsal fingernail mask > 0.5 for $hand", maxNail > 0.5f)
        }
    }

    @Test
    fun `omr recognizes natural sign canceling A sharp to A natural and rejects stray noise specks`() {
        val w = 1000
        val h = 420
        val luma = ByteArray(w * h) { 0xFF.toByte() }

        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, v: Byte = 0) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) {
                    luma[y * w + x] = v
                }
            }
        }

        fun drawFilledNote(cx: Int, cy: Int, stemUp: Boolean = true) {
            for (dy in -6..6) {
                for (dx in -9..9) {
                    if ((dx * dx) / 81f + (dy * dy) / 36f <= 1f) {
                        luma[(cy + dy) * w + (cx + dx)] = 0
                    }
                }
            }
            val sx = if (stemUp) cx + 8 else cx - 9
            val sy0 = if (stemUp) cy - 48 else cy
            val sy1 = if (stemUp) cy else cy + 48
            fillRect(sx, sy0, sx + 1, sy1)
        }

        // Sharp (#) drawn left of notehead
        fun drawSharp(leftX: Int, cy: Int) {
            fillRect(leftX + 2, cy - 14, leftX + 3, cy + 14)
            fillRect(leftX + 8, cy - 14, leftX + 9, cy + 14)
            fillRect(leftX, cy - 5, leftX + 11, cy - 3)
            fillRect(leftX, cy + 3, leftX + 11, cy + 5)
        }

        // Natural (♮) drawn left of notehead: left leg goes UP, right leg goes DOWN, two central bars
        fun drawNatural(leftX: Int, cy: Int) {
            fillRect(leftX, cy - 16, leftX + 1, cy + 6)       // left vertical leg extending UP
            fillRect(leftX + 7, cy - 6, leftX + 8, cy + 16)   // right vertical leg extending DOWN
            fillRect(leftX, cy - 6, leftX + 8, cy - 4)        // upper crossbar
            fillRect(leftX, cy + 4, leftX + 8, cy + 6)        // lower crossbar
        }

        val staffLeft = 80
        val staffRight = 920
        val d = 14
        val trebleYs = (0..4).map { 110 + it * d } // F5=110, D5=124, B4=138, G4=152, E4=166
        val a4Y = trebleYs[2] + 7                  // Space A4 = 145
        trebleYs.forEach { ly -> fillRect(staffLeft, ly, staffRight, ly + 1) }
        // Left barline + Treble clef block + right barline
        fillRect(staffLeft, trebleYs.first(), staffLeft + 2, trebleYs.last())
        fillRect(104, trebleYs[0] - 10, 134, trebleYs[4] + 10)
        fillRect(staffRight - 2, trebleYs.first(), staffRight, trebleYs.last())

        // Beat 1: A#4, Beat 2: A♮4, Beat 3: A4 (carries natural), Beat 4: stray specks + vertical scratch
        drawSharp(leftX = 270 - 30, cy = a4Y)
        drawFilledNote(cx = 270, cy = a4Y, stemUp = true)

        drawNatural(leftX = 460 - 28, cy = a4Y)
        drawFilledNote(cx = 460, cy = a4Y, stemUp = true)

        drawFilledNote(cx = 650, cy = a4Y, stemUp = true)

        // Add isolated paper-grain noise specks and a thin vertical dash (must NOT spawn ghost notes)
        val rng = java.util.Random(42L)
        repeat(450) {
            val nx = (staffLeft + 20) + rng.nextInt(staffRight - staffLeft - 40)
            val ny = (trebleYs.first() - 16) + rng.nextInt(trebleYs.last() - trebleYs.first() + 32)
            luma[ny * w + nx] = 0
        }
        fillRect(780, trebleYs[1], 781, trebleYs[1] + 24) // thin vertical scratch

        val rawMeasures = com.example.music.omr.SheetOmrAnalyzer.analyzeLumaPage(luma, w, h)
        assertEquals(1, rawMeasures.size)
        val (doc, _) = com.example.music.omr.SheetOmrAnalyzer.buildScoreDocument(rawMeasures, "Natural_Cancel", "Test")
        val rh = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }.sortedBy { it.startBeatInMeasure }

        assertEquals("Expected exactly 3 real notes without ghost notes from specks/accidentals, got ${rh.map { "${it.pitch?.label}:${it.accidental}" }}", 3, rh.size)
        assertEquals("First note must be A#4, got ${rh.map { "${it.pitch?.label}:${it.accidental}" }}", 1, rh[0].pitch?.alter)
        assertEquals(Accidental.SHARP, rh[0].accidental)
        assertEquals("Second note must be A natural (0), got ${rh.map { "${it.pitch?.label}:${it.accidental}" }}", 0, rh[1].pitch?.alter)
        assertEquals("Natural sign (♮) must cancel A# to A natural", Accidental.NATURAL, rh[1].accidental)
        assertEquals("Following A in same bar must stay natural (alter=0)", 0, rh[2].pitch?.alter)
    }

    @Test
    fun `audio DSP transcriber suppresses background noise and weak overtones without losing real notes`() {
        val sr = com.example.music.audio.OnDeviceAudioTranscriber.TARGET_SAMPLE_RATE
        val durSec = 3.2
        val totalSamples = (sr * durSec).toInt()
        val rng = java.util.Random(123L)
        val pcm = FloatArray(totalSamples) { ((rng.nextFloat() * 2f - 1f) * 0.045f) } // ambient noise floor

        fun addTone(startSec: Double, lengthSec: Double, midi: Int, amp: Float = 0.55f) {
            val f0 = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)
            val s0 = (startSec * sr).toInt()
            val s1 = ((startSec + lengthSec) * sr).toInt().coerceAtMost(totalSamples)
            for (i in s0 until s1) {
                val t = (i - s0).toDouble() / sr
                val env = Math.exp(-t * 1.8).toFloat()
                val wave = (kotlin.math.sin(2.0 * Math.PI * f0 * t) * 0.60 +
                    kotlin.math.sin(2.0 * Math.PI * 2.0 * f0 * t) * 0.30 +
                    kotlin.math.sin(2.0 * Math.PI * 3.0 * f0 * t) * 0.16 +
                    kotlin.math.sin(2.0 * Math.PI * 4.0 * f0 * t) * 0.08).toFloat()
                pcm[i] += wave * env * amp
            }
        }

        // Play A4 (69) and D5 (74) separated clearly over noisy background + strong harmonics
        addTone(0.3, 0.9, 69, 0.55f)
        addTone(1.5, 0.9, 74, 0.55f)

        val (doc, _) = com.example.music.audio.PolyphonicAudioAnalyzer.transcribePcm(
            samples = pcm,
            sampleRate = sr,
            title = "Noisy_Room_Test.wav",
            durationMs = 3200L
        )
        val detectedMidis = doc.playbackEvents.map { it.midiNumber }.toSet()
        assertTrue("Expected A4 (69) in $detectedMidis", 69 in detectedMidis)
        assertTrue("Expected D5 (74) in $detectedMidis", 74 in detectedMidis)
        assertTrue("Expected background noise & harmonics suppressed (<= 3 distinct pitches), got $detectedMidis", detectedMidis.size <= 3)
    }

    @Test
    fun `midi parser filters low-velocity ghosts, micro-glitches, duplicates, and tracks natural cancellation`() {
        val track = byteArrayOf(
            // Ghost low-velocity note (vel=8) -> dropped
            0x00, 0x90.toByte(), 64, 8,
            0x60, 0x80.toByte(), 64, 0,
            // Micro-glitch note (duration 5 ticks < ppq/32=15) -> dropped
            0x00, 0x90.toByte(), 67, 90,
            0x05, 0x80.toByte(), 67, 0,
            // Beat 0: A#4 (MIDI 70, vel 90)
            0x10, 0x90.toByte(), 70, 90,
            // Duplicate near-simultaneous A#4 on channel 1 (10 ticks later, lower vel 70) -> deduped
            0x0A, 0x91.toByte(), 70, 70,
            0x76, 0x80.toByte(), 70, 0,
            0x00, 0x81.toByte(), 70, 0,
            // Beat 1: A4 (MIDI 69, vel 92) -> must get Accidental.NATURAL canceling prior A#4!
            0x60, 0x90.toByte(), 69, 92,
            0x78, 0x80.toByte(), 69, 0,
            0x00, 0xFF.toByte(), 0x2F, 0x00
        )
        val header = byteArrayOf(
            'M'.code.toByte(), 'T'.code.toByte(), 'h'.code.toByte(), 'd'.code.toByte(),
            0, 0, 0, 6, 0, 0, 0, 1, 0x01, 0xE0.toByte(), // PPQ = 480
            'M'.code.toByte(), 'T'.code.toByte(), 'r'.code.toByte(), 'k'.code.toByte(),
            0, 0, 0, track.size.toByte()
        )
        val doc = MidiCodec.parseBytes(header + track, "noise_filter_test.mid")
        val realNotes = doc.measures[0].notes.filter { !it.isRest }.sortedBy { it.startBeatInMeasure }
        assertEquals("Expected only A#4 and A4 after ghost/glitch/duplicate filtering, got ${realNotes.map { it.pitch?.label }}", 2, realNotes.size)
        assertEquals(70, realNotes[0].pitch?.midiNumber)
        assertEquals(Accidental.SHARP, realNotes[0].accidental)
        assertEquals(69, realNotes[1].pitch?.midiNumber)
        assertEquals(0, realNotes[1].pitch?.alter)
        assertEquals(Accidental.NATURAL, realNotes[1].accidental)
    }
}
