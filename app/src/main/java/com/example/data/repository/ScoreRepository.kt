package com.example.data.repository

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.data.local.ScoreDao
import com.example.data.local.ScoreEntity
import com.example.music.midi.MidiCodec
import com.example.music.model.*
import com.example.music.pdf.ScorePdfExporter
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed class LoadedScoreContent {
    data class Notation(val score: ScoreDocument, val entity: ScoreEntity) : LoadedScoreContent()
    data class PdfReference(val file: File, val entity: ScoreEntity) : LoadedScoreContent()
    data class ImageReference(val file: File, val entity: ScoreEntity) : LoadedScoreContent()
}

class ScoreRepository(
    private val context: Context,
    private val dao: ScoreDao
) {
    val allScores: Flow<List<ScoreEntity>> = dao.observeAllScores()

    private val libraryDir: File
        get() = File(context.filesDir, "library_files").apply { if (!exists()) mkdirs() }

    private val omrSourcesDir: File
        get() = File(context.filesDir, "omr_sources").apply { if (!exists()) mkdirs() }

    fun getOriginalSourceForScore(scoreId: String): Pair<File, Boolean>? {
        val refFile = File(omrSourcesDir, "$scoreId.ref")
        if (!refFile.exists()) return null
        val content = runCatching { refFile.readText(Charsets.UTF_8).trim() }.getOrNull() ?: return null
        val parts = content.split('|', limit = 2)
        if (parts.size != 2) return null
        val isPdf = parts[0] == "pdf"
        val sourceFile = File(parts[1])
        return if (sourceFile.exists() && sourceFile.length() > 0L) sourceFile to isPdf else null
    }

    private fun deleteOriginalSourceForScore(scoreId: String) {
        val refFile = File(omrSourcesDir, "$scoreId.ref")
        if (refFile.exists()) {
            val content = runCatching { refFile.readText(Charsets.UTF_8).trim() }.getOrNull()
            val path = content?.substringAfter('|', "")
            if (!path.isNullOrBlank()) {
                runCatching { File(path).delete() }
            }
            runCatching { refFile.delete() }
        }
    }

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        // Keep My Library free of pre-bundled sample sheets; preserve user/downloaded FILE scores.
        dao.deleteAllSeededAssets()
    }

    suspend fun toggleFavorite(id: String, current: Boolean) = withContext(Dispatchers.IO) {
        dao.setFavorite(id, !current)
    }

    suspend fun deletePersonalScore(id: String) = withContext(Dispatchers.IO) {
        val entity = dao.getScoreById(id) ?: return@withContext
        if (entity.storageType == "FILE") {
            runCatching { File(entity.storagePath).delete() }
        }
        deleteOriginalSourceForScore(id)
        dao.deleteById(id)
    }

    suspend fun loadScore(id: String): LoadedScoreContent = withContext(Dispatchers.IO) {
        val entity = dao.getScoreById(id) ?: throw IllegalArgumentException("Score not found: $id")
        dao.markOpened(id, System.currentTimeMillis())

        when (entity.sourceFormat) {
            ScoreFormat.PDF_REFERENCE.name -> {
                val file = File(entity.storagePath)
                if (!file.exists()) throw IllegalStateException("PDF file missing on disk")
                LoadedScoreContent.PdfReference(file, entity)
            }
            ScoreFormat.IMAGE_REFERENCE.name -> {
                val file = File(entity.storagePath)
                if (!file.exists()) throw IllegalStateException("Image file missing on disk")
                LoadedScoreContent.ImageReference(file, entity)
            }
            ScoreFormat.MIDI.name -> {
                val bytes = readEntityBytes(entity)
                val doc = MidiCodec.parseBytes(bytes, entity.title + ".mid", scoreId = entity.id).copy(
                    title = entity.title,
                    composer = entity.composer,
                    genre = entity.genre,
                    difficulty = entity.difficulty
                )
                LoadedScoreContent.Notation(doc, entity)
            }
            else -> {
                val bytes = readEntityBytes(entity)
                val doc = MusicXmlParser.parseBytes(
                    bytes = bytes,
                    fileName = entity.storagePath.substringAfterLast('/'),
                    scoreId = entity.id,
                    genre = entity.genre,
                    difficulty = entity.difficulty
                ).copy(
                    title = entity.title,
                    composer = entity.composer
                )
                LoadedScoreContent.Notation(doc, entity)
            }
        }
    }

    private fun readEntityBytes(entity: ScoreEntity): ByteArray {
        return if (entity.storageType == "ASSET") {
            context.assets.open(entity.storagePath).use { it.readBytes() }
        } else {
            File(entity.storagePath).readBytes()
        }
    }

    suspend fun saveEditedScore(doc: ScoreDocument): ScoreEntity = withContext(Dispatchers.IO) {
        val existing = dao.getScoreById(doc.id)
        val xmlString = MusicXmlSerializer.serialize(doc)
        val outFile = if (existing?.storageType == "FILE" && existing.sourceFormat == ScoreFormat.MUSIC_XML.name) {
            File(existing.storagePath)
        } else {
            File(libraryDir, "${doc.id}.musicxml")
        }
        outFile.writeText(xmlString, Charsets.UTF_8)

        val updated = ScoreEntity(
            id = doc.id,
            title = doc.title,
            composer = doc.composer,
            genre = doc.genre,
            difficulty = doc.difficulty,
            keyLabel = doc.keySignature.displayName,
            timeLabel = doc.timeSignature.displayName,
            tempoBpm = doc.tempoBpm,
            measureCount = doc.measures.size,
            sourceFormat = ScoreFormat.MUSIC_XML.name,
            storageType = "FILE",
            storagePath = outFile.absolutePath,
            isFavorite = existing?.isFavorite ?: false,
            isPersonal = true,
            isPublicDomain = existing?.isPublicDomain ?: false,
            lastOpenedAt = System.currentTimeMillis(),
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        dao.upsertScore(updated)
        updated
    }

    suspend fun saveConvertedScoreForEntity(sourceEntityId: String, doc: ScoreDocument): ScoreEntity = withContext(Dispatchers.IO) {
        val existing = dao.getScoreById(sourceEntityId)
        val alignedDoc = doc.copy(id = sourceEntityId)
        val xmlString = MusicXmlSerializer.serialize(alignedDoc)
        val outFile = File(libraryDir, "$sourceEntityId.musicxml")
        outFile.writeText(xmlString, Charsets.UTF_8)

        if (existing != null && existing.storageType == "FILE" && existing.storagePath != outFile.absolutePath) {
            val origFile = File(existing.storagePath)
            val isPdf = existing.sourceFormat == ScoreFormat.PDF_REFERENCE.name
            val isImage = existing.sourceFormat == ScoreFormat.IMAGE_REFERENCE.name
            if ((isPdf || isImage) && origFile.exists() && origFile.length() > 0L) {
                val ext = origFile.extension.lowercase().ifBlank { if (isPdf) "pdf" else "png" }
                val preserved = File(omrSourcesDir, "${sourceEntityId}_source.$ext")
                val copied = runCatching {
                    origFile.copyTo(preserved, overwrite = true)
                    File(omrSourcesDir, "$sourceEntityId.ref").writeText(
                        "${if (isPdf) "pdf" else "img"}|${preserved.absolutePath}",
                        Charsets.UTF_8
                    )
                    true
                }.getOrDefault(false)
                if (copied && origFile.absolutePath != preserved.absolutePath) {
                    runCatching { origFile.delete() }
                }
            } else {
                runCatching { origFile.delete() }
            }
        }

        val updated = ScoreEntity(
            id = sourceEntityId,
            title = alignedDoc.title,
            composer = alignedDoc.composer,
            genre = existing?.genre?.takeIf { it.isNotBlank() && it != "Personal" } ?: alignedDoc.genre,
            difficulty = "AI Sheet",
            keyLabel = alignedDoc.keySignature.displayName,
            timeLabel = alignedDoc.timeSignature.displayName,
            tempoBpm = alignedDoc.tempoBpm,
            measureCount = alignedDoc.measures.size,
            sourceFormat = ScoreFormat.MUSIC_XML.name,
            storageType = "FILE",
            storagePath = outFile.absolutePath,
            isFavorite = existing?.isFavorite ?: false,
            isPersonal = true,
            isPublicDomain = existing?.isPublicDomain ?: false,
            lastOpenedAt = System.currentTimeMillis(),
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        dao.upsertScore(updated)
        updated
    }

    suspend fun createBlankScore(title: String = "Untitled Composition"): ScoreEntity = withContext(Dispatchers.IO) {
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val blankMeasures = (1..4).map { num ->
            ScoreMeasure(
                number = num,
                notes = listOf(
                    ScoreNote(
                        id = "${id}_m${num}_r_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.RIGHT,
                        staff = 1,
                        voice = 1,
                        startBeatInMeasure = 0.0,
                        durationBeats = 4.0,
                        noteType = NoteType.WHOLE
                    ),
                    ScoreNote(
                        id = "${id}_m${num}_l_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.LEFT,
                        staff = 2,
                        voice = 2,
                        startBeatInMeasure = 0.0,
                        durationBeats = 4.0,
                        noteType = NoteType.WHOLE
                    )
                )
            )
        }
        val doc = ScoreDocument(
            id = id,
            title = title,
            composer = "Personal Studio",
            genre = "Piano Arrangements",
            difficulty = "Custom",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 100,
            measures = blankMeasures,
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true
        )
        saveEditedScore(doc)
    }

    suspend fun importDocumentFromUri(uri: Uri): ScoreEntity = withContext(Dispatchers.IO) {
        val fileName = resolveFileName(uri) ?: "imported_score"
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val maxBytes = 48 * 1024 * 1024
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("File exceeds maximum 48 MB import size.")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        } ?: throw IllegalStateException("Unable to read selected file")
        importBytes(bytes = bytes, fileName = fileName, mime = mime)
    }

    suspend fun importDownloadedBytes(
        bytes: ByteArray,
        fileName: String,
        customTitle: String? = null,
        customComposer: String? = null,
        customGenre: String? = null
    ): ScoreEntity = withContext(Dispatchers.IO) {
        if (bytes.size > 48 * 1024 * 1024) {
            throw IllegalArgumentException("Downloaded file exceeds maximum 48 MB import size.")
        }
        importBytes(
            bytes = bytes,
            fileName = fileName,
            mime = "",
            customTitle = customTitle,
            customComposer = customComposer,
            customGenre = customGenre
        )
    }

    suspend fun exportScoreToPdfBytes(doc: ScoreDocument): ByteArray = withContext(Dispatchers.IO) {
        ScorePdfExporter.exportToPdfBytes(doc, context)
    }

    private suspend fun importBytes(
        bytes: ByteArray,
        fileName: String,
        mime: String,
        customTitle: String? = null,
        customComposer: String? = null,
        customGenre: String? = null
    ): ScoreEntity {
        if (bytes.isEmpty()) throw IllegalArgumentException("Selected file is empty")
        if (bytes.size > 48 * 1024 * 1024) throw IllegalArgumentException("File exceeds 48 MB limit")

        val ext = fileName.substringAfterLast('.', "").lowercase()
        val id = "imp_${UUID.randomUUID().toString().take(8)}"

        val hasPdfMagic = isPdfBytes(bytes)
        val hasMidiMagic = isMidiBytes(bytes)
        val hasXmlMagic = isMusicXmlBytes(bytes, ext)
        val hasImageMagic = isValidImageBytes(bytes)

        val isPdf = hasPdfMagic || (ext == "pdf" || mime.contains("pdf"))
        val isMidi = !hasPdfMagic && (hasMidiMagic || ext in listOf("mid", "midi") || mime.contains("midi"))
        val isXml = !hasPdfMagic && !hasMidiMagic && (hasXmlMagic || ext in listOf("xml", "musicxml", "mxl") || mime.contains("xml") || mime.contains("musicxml"))
        val isImage = !hasPdfMagic && !hasMidiMagic && !hasXmlMagic && (hasImageMagic || ext in listOf("png", "jpg", "jpeg", "webp") || mime.startsWith("image/"))

        return when {
            isPdf -> {
                if (!hasPdfMagic) {
                    throw IllegalArgumentException(
                        "Tệp PDF không hợp lệ hoặc link tải về trang web lỗi thay vì file PDF."
                    )
                }
                val dest = File(libraryDir, "$id.pdf")
                dest.writeBytes(bytes)
                val pages = try {
                    countPdfPagesStrict(dest)
                } catch (e: Exception) {
                    runCatching { dest.delete() }
                    throw IllegalArgumentException(
                        "Không thể đọc tệp PDF (tệp bị hỏng hoặc có mật khẩu bảo vệ): ${e.message ?: "Lỗi định dạng"}"
                    )
                }
                val resolvedTitle = customTitle?.takeIf { it.isNotBlank() }
                    ?: fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifBlank { "PDF Sheet" }
                val entity = ScoreEntity(
                    id = id,
                    title = resolvedTitle,
                    composer = customComposer?.takeIf { it.isNotBlank() } ?: "PDF Sheet Music",
                    genre = customGenre?.takeIf { it.isNotBlank() } ?: "Personal",
                    difficulty = "Reference",
                    keyLabel = "${pages}p PDF",
                    timeLabel = "PDF",
                    tempoBpm = 100,
                    measureCount = pages,
                    sourceFormat = ScoreFormat.PDF_REFERENCE.name,
                    storageType = "FILE",
                    storagePath = dest.absolutePath,
                    isPersonal = true,
                    isPublicDomain = false,
                    lastOpenedAt = System.currentTimeMillis()
                )
                dao.upsertScore(entity)
                entity
            }
            isImage -> {
                if (!hasImageMagic) {
                    throw IllegalArgumentException("Tệp ảnh bản nhạc không hợp lệ hoặc bị hỏng.")
                }
                val safeExt = if (ext in listOf("png", "jpg", "jpeg", "webp")) ext else "png"
                val dest = File(libraryDir, "$id.$safeExt")
                dest.writeBytes(bytes)
                val resolvedTitle = customTitle?.takeIf { it.isNotBlank() }
                    ?: fileName.substringBeforeLast('.').ifBlank { "Sheet Image" }
                val entity = ScoreEntity(
                    id = id,
                    title = resolvedTitle,
                    composer = customComposer?.takeIf { it.isNotBlank() } ?: "Image Sheet",
                    genre = customGenre?.takeIf { it.isNotBlank() } ?: "Personal",
                    difficulty = "Reference",
                    keyLabel = safeExt.uppercase(),
                    timeLabel = "IMG",
                    tempoBpm = 100,
                    measureCount = 1,
                    sourceFormat = ScoreFormat.IMAGE_REFERENCE.name,
                    storageType = "FILE",
                    storagePath = dest.absolutePath,
                    isPersonal = true,
                    isPublicDomain = false,
                    lastOpenedAt = System.currentTimeMillis()
                )
                dao.upsertScore(entity)
                entity
            }
            isMidi -> {
                val parsed = MidiCodec.parseBytes(bytes, fileName, scoreId = id)
                val dest = File(libraryDir, "$id.mid")
                dest.writeBytes(bytes)
                val entity = ScoreEntity(
                    id = id,
                    title = customTitle?.takeIf { it.isNotBlank() } ?: parsed.title,
                    composer = customComposer?.takeIf { it.isNotBlank() } ?: parsed.composer,
                    genre = customGenre?.takeIf { it.isNotBlank() } ?: "Piano Arrangements",
                    difficulty = "Custom",
                    keyLabel = parsed.keySignature.displayName,
                    timeLabel = parsed.timeSignature.displayName,
                    tempoBpm = parsed.tempoBpm,
                    measureCount = parsed.measures.size,
                    sourceFormat = ScoreFormat.MIDI.name,
                    storageType = "FILE",
                    storagePath = dest.absolutePath,
                    isPersonal = true,
                    isPublicDomain = false,
                    lastOpenedAt = System.currentTimeMillis()
                )
                dao.upsertScore(entity)
                entity
            }
            isXml -> {
                val parsed = MusicXmlParser.parseBytes(
                    bytes,
                    fileName,
                    scoreId = id,
                    genre = customGenre?.takeIf { it.isNotBlank() } ?: "Piano Arrangements"
                )
                val finalDoc = parsed.copy(
                    title = customTitle?.takeIf { it.isNotBlank() } ?: parsed.title,
                    composer = customComposer?.takeIf { it.isNotBlank() } ?: parsed.composer
                )
                val dest = File(libraryDir, "$id.musicxml")
                dest.writeText(MusicXmlSerializer.serialize(finalDoc), Charsets.UTF_8)
                val entity = ScoreEntity(
                    id = id,
                    title = finalDoc.title,
                    composer = finalDoc.composer,
                    genre = finalDoc.genre,
                    difficulty = finalDoc.difficulty,
                    keyLabel = finalDoc.keySignature.displayName,
                    timeLabel = finalDoc.timeSignature.displayName,
                    tempoBpm = finalDoc.tempoBpm,
                    measureCount = finalDoc.measures.size,
                    sourceFormat = ScoreFormat.MUSIC_XML.name,
                    storageType = "FILE",
                    storagePath = dest.absolutePath,
                    isPersonal = true,
                    isPublicDomain = false,
                    lastOpenedAt = System.currentTimeMillis()
                )
                dao.upsertScore(entity)
                entity
            }
            else -> throw IllegalArgumentException(
                "Định dạng '$ext' không được hỗ trợ. Hãy chọn MusicXML (.xml, .musicxml, .mxl), MIDI (.mid, .midi), PDF, PNG hoặc JPG."
            )
        }
    }

    private fun countPdfPagesStrict(file: File): Int {
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { pdf ->
                val count = pdf.pageCount
                require(count > 0) { "PDF has 0 pages" }
                count
            }
        }
    }

    private fun isMusicXmlBytes(bytes: ByteArray, ext: String): Boolean {
        if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return ext == "mxl" || bytes.size > 30
        }
        val head = bytes.copyOfRange(0, bytes.size.coerceAtMost(1024))
            .toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return head.startsWith("<score-partwise", ignoreCase = true) ||
            head.startsWith("<score-timewise", ignoreCase = true) ||
            (head.startsWith("<?xml", ignoreCase = true) && !head.contains("<html", ignoreCase = true))
    }

    private fun isValidImageBytes(bytes: ByteArray): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun resolveFileName(uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun isPdfBytes(bytes: ByteArray): Boolean {
        val limit = (bytes.size - 5).coerceAtMost(1024)
        if (limit < 0) return false
        for (i in 0..limit) {
            if (bytes[i] == '%'.code.toByte() &&
                bytes[i + 1] == 'P'.code.toByte() &&
                bytes[i + 2] == 'D'.code.toByte() &&
                bytes[i + 3] == 'F'.code.toByte() &&
                bytes[i + 4] == '-'.code.toByte()
            ) {
                return true
            }
        }
        return false
    }

    private fun isMidiBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val isMThd = bytes[0] == 'M'.code.toByte() &&
            bytes[1] == 'T'.code.toByte() &&
            bytes[2] == 'h'.code.toByte() &&
            bytes[3] == 'd'.code.toByte()
        if (isMThd) return true
        val isRiff = bytes.size >= 16 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        if (!isRiff) return false
        val head = bytes.copyOfRange(0, bytes.size.coerceAtMost(256)).toString(Charsets.US_ASCII)
        return head.contains("RMID") || head.contains("MThd")
    }
}
