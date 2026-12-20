package com.nob.flymacro.standalone.flight

import com.nob.flymacro.core.inspection.Shot

/**
 * Finds the photos in what one camera reports: first that it is taking a photo, and a moment later each file it saved.
 *
 * One photo can save several files, such as wide, zoom and thermal. And DJI also reports the last file from before, when
 * the screen opens or the drone connects.
 */
class PhotoCounter {
    private var started: Shot? = null
    private var lastFile: Any? = null
    private var lastPhotoMs = 0L

    /** The camera begins a photo now. */
    fun onStarted(now: Shot) {
        started = now
    }

    /**
     * The camera saved a file. Returns the photo if it is a new one, where the drone was when it began.
     *
     * @param file anything that is equal only for the same file
     * @param isPhoto false for videos and the like
     */
    fun onSaved(file: Any, isPhoto: Boolean, now: Shot): Shot? {
        val before = lastFile
        lastFile = file
        if (file == before || !isPhoto) return null

        val begun = started?.takeIf { now.timeMs - it.timeMs < LONGEST_PHOTO_MS }
        started = null
        if (begun == null) {
            val isFromBefore = before == null
            val isSamePhoto = now.timeMs - lastPhotoMs < SAME_PHOTO_MS
            if (isFromBefore || isSamePhoto) return null
        }
        lastPhotoMs = now.timeMs
        return begun?.copy(fileNumber = now.fileNumber) ?: now
    }

    private companion object {
        const val LONGEST_PHOTO_MS = 10_000L
        const val SAME_PHOTO_MS = 1500L
    }
}
