package com.nob.flymacro.core.inspection

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine

/**
 * Some lines to inspect, and the photos taken so far. It has its own copy of the lines, so what is done stays right when
 * the pilot changes or deletes the KML file.
 *
 * @property isDemo made in demo mode: it only gets demo photos, and a real one only gets real photos
 * @property photoCoversM how much of a line one photo inspects, half to each side of the drone
 */
data class Inspection(
    val id: String,
    val name: String,
    val createdMs: Long,
    val isDemo: Boolean,
    val photoCoversM: Double,
    val lines: List<PowerLine>,
    val photos: List<Photo> = emptyList(),
) {
    val progress: List<LineProgress> by lazy {
        val photosOf = photos.groupBy { it.lineId }
        lines.map { LineProgress(it, photosOf[it.id].orEmpty(), photoCoversM) }
    }
    val lengthM: Double by lazy { lines.sumOf { it.lengthM } }
    val doneM: Double by lazy { progress.sumOf { it.doneM } }
    val percent: Int get() = percentOf(doneM, lengthM)

    /** Says which line a photo is of: the selected one if the drone is close to it, or else the closest one. */
    fun photoOf(shot: Shot, selectedLineId: String?): Photo {
        val places = lines.map { it.id to it.placeNear(shot.position.latitude, shot.position.longitude) }
            .filter { (_, place) -> place.distanceM <= LineMap.PHOTO_WITHIN_M }
        val (lineId, place) = places.find { (id, _) -> id == selectedLineId }
            ?: places.minByOrNull { (_, place) -> place.distanceM }
            ?: return Photo(shot, lineId = null, alongM = null)
        return Photo(shot, lineId, place.alongM)
    }

    companion object {
        const val USUAL_PHOTO_COVERS_M = 20.0
        val PHOTO_COVERS_M = 1.0..1000.0

        /** Rounded down, so 100 means that nothing is missing. */
        internal fun percentOf(doneM: Double, lengthM: Double): Int =
            if (lengthM <= 0) 0 else (100 * doneM / lengthM + 1e-6).toInt()
    }
}

/**
 * A photo, when the drone took it.
 *
 * @property cameraDeg where the camera looked: 0 is north, 90 is east
 * @property tiltDeg 0 is level, -90 is straight down
 * @property fileNumber of the file on the drone's card
 */
data class Shot(
    val timeMs: Long,
    val position: GeoPoint,
    val cameraDeg: Double? = null,
    val tiltDeg: Double? = null,
    val fileNumber: Int? = null,
)

/**
 * A photo of an inspection.
 *
 * @property lineId null if the drone was too far from every line, and then the photo inspects nothing
 * @property alongM the place on the line closest to the drone, from its first point
 */
data class Photo(val shot: Shot, val lineId: String?, val alongM: Double?)

/** A piece of a line, in metres from its first point. */
data class Stretch(val fromM: Double, val toM: Double) {
    val lengthM get() = toM - fromM
}

/** How much of one line is inspected. */
class LineProgress(val line: PowerLine, val photos: List<Photo>, photoCoversM: Double) {
    /** In the order of the line, and never overlapping. */
    val done: List<Stretch>
    val pending: List<Stretch>

    init {
        val lengthM = line.lengthM
        val found = mutableListOf<Stretch>()
        for (alongM in photos.mapNotNull { it.alongM }.sorted()) {
            val from = (alongM - photoCoversM / 2).let { if (it < TINY_M) 0.0 else it }
            val to = (alongM + photoCoversM / 2).let { if (it > lengthM - TINY_M) lengthM else it }
            val last = found.lastOrNull()
            if (last != null && from - last.toM < TINY_M) {
                found[found.lastIndex] = Stretch(last.fromM, maxOf(last.toM, to))
            } else {
                found += Stretch(from, to)
            }
        }
        done = found
        val edges = listOf(0.0) + found.flatMap { listOf(it.fromM, it.toM) } + lengthM
        pending = edges.chunked(2) { (from, to) -> Stretch(from, to) }.filter { it.lengthM > 0 }
    }

    val doneM = done.sumOf { it.lengthM }
    val percent get() = Inspection.percentOf(doneM, line.lengthM)

    private companion object {
        /** Nobody goes back for less than this. */
        const val TINY_M = 1.0
    }
}

/**
 * A photo taken when no inspection could get it. A new inspection can start with these.
 *
 * @property selectedLineId the line that the pilot had selected then
 */
data class WaitingPhoto(val shot: Shot, val selectedLineId: String?, val isDemo: Boolean)

/**
 * Every inspection, the newest first.
 *
 * @property currentId the one that gets the photos, if any
 * @property waiting the photos of no inspection. They are not saved: closing the app forgets them.
 */
data class Inspections(
    val all: List<Inspection> = emptyList(),
    val currentId: String? = null,
    val waiting: List<WaitingPhoto> = emptyList(),
) {
    val current: Inspection? = all.find { it.id == currentId }

    fun with(changed: Inspection) = copy(all = all.map { if (it.id == changed.id) changed else it })
}
