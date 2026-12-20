package com.nob.flymacro.core.lines

import java.io.File
import java.io.IOException
import java.io.InputStream

/** Keeps the pilot's KML and KMZ files in a folder of the controller. */
class LineFolder(private val folder: File) {

    /** Slow with big files. One that cannot be read is in the list too, to be deleted. */
    fun load(): List<LineFile> {
        // Left behind if the app closed during an upload.
        folder.listFiles().orEmpty().filter { it.name.endsWith(ARRIVING) }.forEach { it.delete() }
        return files().map { file ->
            try {
                file.inputStream().use { KmlReader.read(file.name, it) }
            } catch (e: UnreadableFile) {
                LineFile(file.name, emptyList(), emptyList(), problem = e.message)
            }
        }
    }

    /**
     * Keeps a file, and replaces the one with the same name. Nothing changes if it fails.
     *
     * @throws UnreadableFile if it is no use
     * @throws IOException if it did not arrive, or there is no room
     */
    fun save(name: String, content: InputStream): LineFile {
        val cleanName = clean(name) ?: throw UnreadableFile("Only KML and KMZ files work")
        folder.mkdirs()
        val arriving = File.createTempFile("file", ARRIVING, folder)
        try {
            arriving.outputStream().use { content.copyTo(it) }
            val file = arriving.inputStream().use { KmlReader.read(cleanName, it) }
            if (file.lines.isEmpty() && file.towers.isEmpty()) throw UnreadableFile("It has no lines or towers")
            val kept = File(folder, cleanName)
            // Windows, where the tests run, does not replace a file by itself.
            if (!arriving.renameTo(kept) && !(kept.delete() && arriving.renameTo(kept))) {
                throw IOException("Could not keep $cleanName")
            }
            return file
        } finally {
            arriving.delete()
        }
    }

    fun delete(name: String) {
        find(name)?.delete()
    }

    /** Looks in the list, so a name such as "../secret" finds nothing. */
    fun find(name: String): File? = files().find { it.name == name }

    private fun files(): List<File> =
        folder.listFiles().orEmpty().filter { clean(it.name) == it.name }.sortedBy { it.name.lowercase() }

    /** A safe name, or null if it is not a KML or KMZ. */
    private fun clean(name: String): String? {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val extension = base.substringAfterLast('.', "").lowercase()
        if (extension != "kml" && extension != "kmz") return null
        val stem = base.dropLast(4).replace(NOT_ALLOWED, "_").trim().trimStart('.').take(MAX_NAME)
        return "${stem.ifEmpty { return null }}.$extension"
    }

    private companion object {
        const val ARRIVING = ".part"
        val NOT_ALLOWED = Regex("[\\p{Cntrl}:*?\"<>|]")

        /** Android allows 255 bytes, and a letter can take up to four. */
        const val MAX_NAME = 60
    }
}
