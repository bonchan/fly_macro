package com.nob.flymacro.core.inspection

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.lines.PowerLine
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Keeps the inspections on the controller, each in a text file.
 *
 * A file only grows: every photo adds a record at the end. So if the app or the controller dies, at most the photo being
 * written is lost. A record is one row with tabs between its fields, and it ends with [END] to tell whether it is whole.
 */
class InspectionFolder(private val folder: File) {

    /** The newest first. */
    fun load(): List<Inspection> = folder.listFiles().orEmpty()
        .filter { it.name.endsWith(EXTENSION) }
        .mapNotNull(::read)
        .sortedByDescending { it.createdMs }

    /**
     * @param waiting photos to start with, if they are close to the lines
     * @throws IOException if there is no room
     */
    fun create(
        name: String,
        lines: List<PowerLine>,
        coverage: Coverage,
        isDemo: Boolean,
        nowMs: Long,
        waiting: List<WaitingPhoto> = emptyList(),
    ): Inspection {
        folder.mkdirs()
        val id = generateSequence(nowMs) { it + 1 }.first { !fileOf("$it").exists() }.toString()
        val cleanName = name.trim().take(MAX_NAME).ifEmpty { "Inspection" }
        val empty = Inspection(id, cleanName, nowMs, isDemo, coverage, lines)
        val inspection = waiting.fold(empty) { inspection, (shot, selectedLineId) ->
            val photo = inspection.photoOf(shot, selectedLineId)
            if (photo.lineId == null) inspection else inspection.copy(photos = inspection.photos + photo)
        }
        val text = FORMAT + recordOf(inspection) + lines.joinToString("") { recordOf(it) } +
            inspection.photos.joinToString("") { recordOf(it) }
        val unfinished = File(folder, "$id.part")
        try {
            write(unfinished, text)
            if (!unfinished.renameTo(fileOf(id))) throw IOException("Could not keep $id")
        } finally {
            unfinished.delete()
        }
        return inspection
    }

    /** @throws IOException if there is no room */
    fun addPhoto(inspection: Inspection, photo: Photo): Inspection {
        write(fileOf(inspection.id), recordOf(photo))
        return inspection.copy(photos = inspection.photos + photo)
    }

    /** Saves another name or [Inspection.coverage]. @throws IOException if there is no room */
    fun update(changed: Inspection): Inspection {
        write(fileOf(changed.id), recordOf(changed))
        return changed
    }

    fun delete(inspection: Inspection) {
        fileOf(inspection.id).delete()
    }

    private fun fileOf(id: String) = File(folder, id + EXTENSION)

    /** Adds [text] at the end, and waits until it is really on the disk. */
    private fun write(file: File, text: String) {
        FileOutputStream(file, true).use {
            it.write(text.encodeToByteArray())
            it.fd.sync()
        }
    }

    //region The records

    private fun recordOf(inspection: Inspection) =
        inspection.run { record(INSPECTION, name, createdMs, isDemo, coverage.photoM, coverage.spanM) }

    private fun recordOf(line: PowerLine) = record(
        LINE, line.id, line.name, line.folder, line.hasHeights,
        line.points.joinToString(" ") { "${it.latitude},${it.longitude},${it.heightM}" },
    )

    private fun recordOf(photo: Photo) = photo.shot.run {
        record(
            PHOTO, timeMs, position.latitude, position.longitude, position.heightM, cameraDeg, tiltDeg, fileNumber,
            photo.lineId, photo.alongM,
        )
    }

    /** Starts with the new row, so it is also right after a record that was cut short. */
    private fun record(vararg fields: Any?) = fields.joinToString("\t", "\n", "\t$END") { escape(it?.toString().orEmpty()) }

    /** Null if it is not an inspection. */
    private fun read(file: File): Inspection? {
        val rows = try {
            file.readText().split('\n')
        } catch (_: IOException) {
            return null
        }
        if (rows.first() != FORMAT) return null

        var about: List<String>? = null
        val lines = mutableListOf<PowerLine>()
        val photos = mutableListOf<Photo>()
        for (row in rows.drop(1)) {
            val fields = row.split('\t')
            if (fields.last() != END) continue
            val values = fields.drop(1).dropLast(1).map(::unescape)
            try {
                when (fields.first()) {
                    INSPECTION -> about = values
                    LINE -> lines += lineOf(values)
                    PHOTO -> photos += photoOf(values)
                }
            } catch (_: RuntimeException) {
                // A damaged record must not hide the rest.
            }
        }
        val (name, createdMs, isDemo, photoM) = about ?: return null
        // The first inspections did not have it.
        val spanM = about.getOrNull(4)?.toDoubleOrNull() ?: Coverage.usual(isDemo.toBoolean()).spanM
        return Inspection(
            id = file.name.removeSuffix(EXTENSION),
            name, createdMs.toLong(), isDemo.toBoolean(), Coverage(photoM.toDouble(), spanM), lines, photos,
        )
    }

    private fun lineOf(values: List<String>): PowerLine {
        val (id, name, folder, hasHeights, points) = values
        return PowerLine(
            id, name, folder.ifEmpty { null },
            points.split(' ').map { point ->
                val (latitude, longitude, heightM) = point.split(',').map { it.toDouble() }
                GeoPoint(latitude, longitude, heightM)
            },
            hasHeights.toBoolean(),
        )
    }

    private fun photoOf(values: List<String>) = Photo(
        Shot(
            timeMs = values[0].toLong(),
            position = GeoPoint(values[1].toDouble(), values[2].toDouble(), values[3].toDouble()),
            cameraDeg = values[4].toDoubleOrNull(),
            tiltDeg = values[5].toDoubleOrNull(),
            fileNumber = values[6].toIntOrNull(),
        ),
        lineId = values[7].ifEmpty { null },
        alongM = values[8].toDoubleOrNull(),
    )

    private fun escape(text: String) =
        text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(text: String) = ESCAPED.replace(text) {
        when (val letter = it.groupValues[1]) {
            "t" -> "\t"
            "n" -> "\n"
            "r" -> "\r"
            else -> letter
        }
    }

    //endregion

    private companion object {
        const val EXTENSION = ".inspection"
        const val MAX_NAME = 60

        /** The first row. Change the number if an older app could not read the file. */
        const val FORMAT = "FlyMacro inspection 1"
        const val INSPECTION = "inspection"
        const val LINE = "line"
        const val PHOTO = "photo"
        const val END = ";"
        val ESCAPED = Regex("\\\\(.)")
    }
}
