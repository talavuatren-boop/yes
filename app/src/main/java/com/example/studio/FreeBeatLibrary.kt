package com.example.studio

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioEmptyState
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.StudioSectionHeader
import com.example.ui.components.StudioTokens
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

const val FREE_BEAT_LICENSE = "Original Procedural Pattern · Free (CC0)"

enum class BeatRegion(val label: String) {
    VIETNAMESE("Việt Nam"),
    KOREAN("Hàn Quốc"),
    INTERNATIONAL("Quốc tế")
}

enum class BeatAssetType(val label: String) {
    DRUM_PATTERN("Drum Pattern"),
    BASS_LINE("Bass Line"),
    CHORD_PROGRESSION("Chord Prog"),
    MELODIC_LOOP("Melody Loop"),
    BACKING_TRACK("Backing Track"),
    FILL("Fill"),
    TRANSITION("Transition")
}

enum class BeatSection(val label: String) {
    INTRO("Intro"),
    VERSE("Verse"),
    PRE_CHORUS("Pre-Chorus"),
    CHORUS("Chorus"),
    BRIDGE("Bridge"),
    DROP("Drop"),
    OUTRO("Outro"),
    FILL("Fill"),
    TRANSITION("Transition")
}

data class FreeBeatAsset(
    val id: String,
    val name: String,
    val region: BeatRegion,
    val genre: String,
    val bpm: Int,
    val rootMidi: Int,
    val keyLabel: String,
    val isPitched: Boolean,
    val timeSigNumerator: Int = 4,
    val durationBeats: Double = 8.0,
    val assetType: BeatAssetType,
    val section: BeatSection,
    val mood: String,
    val tags: List<String>,
    val instrument: StudioInstrumentType,
    val license: String = FREE_BEAT_LICENSE,
    val notesProvider: (transposeSemitones: Int) -> List<StudioMidiNote>
)

data class FreeBeatInsertPayload(
    val clip: StudioClip,
    val instrument: StudioInstrumentType,
    val suggestedBpm: Int?,
    val trackLabel: String,
    val appliedTranspose: Int
)

object FreeBeatCatalog {

    private val PITCH_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

    fun transposedKeyLabel(baseKey: String, isPitched: Boolean, semitones: Int): String {
        if (!isPitched || semitones == 0) return baseKey
        val minor = baseKey.endsWith("m") && !baseKey.endsWith("maj")
        val rootStr = if (minor) baseKey.dropLast(1) else baseKey
        val baseIdx = when (rootStr) {
            "C" -> 0; "C#", "Db" -> 1; "D" -> 2; "D#", "Eb" -> 3; "E" -> 4
            "F" -> 5; "F#", "Gb" -> 6; "G" -> 7; "G#", "Ab" -> 8; "A" -> 9
            "A#", "Bb" -> 10; "B" -> 11
            else -> return "$baseKey (${if (semitones > 0) "+$semitones" else "$semitones"})"
        }
        val next = ((baseIdx + semitones) % 12 + 12) % 12
        return PITCH_NAMES[next] + if (minor) "m" else ""
    }

    /**
     * Builds an editable MIDI StudioClip ready to insert into any project track.
     * Unpitched drum kits are never transposed. Beat timings are naturally tempo-relative,
     * so matching project BPM keeps the clip locked to the timeline grid.
     */
    fun buildInsertPayload(
        asset: FreeBeatAsset,
        transposeSemitones: Int,
        matchProjectBpm: Boolean,
        projectBpm: Int
    ): FreeBeatInsertPayload {
        val safeTranspose = if (asset.isPitched) transposeSemitones.coerceIn(-12, 12) else 0
        val notes = asset.notesProvider(safeTranspose).map { n ->
            n.copy(
                midi = if (asset.isPitched) n.midi.coerceIn(21, 108) else n.midi.coerceIn(24, 96),
                startBeat = n.startBeat.coerceAtLeast(0.0),
                durationBeats = n.durationBeats.coerceAtLeast(0.0625),
                velocity = n.velocity.coerceIn(1, 127)
            )
        }
        val keySuffix = if (asset.isPitched && safeTranspose != 0) {
            " (${transposedKeyLabel(asset.keyLabel, true, safeTranspose)})"
        } else {
            ""
        }
        val clip = StudioClip(
            name = "${asset.name}$keySuffix",
            kind = StudioClipKind.MIDI,
            startBeat = 0.0,
            lengthBeats = asset.durationBeats.coerceAtLeast(2.0),
            notes = notes
        )
        return FreeBeatInsertPayload(
            clip = clip,
            instrument = asset.instrument,
            suggestedBpm = if (matchProjectBpm) null else asset.bpm.coerceIn(40, 240),
            trackLabel = "${asset.genre} · ${asset.assetType.label}",
            appliedTranspose = safeTranspose
        )
    }

    private fun n(midi: Int, start: Double, dur: Double, vel: Int = 96): StudioMidiNote =
        StudioMidiNote(midi = midi.coerceIn(21, 108), startBeat = start, durationBeats = dur, velocity = vel.coerceIn(1, 127))

    private fun drumBar(
        kickSteps: IntArray,
        snareSteps: IntArray,
        hatSteps: IntArray,
        openHatSteps: IntArray = intArrayOf(),
        barOffset: Double = 0.0,
        velKick: Int = 118,
        velSnare: Int = 104,
        velHat: Int = 72
    ): List<StudioMidiNote> = buildList {
        kickSteps.forEach { s -> add(n(36, barOffset + s * 0.25, 0.25, velKick)) }
        snareSteps.forEach { s -> add(n(38, barOffset + s * 0.25, 0.25, velSnare)) }
        hatSteps.forEach { s -> add(n(42, barOffset + s * 0.25, 0.2, if (s % 2 == 0) velHat else (velHat * 0.72).toInt())) }
        openHatSteps.forEach { s -> add(n(46, barOffset + s * 0.25, 0.4, velHat + 10)) }
    }

    private fun drum2Bars(
        kickSteps: IntArray,
        snareSteps: IntArray,
        hatSteps: IntArray,
        openHatSteps: IntArray = intArrayOf(),
        velKick: Int = 118,
        velSnare: Int = 104,
        velHat: Int = 72
    ): List<StudioMidiNote> =
        drumBar(kickSteps, snareSteps, hatSteps, openHatSteps, 0.0, velKick, velSnare, velHat) +
            drumBar(kickSteps, snareSteps, hatSteps, openHatSteps, 4.0, velKick, velSnare, velHat)

    private fun chordProg(
        chords: List<IntArray>,
        transpose: Int,
        beatsPerChord: Double = 2.0,
        style: String = "pad",
        vel: Int = 82
    ): List<StudioMidiNote> = buildList {
        chords.forEachIndexed { idx, chord ->
            val baseBeat = idx * beatsPerChord
            when (style) {
                "stab" -> {
                    chord.forEach { p -> add(n(p + transpose, baseBeat, 0.45, vel)) }
                    chord.forEach { p -> add(n(p + transpose, baseBeat + 1.0, 0.45, (vel * 0.88).toInt())) }
                }
                "reggae" -> {
                    chord.forEach { p -> add(n(p + transpose, baseBeat + 0.5, 0.3, vel)) }
                    chord.forEach { p -> add(n(p + transpose, baseBeat + 1.5, 0.3, vel)) }
                }
                "arp" -> {
                    val step = beatsPerChord / 4.0
                    for (k in 0 until 4) {
                        val p = chord[k % chord.size]
                        add(n(p + transpose, baseBeat + k * step, step * 0.92, vel))
                    }
                }
                "pulse" -> {
                    var t = 0.0
                    while (t < beatsPerChord - 0.01) {
                        chord.forEach { p -> add(n(p + transpose, baseBeat + t, 0.42, if (t == 0.0) vel else (vel * 0.78).toInt())) }
                        t += 0.5
                    }
                }
                else -> {
                    chord.forEach { p -> add(n(p + transpose, baseBeat, beatsPerChord * 0.95, vel)) }
                }
            }
        }
    }

    private fun bassSteps(rootMidi: Int, transpose: Int, pattern: List<Triple<Int, Double, Double>>, vel: Int = 104): List<StudioMidiNote> =
        pattern.map { (offset, beat, dur) -> n(rootMidi + offset + transpose, beat, dur, vel) }

    val assets: List<FreeBeatAsset> = listOf(
        // ─── VIETNAMESE ────────────────────────────────────────────────────────
        FreeBeatAsset(
            id = "vn_vpop_groove",
            name = "V-Pop Bright Groove",
            region = BeatRegion.VIETNAMESE,
            genre = "V-Pop",
            bpm = 116,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Tươi sáng",
            tags = listOf("v-pop", "pop", "upbeat", "chorus"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 6, 8, 14),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14),
                    openHatSteps = intArrayOf(15)
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_vballad_chords",
            name = "V-Ballad Emotional Piano",
            region = BeatRegion.VIETNAMESE,
            genre = "V-Ballad",
            bpm = 74,
            rootMidi = 60,
            keyLabel = "C",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.VERSE,
            mood = "Trữ tình",
            tags = listOf("v-ballad", "ballad", "piano", "sad"),
            instrument = StudioInstrumentType.ELECTRIC_PIANO,
            notesProvider = { tr ->
                // C -> G -> Am -> F broken arpeggio
                chordProg(
                    listOf(
                        intArrayOf(48, 55, 60, 64),
                        intArrayOf(43, 55, 59, 62),
                        intArrayOf(45, 52, 57, 60),
                        intArrayOf(41, 53, 57, 60)
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "arp",
                    vel = 84
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_vrnb_bass",
            name = "V-R&B Smooth Pocket Bass",
            region = BeatRegion.VIETNAMESE,
            genre = "V-R&B",
            bpm = 90,
            rootMidi = 45,
            keyLabel = "Am",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.VERSE,
            mood = "Mượt mà",
            tags = listOf("v-r&b", "r&b", "smooth", "chill"),
            instrument = StudioInstrumentType.BASS,
            notesProvider = { tr ->
                bassSteps(
                    45, tr,
                    listOf(
                        Triple(0, 0.0, 1.25), Triple(7, 1.5, 0.5),
                        Triple(-2, 2.0, 1.0), Triple(3, 3.25, 0.5),
                        Triple(-4, 4.0, 1.25), Triple(0, 5.5, 0.5),
                        Triple(-5, 6.0, 1.25), Triple(2, 7.5, 0.5)
                    ),
                    vel = 102
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_vrap_beat",
            name = "V-Rap Boom Bounce",
            region = BeatRegion.VIETNAMESE,
            genre = "V-Rap",
            bpm = 96,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.VERSE,
            mood = "Mạnh mẽ",
            tags = listOf("v-rap", "rap", "trap", "808"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 3, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 1, 2, 3, 4, 6, 7, 8, 9, 10, 12, 14, 15),
                    velKick = 124
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_vhiphop_groove",
            name = "V-Hip-hop Street Boom",
            region = BeatRegion.VIETNAMESE,
            genre = "V-Hip-hop",
            bpm = 88,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.DROP,
            mood = "Đường phố",
            tags = listOf("v-hip-hop", "hip-hop", "boom-bap"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 7, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14),
                    openHatSteps = intArrayOf(14)
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_indie_guitar",
            name = "V-Indie Acoustic Chords",
            region = BeatRegion.VIETNAMESE,
            genre = "Indie",
            bpm = 104,
            rootMidi = 60,
            keyLabel = "G",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.PRE_CHORUS,
            mood = "Mộng mơ",
            tags = listOf("indie", "acoustic", "chill", "vn"),
            instrument = StudioInstrumentType.ACOUSTIC_GUITAR,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(55, 59, 62, 67), // G
                        intArrayOf(52, 55, 59, 64), // Em
                        intArrayOf(48, 55, 60, 64), // C
                        intArrayOf(50, 57, 62, 66)  // D
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "stab",
                    vel = 80
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_acoustic_melody",
            name = "Đàn Tranh Pentatonic Hook",
            region = BeatRegion.VIETNAMESE,
            genre = "Acoustic",
            bpm = 92,
            rootMidi = 62,
            keyLabel = "Dm",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.MELODIC_LOOP,
            section = BeatSection.INTRO,
            mood = "Dân gian hiện đại",
            tags = listOf("acoustic", "dan tranh", "pentatonic", "vietnamese"),
            instrument = StudioInstrumentType.DAN_TRANH,
            notesProvider = { tr ->
                val seq = listOf(
                    Triple(62, 0.0, 0.5), Triple(65, 0.5, 0.5), Triple(67, 1.0, 1.0),
                    Triple(69, 2.0, 0.5), Triple(67, 2.5, 0.5), Triple(65, 3.0, 1.0),
                    Triple(62, 4.0, 0.5), Triple(69, 4.5, 0.5), Triple(74, 5.0, 1.0),
                    Triple(72, 6.0, 0.5), Triple(69, 6.5, 0.5), Triple(67, 7.0, 1.0)
                )
                seq.map { (m, s, d) -> n(m + tr, s, d, 92) }
            }
        ),
        FreeBeatAsset(
            id = "vn_lofi_rain",
            name = "Saigon Lo-fi Study",
            region = BeatRegion.VIETNAMESE,
            genre = "Lo-fi",
            bpm = 78,
            rootMidi = 60,
            keyLabel = "F",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BACKING_TRACK,
            section = BeatSection.VERSE,
            mood = "Êm dịu",
            tags = listOf("lo-fi", "chill", "study", "rain"),
            instrument = StudioInstrumentType.ELECTRIC_PIANO,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(53, 57, 60, 64), // Fmaj7
                        intArrayOf(50, 53, 57, 60), // Dm7
                        intArrayOf(55, 58, 62, 65), // Gm7
                        intArrayOf(48, 52, 55, 58)  // C7
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pad",
                    vel = 72
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_dance_club",
            name = "VinaHouse Dance Pulse",
            region = BeatRegion.VIETNAMESE,
            genre = "Dance",
            bpm = 132,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.DROP,
            mood = "Sôi động",
            tags = listOf("dance", "vinahouse", "club", "4-on-floor"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 4, 8, 12),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(2, 6, 10, 14),
                    openHatSteps = intArrayOf(2, 6, 10, 14),
                    velKick = 125
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_edm_bass",
            name = "V-EDM Offbeat Sub",
            region = BeatRegion.VIETNAMESE,
            genre = "EDM",
            bpm = 128,
            rootMidi = 45,
            keyLabel = "Am",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.DROP,
            mood = "Bùng nổ",
            tags = listOf("edm", "sub", "festival", "energy"),
            instrument = StudioInstrumentType.SUB_BASS,
            notesProvider = { tr ->
                bassSteps(
                    45, tr,
                    listOf(
                        Triple(0, 0.5, 0.4), Triple(0, 1.5, 0.4),
                        Triple(-4, 2.5, 0.4), Triple(-4, 3.5, 0.4),
                        Triple(-7, 4.5, 0.4), Triple(-7, 5.5, 0.4),
                        Triple(-2, 6.5, 0.4), Triple(-2, 7.5, 0.4)
                    ),
                    vel = 114
                )
            }
        ),
        FreeBeatAsset(
            id = "vn_bolero_inspired",
            name = "Bolero-Inspired Slow Groove",
            region = BeatRegion.VIETNAMESE,
            genre = "Bolero-inspired",
            bpm = 68,
            rootMidi = 57,
            keyLabel = "Am",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BACKING_TRACK,
            section = BeatSection.VERSE,
            mood = "Hoài niệm",
            tags = listOf("bolero", "vietnamese", "classic", "nylon"),
            instrument = StudioInstrumentType.CLASSICAL_GUITAR,
            notesProvider = { tr ->
                buildList {
                    // Am (4 beats) -> E7 (4 beats) classic rumba-bolero accompaniment
                    listOf(0.0 to 45, 4.0 to 40).forEach { (start, bass) ->
                        add(n(bass + tr, start, 0.9, 102))
                        add(n(bass + 7 + tr, start + 2.0, 0.8, 92))
                        val triad = if (bass == 45) intArrayOf(57, 60, 64) else intArrayOf(56, 59, 64)
                        listOf(1.0, 1.5, 2.5, 3.5).forEach { off ->
                            triad.forEach { p -> add(n(p + tr, start + off, 0.35, 76)) }
                        }
                    }
                }
            }
        ),

        // ─── KOREAN ────────────────────────────────────────────────────────────
        FreeBeatAsset(
            id = "kr_kpop_punch",
            name = "K-Pop Glossy Chorus",
            region = BeatRegion.KOREAN,
            genre = "K-Pop",
            bpm = 122,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Hiện đại",
            tags = listOf("k-pop", "pop", "glossy", "dance"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 4, 7, 8, 12),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 3, 4, 6, 8, 10, 11, 12, 14),
                    openHatSteps = intArrayOf(6, 14)
                )
            }
        ),
        FreeBeatAsset(
            id = "kr_kpop_synth_hook",
            name = "Seoul Neon Pluck Loop",
            region = BeatRegion.KOREAN,
            genre = "K-Pop",
            bpm = 120,
            rootMidi = 64,
            keyLabel = "Em",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.MELODIC_LOOP,
            section = BeatSection.CHORUS,
            mood = "Năng động",
            tags = listOf("k-pop", "synth", "hook", "bright"),
            instrument = StudioInstrumentType.SYNTH_PLUCK,
            notesProvider = { tr ->
                listOf(
                    Triple(64, 0.0, 0.4), Triple(67, 0.5, 0.4), Triple(71, 1.0, 0.6), Triple(69, 1.75, 0.25),
                    Triple(67, 2.0, 0.5), Triple(64, 2.5, 0.5), Triple(62, 3.0, 0.75),
                    Triple(64, 4.0, 0.4), Triple(71, 4.5, 0.4), Triple(74, 5.0, 0.6), Triple(72, 5.75, 0.25),
                    Triple(71, 6.0, 0.5), Triple(67, 6.5, 0.5), Triple(64, 7.0, 0.9)
                ).map { (m, s, d) -> n(m + tr, s, d, 98) }
            }
        ),
        FreeBeatAsset(
            id = "kr_krnb_chords",
            name = "K-R&B Velvet Rhodes",
            region = BeatRegion.KOREAN,
            genre = "K-R&B",
            bpm = 86,
            rootMidi = 60,
            keyLabel = "Dm",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.VERSE,
            mood = "Mịn màng",
            tags = listOf("k-r&b", "r&b", "rhodes", "neo-soul"),
            instrument = StudioInstrumentType.ELECTRIC_PIANO,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(50, 53, 57, 60, 64), // Dm9
                        intArrayOf(55, 59, 62, 65),     // G7
                        intArrayOf(48, 52, 55, 59, 62), // Cmaj9
                        intArrayOf(45, 48, 52, 55)      // Am7
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pad",
                    vel = 76
                )
            }
        ),
        FreeBeatAsset(
            id = "kr_khiphop_808",
            name = "K-Hip-hop Crisp Trap",
            region = BeatRegion.KOREAN,
            genre = "K-Hip-hop",
            bpm = 136,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.DROP,
            mood = "Sắc sảo",
            tags = listOf("k-hip-hop", "trap", "808", "crisp"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 6, 10, 14),
                    snareSteps = intArrayOf(8),
                    hatSteps = intArrayOf(0, 1, 2, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15),
                    velKick = 126
                )
            }
        ),
        FreeBeatAsset(
            id = "kr_kballad_strings",
            name = "K-Ballad Drama Strings",
            region = BeatRegion.KOREAN,
            genre = "K-Ballad",
            bpm = 66,
            rootMidi = 60,
            keyLabel = "G",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BACKING_TRACK,
            section = BeatSection.BRIDGE,
            mood = "Cảm xúc",
            tags = listOf("k-ballad", "ost", "strings", "drama"),
            instrument = StudioInstrumentType.STRINGS,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(55, 59, 62, 67),
                        intArrayOf(54, 57, 62, 66),
                        intArrayOf(52, 55, 59, 64),
                        intArrayOf(48, 55, 60, 64)
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pad",
                    vel = 80
                )
            }
        ),
        FreeBeatAsset(
            id = "kr_kindie_bass",
            name = "K-Indie Warm Walk Bass",
            region = BeatRegion.KOREAN,
            genre = "K-Indie",
            bpm = 98,
            rootMidi = 48,
            keyLabel = "C",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.VERSE,
            mood = "Ấm áp",
            tags = listOf("k-indie", "indie", "walking", "warm"),
            instrument = StudioInstrumentType.UPRIGHT_BASS,
            notesProvider = { tr ->
                bassSteps(
                    48, tr,
                    listOf(
                        Triple(0, 0.0, 0.9), Triple(4, 1.0, 0.9),
                        Triple(7, 2.0, 0.9), Triple(9, 3.0, 0.9),
                        Triple(-3, 4.0, 0.9), Triple(0, 5.0, 0.9),
                        Triple(-7, 6.0, 0.9), Triple(-5, 7.0, 0.9)
                    ),
                    vel = 96
                )
            }
        ),
        FreeBeatAsset(
            id = "kr_kdance_groove",
            name = "K-Dance Retro Nu-Disco",
            region = BeatRegion.KOREAN,
            genre = "K-Dance",
            bpm = 118,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Vui tươi",
            tags = listOf("k-dance", "disco", "retro", "groovy"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 4, 8, 12),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14),
                    openHatSteps = intArrayOf(2, 6, 10, 14)
                )
            }
        ),

        // ─── INTERNATIONAL ─────────────────────────────────────────────────────
        FreeBeatAsset(
            id = "int_pop_drums",
            name = "Modern Pop Four-Beat",
            region = BeatRegion.INTERNATIONAL,
            genre = "Pop",
            bpm = 114,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Tươi sáng",
            tags = listOf("pop", "mainstream", "radio"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 6, 8, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)
                )
            }
        ),
        FreeBeatAsset(
            id = "int_rock_drums",
            name = "Classic Rock Drive",
            region = BeatRegion.INTERNATIONAL,
            genre = "Rock",
            bpm = 126,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Mạnh mẽ",
            tags = listOf("rock", "driving", "band"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 2, 8, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14),
                    velKick = 122, velSnare = 118
                )
            }
        ),
        FreeBeatAsset(
            id = "int_hiphop_boom",
            name = "Golden Era Boom Bap",
            region = BeatRegion.INTERNATIONAL,
            genre = "Hip-hop",
            bpm = 90,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.VERSE,
            mood = "Cổ điển",
            tags = listOf("hip-hop", "boom-bap", "90s"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 7, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)
                )
            }
        ),
        FreeBeatAsset(
            id = "int_rap_808",
            name = "Dark Rap 808 Bounce",
            region = BeatRegion.INTERNATIONAL,
            genre = "Rap",
            bpm = 138,
            rootMidi = 41,
            keyLabel = "Fm",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.DROP,
            mood = "Căng thẳng",
            tags = listOf("rap", "808", "dark", "sub"),
            instrument = StudioInstrumentType.SUB_BASS,
            notesProvider = { tr ->
                bassSteps(
                    41, tr,
                    listOf(
                        Triple(0, 0.0, 1.5), Triple(0, 1.75, 0.5),
                        Triple(3, 2.5, 1.0), Triple(0, 4.0, 1.25),
                        Triple(-1, 5.5, 1.0), Triple(0, 7.0, 0.75)
                    ),
                    vel = 120
                )
            }
        ),
        FreeBeatAsset(
            id = "int_edm_chords",
            name = "Festival EDM Anthemic Chords",
            region = BeatRegion.INTERNATIONAL,
            genre = "EDM",
            bpm = 128,
            rootMidi = 60,
            keyLabel = "Am",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.DROP,
            mood = "Hưng phấn",
            tags = listOf("edm", "festival", "anthem"),
            instrument = StudioInstrumentType.SYNTHESIZER,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(57, 60, 64),
                        intArrayOf(53, 57, 60),
                        intArrayOf(48, 52, 55),
                        intArrayOf(55, 59, 62)
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pulse",
                    vel = 96
                )
            }
        ),
        FreeBeatAsset(
            id = "int_house_drums",
            name = "Deep House 4-on-the-Floor",
            region = BeatRegion.INTERNATIONAL,
            genre = "House",
            bpm = 124,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.DROP,
            mood = "Mượt mà",
            tags = listOf("house", "deep", "club"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 4, 8, 12),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(2, 6, 10, 14),
                    openHatSteps = intArrayOf(2, 6, 10, 14)
                )
            }
        ),
        FreeBeatAsset(
            id = "int_techno_acid",
            name = "Warehouse Techno Acid Line",
            region = BeatRegion.INTERNATIONAL,
            genre = "Techno",
            bpm = 132,
            rootMidi = 45,
            keyLabel = "Am",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.DROP,
            mood = "Thôi miên",
            tags = listOf("techno", "acid", "rave"),
            instrument = StudioInstrumentType.ACID_BASS,
            notesProvider = { tr ->
                buildList {
                    val notes = intArrayOf(0, 0, 12, 0, 3, 0, 10, 0, 0, 0, 7, 0, 5, 3, 2, 0)
                    notes.forEachIndexed { i, off ->
                        add(n(45 + off + tr, i * 0.5, 0.32, if (i % 4 == 0) 118 else 92))
                    }
                }
            }
        ),
        FreeBeatAsset(
            id = "int_trap_drums",
            name = "Modern Trap Hat Roll",
            region = BeatRegion.INTERNATIONAL,
            genre = "Trap",
            bpm = 140,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.VERSE,
            mood = "Cứng cáp",
            tags = listOf("trap", "hihat", "modern"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                buildList {
                    addAll(drum2Bars(intArrayOf(0, 10), intArrayOf(8), intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)))
                    // 1/32 hat roll near end of bar 2
                    for (k in 0 until 6) add(n(42, 7.0 + k * 0.125, 0.1, 86))
                }
            }
        ),
        FreeBeatAsset(
            id = "int_dnb_break",
            name = "Liquid Drum & Bass Break",
            region = BeatRegion.INTERNATIONAL,
            genre = "Drum & Bass",
            bpm = 172,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.DROP,
            mood = "Tốc độ",
            tags = listOf("dnb", "jungle", "fast"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 10),
                    snareSteps = intArrayOf(4, 12, 15),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)
                )
            }
        ),
        FreeBeatAsset(
            id = "int_lofi_drums",
            name = "Dusty Vinyl Lo-fi Kit",
            region = BeatRegion.INTERNATIONAL,
            genre = "Lo-fi",
            bpm = 76,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.INTRO,
            mood = "Thư giãn",
            tags = listOf("lo-fi", "chill", "vinyl"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 7, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14),
                    velKick = 92, velSnare = 78, velHat = 56
                )
            }
        ),
        FreeBeatAsset(
            id = "int_jazz_ii_v_i",
            name = "Jazz ii-V-I Comping",
            region = BeatRegion.INTERNATIONAL,
            genre = "Jazz",
            bpm = 120,
            rootMidi = 60,
            keyLabel = "C",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.BRIDGE,
            mood = "Tinh tế",
            tags = listOf("jazz", "swing", "ii-v-i"),
            instrument = StudioInstrumentType.ELECTRIC_PIANO,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(50, 53, 57, 60), // Dm7
                        intArrayOf(55, 59, 62, 65), // G7
                        intArrayOf(48, 52, 55, 59), // Cmaj7
                        intArrayOf(48, 52, 55, 59)  // Cmaj7
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "stab",
                    vel = 80
                )
            }
        ),
        FreeBeatAsset(
            id = "int_blues_walk",
            name = "12-Bar Blues Walk Bass",
            region = BeatRegion.INTERNATIONAL,
            genre = "Blues",
            bpm = 96,
            rootMidi = 40,
            keyLabel = "E",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.VERSE,
            mood = "Gai góc",
            tags = listOf("blues", "shuffle", "bass"),
            instrument = StudioInstrumentType.BASS,
            notesProvider = { tr ->
                bassSteps(
                    40, tr,
                    listOf(
                        Triple(0, 0.0, 0.8), Triple(4, 1.0, 0.8), Triple(7, 2.0, 0.8), Triple(9, 3.0, 0.8),
                        Triple(10, 4.0, 0.8), Triple(9, 5.0, 0.8), Triple(7, 6.0, 0.8), Triple(4, 7.0, 0.8)
                    ),
                    vel = 104
                )
            }
        ),
        FreeBeatAsset(
            id = "int_funk_slap",
            name = "Funk Syncopated Slap",
            region = BeatRegion.INTERNATIONAL,
            genre = "Funk",
            bpm = 110,
            rootMidi = 40,
            keyLabel = "Em",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BASS_LINE,
            section = BeatSection.CHORUS,
            mood = "Sôi nổi",
            tags = listOf("funk", "slap", "syncopated"),
            instrument = StudioInstrumentType.SLAP_BASS,
            notesProvider = { tr ->
                bassSteps(
                    40, tr,
                    listOf(
                        Triple(0, 0.0, 0.3), Triple(12, 0.75, 0.25), Triple(0, 1.5, 0.3),
                        Triple(10, 2.25, 0.25), Triple(12, 3.0, 0.3),
                        Triple(0, 4.0, 0.3), Triple(7, 4.75, 0.25), Triple(10, 5.5, 0.3),
                        Triple(12, 6.5, 0.3), Triple(7, 7.25, 0.4)
                    ),
                    vel = 114
                )
            }
        ),
        FreeBeatAsset(
            id = "int_soul_organ",
            name = "Warm Soul Organ Chords",
            region = BeatRegion.INTERNATIONAL,
            genre = "Soul",
            bpm = 84,
            rootMidi = 60,
            keyLabel = "F",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.CHORUS,
            mood = "Ấm áp",
            tags = listOf("soul", "organ", "gospel"),
            instrument = StudioInstrumentType.ORGAN,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(53, 57, 60, 64),
                        intArrayOf(50, 53, 57, 60),
                        intArrayOf(46, 50, 53, 57),
                        intArrayOf(48, 52, 55, 58)
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pad",
                    vel = 82
                )
            }
        ),
        FreeBeatAsset(
            id = "int_rnb_pocket",
            name = "Late Night R&B Pocket",
            region = BeatRegion.INTERNATIONAL,
            genre = "R&B",
            bpm = 82,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.VERSE,
            mood = "Trầm lắng",
            tags = listOf("r&b", "chill", "pocket"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 6, 10),
                    snareSteps = intArrayOf(4, 12),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14),
                    openHatSteps = intArrayOf(15)
                )
            }
        ),
        FreeBeatAsset(
            id = "int_reggae_skank",
            name = "Island Reggae Skank",
            region = BeatRegion.INTERNATIONAL,
            genre = "Reggae",
            bpm = 80,
            rootMidi = 60,
            keyLabel = "G",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BACKING_TRACK,
            section = BeatSection.VERSE,
            mood = "Phóng khoáng",
            tags = listOf("reggae", "skank", "island"),
            instrument = StudioInstrumentType.ELECTRIC_GUITAR_CLEAN,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(55, 59, 62),
                        intArrayOf(55, 59, 62),
                        intArrayOf(52, 55, 59),
                        intArrayOf(48, 52, 55)
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "reggae",
                    vel = 88
                )
            }
        ),
        FreeBeatAsset(
            id = "int_country_pick",
            name = "Country Train Strum",
            region = BeatRegion.INTERNATIONAL,
            genre = "Country",
            bpm = 112,
            rootMidi = 60,
            keyLabel = "D",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BACKING_TRACK,
            section = BeatSection.VERSE,
            mood = "Mộc mạc",
            tags = listOf("country", "acoustic", "strum"),
            instrument = StudioInstrumentType.ACOUSTIC_GUITAR,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(50, 54, 57, 62), // D
                        intArrayOf(55, 59, 62, 67), // G
                        intArrayOf(57, 61, 64, 69), // A
                        intArrayOf(50, 54, 57, 62)  // D
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "arp",
                    vel = 86
                )
            }
        ),
        FreeBeatAsset(
            id = "int_classical_alb",
            name = "Classical Alberti Strings",
            region = BeatRegion.INTERNATIONAL,
            genre = "Classical",
            bpm = 100,
            rootMidi = 60,
            keyLabel = "C",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.MELODIC_LOOP,
            section = BeatSection.INTRO,
            mood = "Trang trọng",
            tags = listOf("classical", "alberti", "piano"),
            instrument = StudioInstrumentType.ACOUSTIC_GRAND,
            notesProvider = { tr ->
                buildList {
                    val figs = listOf(
                        intArrayOf(48, 55, 52, 55),
                        intArrayOf(48, 55, 52, 55),
                        intArrayOf(47, 55, 53, 55),
                        intArrayOf(48, 55, 52, 55)
                    )
                    figs.forEachIndexed { idx, f ->
                        val base = idx * 2.0
                        for (k in 0 until 8) {
                            add(n(f[k % 4] + tr, base + k * 0.25, 0.22, if (k % 4 == 0) 90 else 72))
                        }
                    }
                }
            }
        ),
        FreeBeatAsset(
            id = "int_cinematic_ost",
            name = "Cinematic Heroic Brass",
            region = BeatRegion.INTERNATIONAL,
            genre = "Cinematic",
            bpm = 90,
            rootMidi = 60,
            keyLabel = "Dm",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.BACKING_TRACK,
            section = BeatSection.OUTRO,
            mood = "Hùng tráng",
            tags = listOf("cinematic", "epic", "film", "brass"),
            instrument = StudioInstrumentType.FRENCH_HORN,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(50, 57, 62),
                        intArrayOf(46, 53, 58),
                        intArrayOf(48, 55, 60),
                        intArrayOf(45, 52, 57)
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pad",
                    vel = 96
                )
            }
        ),
        FreeBeatAsset(
            id = "int_ambient_drift",
            name = "Ambient Shimmer Drift",
            region = BeatRegion.INTERNATIONAL,
            genre = "Ambient",
            bpm = 70,
            rootMidi = 60,
            keyLabel = "Em",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.OUTRO,
            mood = "Không gian",
            tags = listOf("ambient", "pad", "space", "meditation"),
            instrument = StudioInstrumentType.SYNTH_PAD,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(52, 59, 64, 67),
                        intArrayOf(48, 55, 60, 64)
                    ),
                    transpose = tr,
                    beatsPerChord = 4.0,
                    style = "pad",
                    vel = 68
                )
            }
        ),
        FreeBeatAsset(
            id = "int_worship_pad",
            name = "Worship Anthemic Swell",
            region = BeatRegion.INTERNATIONAL,
            genre = "Worship",
            bpm = 72,
            rootMidi = 60,
            keyLabel = "G",
            isPitched = true,
            durationBeats = 8.0,
            assetType = BeatAssetType.CHORD_PROGRESSION,
            section = BeatSection.CHORUS,
            mood = "Trang nghiêm",
            tags = listOf("worship", "pad", "uplifting"),
            instrument = StudioInstrumentType.SYNTH_PAD,
            notesProvider = { tr ->
                chordProg(
                    listOf(
                        intArrayOf(55, 62, 67, 71), // G
                        intArrayOf(50, 57, 62, 66), // D
                        intArrayOf(52, 59, 64, 67), // Em
                        intArrayOf(48, 55, 60, 64)  // C
                    ),
                    transpose = tr,
                    beatsPerChord = 2.0,
                    style = "pad",
                    vel = 78
                )
            }
        ),
        FreeBeatAsset(
            id = "int_latin_clave",
            name = "Latin Reggaeton Dem Bow",
            region = BeatRegion.INTERNATIONAL,
            genre = "Latin",
            bpm = 96,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Nhiệt đới",
            tags = listOf("latin", "reggaeton", "dembow"),
            instrument = StudioInstrumentType.LATIN_PERCUSSION,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 4, 8, 12),
                    snareSteps = intArrayOf(3, 6, 11, 14),
                    hatSteps = intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)
                )
            }
        ),
        FreeBeatAsset(
            id = "int_afrobeat_groove",
            name = "Afrobeat Log Bounce",
            region = BeatRegion.INTERNATIONAL,
            genre = "Afrobeat",
            bpm = 104,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 8.0,
            assetType = BeatAssetType.DRUM_PATTERN,
            section = BeatSection.CHORUS,
            mood = "Cuốn hút",
            tags = listOf("afrobeat", "syncopated", "summer"),
            instrument = StudioInstrumentType.LATIN_PERCUSSION,
            notesProvider = {
                drum2Bars(
                    kickSteps = intArrayOf(0, 6, 8, 13),
                    snareSteps = intArrayOf(3, 6, 11, 14),
                    hatSteps = intArrayOf(0, 1, 4, 6, 8, 9, 12, 14)
                )
            }
        ),
        // ─── FILLS & TRANSITIONS ───────────────────────────────────────────────
        FreeBeatAsset(
            id = "fill_pop_tom_roll",
            name = "1-Bar Tom & Snare Fill",
            region = BeatRegion.INTERNATIONAL,
            genre = "Pop",
            bpm = 118,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 4.0,
            assetType = BeatAssetType.FILL,
            section = BeatSection.FILL,
            mood = "Chuyển đoạn",
            tags = listOf("fill", "tom", "snare", "transition"),
            instrument = StudioInstrumentType.DRUM_KIT,
            notesProvider = {
                listOf(
                    n(38, 0.0, 0.25, 92), n(38, 0.5, 0.25, 96),
                    n(48, 1.0, 0.25, 100), n(48, 1.25, 0.25, 102),
                    n(45, 1.5, 0.25, 104), n(45, 1.75, 0.25, 106),
                    n(38, 2.0, 0.25, 108), n(38, 2.25, 0.25, 110),
                    n(38, 2.5, 0.25, 114), n(38, 2.75, 0.25, 116),
                    n(41, 3.0, 0.25, 120), n(49, 3.5, 0.5, 122)
                )
            }
        ),
        FreeBeatAsset(
            id = "trans_edm_snare_riser",
            name = "EDM Build-Up Snare Riser",
            region = BeatRegion.INTERNATIONAL,
            genre = "EDM",
            bpm = 128,
            rootMidi = 60,
            keyLabel = "Drums",
            isPitched = false,
            durationBeats = 4.0,
            assetType = BeatAssetType.TRANSITION,
            section = BeatSection.TRANSITION,
            mood = "Dồn dập",
            tags = listOf("transition", "riser", "buildup", "edm"),
            instrument = StudioInstrumentType.ELECTRONIC_DRUMS,
            notesProvider = {
                buildList {
                    add(n(38, 0.0, 0.2, 82))
                    add(n(38, 0.5, 0.2, 88))
                    add(n(38, 1.0, 0.2, 92))
                    add(n(38, 1.5, 0.2, 96))
                    for (k in 0 until 4) add(n(38, 2.0 + k * 0.25, 0.15, 100 + k * 4))
                    for (k in 0 until 6) add(n(38, 3.0 + k * 0.125, 0.1, 112 + k * 2))
                    add(n(49, 3.75, 0.25, 124))
                }
            }
        )
    )

    val allGenres: List<String> by lazy {
        assets.map { it.genre }.distinct().sorted()
    }
}

@Composable
fun FreeBeatLibraryPanel(
    project: StudioProject,
    synthEngine: StudioSynthEngine,
    onInsertAsset: (FreeBeatInsertPayload) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { context.getSharedPreferences("piano_studio_beat_lib_prefs", Context.MODE_PRIVATE) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedRegion by remember { mutableStateOf<BeatRegion?>(null) }
    var selectedType by remember { mutableStateOf<BeatAssetType?>(null) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var favorites by remember(prefs) {
        mutableStateOf(prefs.getStringSet("favorite_beats", emptySet())?.toSet() ?: emptySet())
    }
    var transposeSemitones by remember { mutableIntStateOf(0) }
    var matchProjectBpm by remember { mutableStateOf(true) }
    var previewingId by remember { mutableStateOf<String?>(null) }
    var previewJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        previewingId = null
        synthEngine.allNotesOff()
    }

    DisposableEffect(Unit) {
        onDispose { stopPreview() }
    }

    fun toggleFavorite(id: String) {
        val next = if (id in favorites) favorites - id else favorites + id
        favorites = next
        prefs.edit().putStringSet("favorite_beats", next).apply()
    }

    fun togglePreview(asset: FreeBeatAsset) {
        if (previewingId == asset.id) {
            stopPreview()
            return
        }
        stopPreview()
        previewingId = asset.id
        previewJob = scope.launch {
            synthEngine.start()
            val bpm = if (matchProjectBpm) project.bpm else asset.bpm
            val msPerBeat = 60_000.0 / bpm.coerceIn(40, 240)
            val payload = FreeBeatCatalog.buildInsertPayload(asset, transposeSemitones, matchProjectBpm, project.bpm)
            val sorted = payload.clip.notes.sortedBy { it.startBeat }
            val startWall = System.currentTimeMillis()
            for (note in sorted) {
                val targetMs = startWall + (note.startBeat * msPerBeat).roundToLong()
                val waitMs = targetMs - System.currentTimeMillis()
                if (waitMs > 0) delay(waitMs)
                val vid = "lib_${asset.id}_${note.id}"
                synthEngine.noteOn(vid, "beat_lib_preview", asset.instrument, note.midi, note.velocity)
                launch {
                    val holdMs = (note.durationBeats * msPerBeat).roundToLong().coerceIn(80L, 1200L)
                    delay(holdMs)
                    synthEngine.noteOff(vid)
                }
            }
            val endWait = startWall + (asset.durationBeats * msPerBeat).roundToLong() - System.currentTimeMillis()
            if (endWait > 0) delay(endWait)
            if (previewingId == asset.id) previewingId = null
        }
    }

    val filteredAssets = remember(searchQuery, selectedRegion, selectedType, selectedGenre, favoritesOnly, favorites) {
        val q = searchQuery.trim().lowercase()
        FreeBeatCatalog.assets.filter { a ->
            val matchRegion = selectedRegion == null || a.region == selectedRegion
            val matchType = selectedType == null || a.assetType == selectedType
            val matchGenre = selectedGenre == null || a.genre == selectedGenre
            val matchFav = !favoritesOnly || a.id in favorites
            val matchQuery = q.isEmpty() ||
                a.name.lowercase().contains(q) ||
                a.genre.lowercase().contains(q) ||
                a.mood.lowercase().contains(q) ||
                a.section.label.lowercase().contains(q) ||
                a.tags.any { it.lowercase().contains(q) }
            matchRegion && matchType && matchGenre && matchFav && matchQuery
        }
    }

    val visibleGenres = remember(selectedRegion) {
        FreeBeatCatalog.assets
            .filter { selectedRegion == null || it.region == selectedRegion }
            .map { it.genre }
            .distinct()
            .sorted()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(c.bg)
            .testTag("free_beat_library_screen"),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioCard(goldAccent = true) {
                StudioSectionHeader(
                    label = "Thư viện Beat Free (${FreeBeatCatalog.assets.size} pattern)",
                    subtitle = "Pattern MIDI gốc tạo trực tiếp trong app · Việt Nam, Hàn Quốc & Quốc tế · Chỉnh sửa tự do."
                )
                Surface(
                    color = c.successContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.Verified, contentDescription = null, tint = c.success, modifier = Modifier.size(15.dp))
                        Text(
                            text = "Bản quyền trung thực: $FREE_BEAT_LICENSE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.success
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = c.textMuted) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Xoá tìm kiếm", tint = c.textMuted)
                        }
                    }
                },
                placeholder = { Text("Tìm V-Pop, K-Pop, Lo-fi, Trap, Bolero, Fill...") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("beat_lib_search")
            )
        }

        // Tempo match & Key transpose controls
        item {
            Surface(
                color = c.surface,
                shape = StudioTokens.ControlShape,
                border = BorderStroke(0.7.dp, c.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Dịch tông:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary)
                            IconButton(
                                onClick = { transposeSemitones = (transposeSemitones - 1).coerceAtLeast(-6) },
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("beat_lib_transpose_down")
                            ) {
                                Text("−", fontWeight = FontWeight.Bold, color = c.textPrimary)
                            }
                            Text(
                                text = if (transposeSemitones > 0) "+$transposeSemitones st" else "$transposeSemitones st",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.secondary
                            )
                            IconButton(
                                onClick = { transposeSemitones = (transposeSemitones + 1).coerceAtMost(6) },
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("beat_lib_transpose_up")
                            ) {
                                Text("+", fontWeight = FontWeight.Bold, color = c.textPrimary)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Khớp ${project.bpm} BPM", fontSize = 11.sp, color = c.textSecondary)
                            Switch(
                                checked = matchProjectBpm,
                                onCheckedChange = { matchProjectBpm = it },
                                modifier = Modifier.testTag("beat_lib_match_bpm")
                            )
                        }
                    }
                }
            }
        }

        // Region & Favorites filters
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = favoritesOnly,
                    onClick = { favoritesOnly = !favoritesOnly },
                    leadingIcon = {
                        Icon(
                            if (favoritesOnly) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Yêu thích (${favorites.size})", maxLines = 1) },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("beat_lib_fav_chip")
                )
                FilterChip(
                    selected = selectedRegion == null,
                    onClick = { selectedRegion = null; selectedGenre = null },
                    label = { Text("Tất cả", maxLines = 1) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
                BeatRegion.entries.forEach { reg ->
                    FilterChip(
                        selected = selectedRegion == reg,
                        onClick = { selectedRegion = reg; selectedGenre = null },
                        label = { Text(reg.label, maxLines = 1) },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("beat_lib_region_${reg.name.lowercase()}")
                    )
                }
            }
        }

        // Asset type filters
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { selectedType = null },
                    label = { Text("Mọi loại", maxLines = 1) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
                BeatAssetType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = if (selectedType == type) null else type },
                        label = { Text(type.label, maxLines = 1) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }

        // Genre chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedGenre == null,
                    onClick = { selectedGenre = null },
                    label = { Text("Mọi thể loại", maxLines = 1) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
                visibleGenres.forEach { genre ->
                    FilterChip(
                        selected = selectedGenre == genre,
                        onClick = { selectedGenre = if (selectedGenre == genre) null else genre },
                        label = { Text(genre, maxLines = 1) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }

        if (filteredAssets.isEmpty()) {
            item {
                StudioEmptyState(
                    icon = Icons.Outlined.MusicOff,
                    title = "Không tìm thấy pattern phù hợp",
                    description = "Thử xoá từ khoá tìm kiếm hoặc đổi bộ lọc khu vực / loại beat."
                )
            }
        }

        items(filteredAssets, key = { it.id }) { asset ->
            val isFav = asset.id in favorites
            val isPreviewing = previewingId == asset.id
            val shownKey = FreeBeatCatalog.transposedKeyLabel(asset.keyLabel, asset.isPitched, transposeSemitones)
            val shownBpm = if (matchProjectBpm) "${project.bpm} (gốc ${asset.bpm})" else "${asset.bpm}"

            StudioCard(goldAccent = isPreviewing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = asset.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${asset.region.label} · ${asset.genre} · ${asset.section.label} · ${asset.mood}",
                                fontSize = 11.sp,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { toggleFavorite(asset.id) },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("beat_lib_fav_${asset.id}")
                        ) {
                            Icon(
                                if (isFav) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                contentDescription = if (isFav) "Bỏ yêu thích" else "Thêm yêu thích",
                                tint = if (isFav) c.secondary else c.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BeatInfoPill(asset.assetType.label, c.primaryContainer, c.onPrimaryContainer)
                        BeatInfoPill("BPM $shownBpm", c.surfaceElevated, c.textSecondary)
                        BeatInfoPill("Key: $shownKey", c.surfaceElevated, c.textSecondary)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioSecondaryButton(
                            text = if (isPreviewing) "Dừng" else "Nghe",
                            icon = if (isPreviewing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            onClick = { togglePreview(asset) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("beat_lib_preview_${asset.id}")
                        )
                        StudioPrimaryButton(
                            text = "Chèn MIDI",
                            icon = Icons.Outlined.Add,
                            onClick = {
                                stopPreview()
                                val payload = FreeBeatCatalog.buildInsertPayload(
                                    asset = asset,
                                    transposeSemitones = transposeSemitones,
                                    matchProjectBpm = matchProjectBpm,
                                    projectBpm = project.bpm
                                )
                                onInsertAsset(payload)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("beat_lib_insert_${asset.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BeatInfoPill(
    text: String,
    bgColor: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color
) {
    Surface(color = bgColor, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
