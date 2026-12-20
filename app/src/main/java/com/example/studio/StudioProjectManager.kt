package com.example.studio

import android.content.Context
import android.util.Log
import com.example.R
import com.example.music.model.*
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.ceil

/**
 * Manages Studio project persistence (local JSON + optional private per-user Firestore metadata sync),
 * templates, duplication, deletion, recent projects, and bidirectional conversion with ScoreDocument
 * so compositions flow seamlessly into Score, Play, Hands, and 3D Performance Studio.
 */
class StudioProjectManager(private val context: Context) {

    private val projectDir = File(context.filesDir, "studio_projects").apply { mkdirs() }
    val audioClipsDir = File(context.filesDir, "studio_audio").apply { mkdirs() }

    private fun dbOrNull(): FirebaseFirestore? = runCatching {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }.getOrNull()

    fun listLocalProjects(): List<StudioProject> {
        return projectDir.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { file ->
                runCatching { StudioProjectJson.decode(file.readText()) }.getOrNull()
            }
            ?.sortedByDescending { it.updatedAtMs }
            .orEmpty()
    }

    fun saveLocal(project: StudioProject): StudioProject {
        val updated = project.copy(updatedAtMs = System.currentTimeMillis())
        val safeId = sanitizeId(updated.id)
        File(projectDir, "$safeId.json").writeText(StudioProjectJson.encode(updated))
        return updated
    }

    fun deleteLocal(projectId: String) {
        val safeId = sanitizeId(projectId)
        File(projectDir, "$safeId.json").delete()
    }

    fun duplicate(project: StudioProject): StudioProject {
        val copy = project.copy(
            id = UUID.randomUUID().toString(),
            title = "${project.title} (Copy)",
            updatedAtMs = System.currentTimeMillis()
        )
        return saveLocal(copy)
    }

    suspend fun syncProjectToCloud(project: StudioProject): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = Firebase.auth.currentUser?.uid
            ?: return@withContext Result.failure(IllegalStateException("Sign in with Google to cloud-sync Studio projects."))
        val db = dbOrNull() ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        val safeId = sanitizeId(project.id)
        val encoded = StudioProjectJson.encode(project)
        if (encoded.length > 440_000) {
            return@withContext Result.failure(IllegalStateException("Project metadata exceeds 440 KB Firestore limit. Saved locally."))
        }
        try {
            val payload = mapOf(
                "userId" to uid,
                "projectId" to safeId,
                "title" to project.title.ifBlank { "Untitled Session" }.take(140),
                "bpm" to project.bpm.coerceIn(20, 300),
                "trackCount" to project.tracks.size,
                "projectJson" to encoded,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(uid)
                .collection("studio_projects").document(safeId)
                .set(payload).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("StudioProjectMgr", "Cloud sync failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchCloudProjects(): List<StudioProject> = withContext(Dispatchers.IO) {
        val uid = Firebase.auth.currentUser?.uid ?: return@withContext emptyList()
        val db = dbOrNull() ?: return@withContext emptyList()
        runCatching {
            val snap = db.collection("users").document(uid)
                .collection("studio_projects")
                .limit(30)
                .get().await()
            snap.documents.mapNotNull { doc ->
                val raw = doc.getString("projectJson") ?: return@mapNotNull null
                runCatching { StudioProjectJson.decode(raw) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun toJson(project: StudioProject): String = StudioProjectJson.encode(project)

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80).ifBlank { "studio_proj" }

    companion object {
        /**
         * Converts a Studio multi-track project into a playable [ScoreDocument] so it opens
         * immediately in Score Studio, Piano Player, Waterfall Hands, and 3D Performance Studio.
         */
        fun toScoreDocument(project: StudioProject): ScoreDocument {
            val anySolo = project.tracks.any { it.solo }
            val allNotes = ArrayList<Triple<StudioMidiNote, Double, StudioInstrumentType>>()
            project.tracks.forEach { t ->
                if (t.muted || (anySolo && !t.solo) || t.instrument.isDrumKit) return@forEach
                t.clips.forEach { clip ->
                    if (clip.kind != StudioClipKind.MIDI) return@forEach
                    clip.notes.forEach { note ->
                        allNotes.add(Triple(note, clip.startBeat + note.startBeat, t.instrument))
                    }
                }
            }
            val beatsPerMeasure = project.timeSigNumerator.toDouble() * (4.0 / project.timeSigDenominator.coerceAtLeast(1).toDouble())
            val maxBeat = allNotes.maxOfOrNull { it.second + it.first.durationBeats } ?: (project.totalBars * beatsPerMeasure)
            val measureCount = ceil(maxBeat / beatsPerMeasure).toInt().coerceIn(4, 256)

            val groupedByMeasure = allNotes.groupBy { (it.second / beatsPerMeasure).toInt().coerceIn(0, measureCount - 1) }
            val measures = (0 until measureCount).map { mIdx ->
                val raw = groupedByMeasure[mIdx].orEmpty()
                val notes = raw.sortedBy { it.second }.map { (note, globalStart, _) ->
                    val localBeat = (globalStart - mIdx * beatsPerMeasure).coerceIn(0.0, (beatsPerMeasure - 0.05).coerceAtLeast(0.0))
                    val dur = note.durationBeats.coerceAtLeast(0.125)
                    val (noteType, dotCount) = NoteType.fromDurationWithDots(dur)
                    val hand = if (note.midi >= 60) Hand.RIGHT else Hand.LEFT
                    ScoreNote(
                        id = note.id,
                        pitch = Pitch.fromMidi(note.midi),
                        isRest = false,
                        hand = hand,
                        staff = if (hand == Hand.RIGHT) 1 else 2,
                        voice = if (hand == Hand.RIGHT) 1 else 2,
                        startBeatInMeasure = localBeat,
                        durationBeats = dur,
                        noteType = noteType,
                        dotted = dotCount > 0,
                        dotCount = dotCount,
                        velocity = note.velocity.coerceIn(1, 127)
                    )
                }
                ScoreMeasure(
                    number = mIdx + 1,
                    notes = notes
                )
            }

            return ScoreDocument(
                id = "studio_${project.id}",
                title = project.title.ifBlank { "Studio Composition" },
                composer = "Studio Workspace",
                keySignature = KeySignature(0),
                timeSignature = TimeSignature(beats = project.timeSigNumerator, beatType = project.timeSigDenominator),
                tempoBpm = project.bpm.coerceIn(20, 300),
                measures = measures,
                isAiArrangement = false,
                sourceProvenance = "Studio MIDI"
            )
        }

        /**
         * Imports an existing [ScoreDocument] (from Score, Library, or AI Lab) into a Studio project.
         */
        fun fromScoreDocument(score: ScoreDocument): StudioProject {
            val beatsPerMeasure = score.timeSignature.measureQuarterBeats
            val rhNotes = ArrayList<StudioMidiNote>()
            val lhNotes = ArrayList<StudioMidiNote>()
            score.measures.forEachIndexed { idx, m ->
                val base = idx * beatsPerMeasure
                m.notes.forEach { n ->
                    if (n.isRest) return@forEach
                    val p = n.pitch ?: return@forEach
                    val smn = StudioMidiNote(
                        id = n.id,
                        midi = p.midiNumber,
                        startBeat = base + n.startBeatInMeasure,
                        durationBeats = n.durationBeats.coerceAtLeast(0.125),
                        velocity = n.velocity.coerceIn(1, 127)
                    )
                    if (n.hand == Hand.RIGHT) rhNotes.add(smn) else lhNotes.add(smn)
                }
            }
            val totalLen = (score.measures.size * beatsPerMeasure).coerceAtLeast(8.0)
            return StudioProject(
                title = score.title.ifBlank { "Imported Score" },
                bpm = score.tempoBpm.coerceIn(30, 260),
                timeSigNumerator = score.timeSignature.beats,
                timeSigDenominator = score.timeSignature.beatType,
                totalBars = score.measures.size.coerceAtLeast(8),
                loopEndBeat = totalLen.coerceAtMost(32.0),
                tracks = listOf(
                    StudioTrack(
                        name = "Piano (RH)",
                        instrument = StudioInstrumentType.ACOUSTIC_GRAND,
                        colorArgb = StudioTrackColors.palette[0],
                        clips = if (rhNotes.isEmpty()) emptyList() else listOf(
                            StudioClip(name = "${score.title} RH", startBeat = 0.0, lengthBeats = totalLen, notes = rhNotes)
                        )
                    ),
                    StudioTrack(
                        name = "Piano (LH)",
                        instrument = StudioInstrumentType.ACOUSTIC_GRAND,
                        colorArgb = StudioTrackColors.palette[1],
                        clips = if (lhNotes.isEmpty()) emptyList() else listOf(
                            StudioClip(name = "${score.title} LH", startBeat = 0.0, lengthBeats = totalLen, notes = lhNotes)
                        )
                    )
                )
            )
        }
    }
}

/**
 * Built-in zero-dependency JSON serializer/deserializer for [StudioProject] using org.json.
 */
object StudioProjectJson {

    fun encode(project: StudioProject): String {
        val root = JSONObject()
        root.put("id", project.id)
        root.put("title", project.title)
        root.put("bpm", project.bpm)
        root.put("timeSigNumerator", project.timeSigNumerator)
        root.put("timeSigDenominator", project.timeSigDenominator)
        root.put("totalBars", project.totalBars)
        root.put("loopEnabled", project.loopEnabled)
        root.put("loopStartBeat", project.loopStartBeat)
        root.put("loopEndBeat", project.loopEndBeat)
        root.put("masterVolume", project.masterVolume.toDouble())
        root.put("masterFx", encodeFx(project.masterFx))
        root.put("updatedAtMs", project.updatedAtMs)
        val tracksArr = JSONArray()
        project.tracks.forEach { t ->
            val tObj = JSONObject()
            tObj.put("id", t.id)
            tObj.put("name", t.name)
            tObj.put("instrument", t.instrument.name)
            tObj.put("colorArgb", t.colorArgb)
            tObj.put("volume", t.volume.toDouble())
            tObj.put("pan", t.pan.toDouble())
            tObj.put("muted", t.muted)
            tObj.put("solo", t.solo)
            tObj.put("fx", encodeFx(t.fx))
            val clipsArr = JSONArray()
            t.clips.forEach { c ->
                val cObj = JSONObject()
                cObj.put("id", c.id)
                cObj.put("name", c.name)
                cObj.put("kind", c.kind.name)
                cObj.put("startBeat", c.startBeat)
                cObj.put("lengthBeats", c.lengthBeats)
                if (c.audioFileName != null) cObj.put("audioFileName", c.audioFileName)
                val notesArr = JSONArray()
                c.notes.forEach { n ->
                    val nObj = JSONObject()
                    nObj.put("id", n.id)
                    nObj.put("midi", n.midi)
                    nObj.put("startBeat", n.startBeat)
                    nObj.put("durationBeats", n.durationBeats)
                    nObj.put("velocity", n.velocity)
                    notesArr.put(nObj)
                }
                cObj.put("notes", notesArr)
                clipsArr.put(cObj)
            }
            tObj.put("clips", clipsArr)
            tracksArr.put(tObj)
        }
        root.put("tracks", tracksArr)
        return root.toString()
    }

    fun decode(raw: String): StudioProject {
        val root = JSONObject(raw)
        val tracksArr = root.optJSONArray("tracks") ?: JSONArray()
        val tracks = (0 until tracksArr.length()).map { ti ->
            val tObj = tracksArr.getJSONObject(ti)
            val clipsArr = tObj.optJSONArray("clips") ?: JSONArray()
            val clips = (0 until clipsArr.length()).map { ci ->
                val cObj = clipsArr.getJSONObject(ci)
                val notesArr = cObj.optJSONArray("notes") ?: JSONArray()
                val notes = (0 until notesArr.length()).map { ni ->
                    val nObj = notesArr.getJSONObject(ni)
                    StudioMidiNote(
                        id = nObj.optString("id", UUID.randomUUID().toString()),
                        midi = nObj.optInt("midi", 60),
                        startBeat = nObj.optDouble("startBeat", 0.0),
                        durationBeats = nObj.optDouble("durationBeats", 1.0),
                        velocity = nObj.optInt("velocity", 96)
                    )
                }
                StudioClip(
                    id = cObj.optString("id", UUID.randomUUID().toString()),
                    name = cObj.optString("name", "Clip"),
                    kind = runCatching { StudioClipKind.valueOf(cObj.optString("kind", "MIDI")) }
                        .getOrDefault(StudioClipKind.MIDI),
                    startBeat = cObj.optDouble("startBeat", 0.0),
                    lengthBeats = cObj.optDouble("lengthBeats", 4.0),
                    notes = notes,
                    audioFileName = if (cObj.has("audioFileName") && !cObj.isNull("audioFileName")) cObj.getString("audioFileName") else null
                )
            }
            StudioTrack(
                id = tObj.optString("id", UUID.randomUUID().toString()),
                name = tObj.optString("name", "Track ${ti + 1}"),
                instrument = runCatching { StudioInstrumentType.valueOf(tObj.optString("instrument", "ACOUSTIC_GRAND")) }
                    .getOrDefault(StudioInstrumentType.ACOUSTIC_GRAND),
                colorArgb = tObj.optLong("colorArgb", StudioTrackColors.palette[ti % StudioTrackColors.palette.size]),
                volume = tObj.optDouble("volume", 0.85).toFloat(),
                pan = tObj.optDouble("pan", 0.0).toFloat(),
                muted = tObj.optBoolean("muted", false),
                solo = tObj.optBoolean("solo", false),
                fx = decodeFx(tObj.optJSONObject("fx")),
                clips = clips
            )
        }
        return StudioProject(
            id = root.optString("id", UUID.randomUUID().toString()),
            title = root.optString("title", "Untitled Session"),
            bpm = root.optInt("bpm", 112).coerceIn(20, 300),
            timeSigNumerator = root.optInt("timeSigNumerator", 4).coerceIn(1, 16),
            timeSigDenominator = root.optInt("timeSigDenominator", 4).coerceIn(1, 16),
            totalBars = root.optInt("totalBars", 16).coerceIn(4, 256),
            loopEnabled = root.optBoolean("loopEnabled", true),
            loopStartBeat = root.optDouble("loopStartBeat", 0.0),
            loopEndBeat = root.optDouble("loopEndBeat", 16.0),
            masterVolume = root.optDouble("masterVolume", 0.85).toFloat(),
            masterFx = decodeFx(root.optJSONObject("masterFx")),
            tracks = tracks,
            updatedAtMs = root.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }

    private fun encodeFx(fx: StudioFxState): JSONObject = JSONObject().apply {
        put("reverbMix", fx.reverbMix.toDouble())
        put("delayMix", fx.delayMix.toDouble())
        put("delayBeats", fx.delayBeats.toDouble())
        put("eqLowGain", fx.eqLowGain.toDouble())
        put("eqMidGain", fx.eqMidGain.toDouble())
        put("eqHighGain", fx.eqHighGain.toDouble())
        put("compressorAmount", fx.compressorAmount.toDouble())
    }

    private fun decodeFx(obj: JSONObject?): StudioFxState {
        if (obj == null) return StudioFxState()
        return StudioFxState(
            reverbMix = obj.optDouble("reverbMix", 0.18).toFloat(),
            delayMix = obj.optDouble("delayMix", 0.0).toFloat(),
            delayBeats = obj.optDouble("delayBeats", 0.5).toFloat(),
            eqLowGain = obj.optDouble("eqLowGain", 0.0).toFloat(),
            eqMidGain = obj.optDouble("eqMidGain", 0.0).toFloat(),
            eqHighGain = obj.optDouble("eqHighGain", 0.0).toFloat(),
            compressorAmount = obj.optDouble("compressorAmount", 0.2).toFloat()
        )
    }
}
