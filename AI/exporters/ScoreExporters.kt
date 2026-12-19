package ai.exporters

import ai.core.music_data.CanonicalScore
import ai.core.music_data.TranscriptionOutput
import ai.core.musicxml.AiMusicXmlWriter
import ai.engines.midi.MidiTranscriptionEngine
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Multi-format exporters for verified AI Trans outputs:
 * - MusicXML 3.1 (.musicxml)
 * - Compressed MXL (.mxl) with META-INF/container.xml
 * - Standard MIDI (.mid) via MidiTranscriptionEngine.encodeToMidi
 * - Structured JSON diagnostic & validation report (.json) — pure Kotlin (zero Android JSON stubs)
 */
object ScoreExporters {

    fun toMusicXml(score: CanonicalScore): String = AiMusicXmlWriter.write(score)

    fun toMxlBytes(score: CanonicalScore, scoreFileName: String = "score.musicxml"): ByteArray {
        val xmlBytes = AiMusicXmlWriter.write(score).toByteArray(Charsets.UTF_8)
        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container>
              <rootfiles>
                <rootfile full-path="$scoreFileName"/>
              </rootfiles>
            </container>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(containerXml)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(scoreFileName))
            zos.write(xmlBytes)
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    fun toMidiBytes(score: CanonicalScore, ppq: Int = 480): ByteArray =
        MidiTranscriptionEngine.encodeToMidi(score, ppq)

    fun toJsonReport(output: TranscriptionOutput): String {
        val vr = output.validation
        val issuesJson = vr.issues.joinToString(",\n") { i ->
            val nid = if (i.noteId != null) jsonStr(i.noteId) else "null"
            """    {"measure": ${i.measureNumber}, "beat": ${i.beatPosition}, "code": ${jsonStr(i.code)}, "severity": ${jsonStr(i.severity.name)}, "detail": ${jsonStr(i.detail)}, "confidence": ${i.confidence}, "noteId": $nid}"""
        }
        val enginesJson = output.enginesUsed.joinToString(",\n") { e ->
            """    {"id": ${jsonStr(e.engineId)}, "displayName": ${jsonStr(e.displayName)}, "license": ${jsonStr(e.license)}, "status": ${jsonStr(e.status)}, "elapsedMs": ${e.elapsedMs}, "detail": ${jsonStr(e.detail)}}"""
        }
        val diagJson = output.diagnostics.joinToString(",\n") { d -> "    ${jsonStr(d)}" }
        return """
            {
              "title": ${jsonStr(output.score.title)},
              "composer": ${jsonStr(output.score.composer)},
              "sourceKind": ${jsonStr(output.score.sourceKind.name)},
              "sourceEngine": ${jsonStr(output.score.sourceEngine)},
              "keySignature": ${jsonStr("${output.score.keySignature.fifths} (${output.score.keySignature.mode})")},
              "timeSignature": ${jsonStr(output.score.timeSignature.displayName)},
              "tempoBpm": ${output.score.tempoBpm},
              "pageCount": ${output.score.pageCount},
              "measures": ${output.score.measures.size},
              "soundingNotes": ${output.score.soundingNoteCount},
              "validation": {
                "confidencePercent": ${vr.confidencePercent},
                "totalMeasures": ${vr.totalMeasures},
                "validTimingMeasures": ${vr.validTimingMeasures},
                "duplicateCount": ${vr.duplicateCount},
                "accidentalErrorCount": ${vr.accidentalErrorCount},
                "uncertainNoteCount": ${vr.uncertainNoteCount},
                "missingStaffCount": ${vr.missingStaffCount},
                "tieMismatchCount": ${vr.tieMismatchCount},
                "xmlRoundtripValid": ${vr.xmlRoundtripValid},
                "pageCountObserved": ${vr.pageCountObserved},
                "issues": [
            $issuesJson
                ]
              },
              "engines": [
            $enginesJson
              ],
              "diagnostics": [
            $diagJson
              ]
            }
        """.trimIndent()
    }

    private fun jsonStr(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
