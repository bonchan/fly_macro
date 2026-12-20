package com.nob.flymacro.core.inspection

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import kotlin.math.abs

/**
 * Some lines to inspect, and the photos taken so far. It has its own copy of the lines, so what is done stays right when
 * the pilot changes or deletes the KML file.
 *
 * @property isDemo made in demo mode: it only gets demo photos, and a real one only gets real photos
 */
data class Inspection(
    val id: String,
    val name: String,
    val createdMs: Long,
    val isDemo: Boolean,
    val coverage: Coverage,
    val lines: List<PowerLine>,
    val photos: List<Photo> = emptyList(),
) {
    val progress: List<LineProgress> by lazy {
        val photosOf = photos.groupBy { it.lineId }
        val placesOf = lines.associate { line -> line.id to photosOf[line.id].orEmpty().mapNotNull { it.alongM }.toMutableList() }
        // The tower where a line leaves another one is of both, and one photo is enough for it.
        for (line in lines) for (photo in photosOf[line.id].orEmpty()) {
            for (shared in sharedTowers[line.id].orEmpty()) {
                if (photo.alongM != null && abs(photo.alongM - shared.alongM) <= NEAR_TOWER_M) {
                    placesOf.getValue(shared.otherId) += shared.otherAlongM
                }
            }
        }
        lines.map { LineProgress(it, photosOf[it.id].orEmpty(), placesOf.getValue(it.id), coverage) }
    }

    /** Of each line with photos, where other lines start or end next to it, and where it starts or ends next to them. */
    private val sharedTowers: Map<String, List<SharedTower>> by lazy {
        val inspected = photos.mapNotNull { it.lineId }.toSet()
        lines.filter { it.id in inspected }.associate { line ->
            line.id to lines.filter { it !== line }.flatMap { other ->
                line.endsNextTo(other).map { (alongM, otherAlongM) -> SharedTower(alongM, other.id, otherAlongM) } +
                    other.endsNextTo(line).map { (otherAlongM, alongM) -> SharedTower(alongM, other.id, otherAlongM) }
            }
        }
    }

    private class SharedTower(val alongM: Double, val otherId: String, val otherAlongM: Double)

    /** The metres along this line and along the [other] one. */
    private fun PowerLine.endsNextTo(other: PowerLine): List<Pair<Double, Double>> =
        listOf(points.first() to 0.0, points.last() to lengthM).mapNotNull { (end, alongM) ->
            val place = other.placeNear(end.latitude, end.longitude)
            if (place.distanceM <= NEAR_TOWER_M) alongM to place.alongM else null
        }

    val lengthM: Double by lazy { lines.sumOf { it.lengthM } }
    val doneM: Double by lazy { progress.sumOf { it.doneM } }
    val percent: Int get() = percentOf(doneM, lengthM)

    /**
     * Says which line a photo is of: the closest one, because the pilot may forget to select another. Only between lines
     * that are about as close it is the selected one, or that of the photo before. Otherwise the photos would jump between
     * two parallel lines each time the drone crosses them.
     */
    fun photoOf(shot: Shot, selectedLineId: String?): Photo {
        val places = lines.map { it.id to it.placeNear(shot.position.latitude, shot.position.longitude) }
            .filter { (_, place) -> place.distanceM <= LineMap.PHOTO_WITHIN_M }
        val closest = places.minByOrNull { (_, place) -> place.distanceM } ?: return Photo(shot, lineId = null, alongM = null)
        val asClose = places.filter { (_, place) -> place.distanceM - closest.second.distanceM <= AS_CLOSE_M }.toMap()
        val lineId = listOf(selectedLineId, photos.lastOrNull()?.lineId).find { it in asClose } ?: closest.first
        val place = asClose.getValue(lineId)
        return Photo(shot, lineId, place.alongM)
    }

    companion object {
        /** Less than this apart, neither the drone nor the KML files are exact enough to tell two lines apart. */
        private const val AS_CLOSE_M = 15.0

        /** Rounded down, so 100 means that nothing is missing. */
        internal fun percentOf(doneM: Double, lengthM: Double): Int =
            if (lengthM <= 0) 0 else (100 * doneM / lengthM + 1e-6).toInt()
    }
}

/** How far from a tower the drone may be, along the line, when it takes the photo of the tower. */
private const val NEAR_TOWER_M = 30.0

/** Photos closer than this are of the same tower. Those from both sides of it are often 30 m apart. */
private const val SAME_TOWER_M = 45.0

/**
 * How much of a line the photos inspect.
 *
 * The files rarely say where the towers are, so photos close together are taken as a tower. The line between two
 * of them is done if there is no room for another tower: in whatever order they were taken, also on different days. A longer jump is not,
 * until more photos fill it. So a new photo never makes less of the line done.
 *
 * @property photoM what one photo inspects, half to each side of the drone
 * @property spanM the longest distance between two towers, or 0 to count only [photoM]
 */
data class Coverage(val photoM: Double, val spanM: Double) {
    companion object {
        val PHOTO_M = 1.0..1000.0
        val SPAN_M = 0.0..5000.0

        /** The towers of demo mode are farther apart. With a real line, better too little: the pilot sees what is missing. */
        fun usual(isDemo: Boolean) = Coverage(photoM = 20.0, spanM = if (isDemo) 400.0 else 200.0)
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

/**
 * How much of one line is inspected.
 *
 * @param placesM along the line: of its photos, and of towers that it shares with a line that has the photo
 */
class LineProgress(val line: PowerLine, val photos: List<Photo>, placesM: List<Double>, coverage: Coverage) {
    /** In the order of the line, and never overlapping. */
    val done: List<Stretch>
    val pending: List<Stretch>

    /** How many have photos. Photos close together are of one tower, because the pilot takes several from both sides. */
    val towers: Int

    init {
        val lengthM = line.lengthM
        // The photos of two towers can be a bit farther apart than the towers, and a line has a tower at each end.
        val joinM = if (coverage.spanM > 0) coverage.spanM + NEAR_TOWER_M else 0.0
        val endM = if (coverage.spanM > 0) NEAR_TOWER_M else 0.0
        val found = mutableListOf<Stretch>()
        var beforeM = Double.NEGATIVE_INFINITY
        var towers = 0
        for (alongM in placesM.sorted()) {
            val from = (alongM - coverage.photoM / 2).let { if (it < TINY_M || alongM <= endM) 0.0 else it }
            val to = (alongM + coverage.photoM / 2).let { if (it > lengthM - TINY_M || alongM >= lengthM - endM) lengthM else it }
            val last = found.lastOrNull()
            if (last != null && (from - last.toM < TINY_M || alongM - beforeM <= joinM)) {
                found[found.lastIndex] = Stretch(last.fromM, maxOf(last.toM, to))
            } else {
                found += Stretch(from, to)
            }
            if (alongM - beforeM > SAME_TOWER_M) towers++
            beforeM = alongM
        }
        this.towers = towers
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

    /** For a new one: like the last one, because the pilot's lines are usually alike. */
    fun nextCoverage(isDemo: Boolean): Coverage = all.find { it.isDemo == isDemo }?.coverage ?: Coverage.usual(isDemo)

    fun with(changed: Inspection) = copy(all = all.map { if (it.id == changed.id) changed else it })
}
