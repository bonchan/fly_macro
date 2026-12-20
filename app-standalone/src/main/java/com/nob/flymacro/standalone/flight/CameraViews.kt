package com.nob.flymacro.standalone.flight

/** The places a drone can have a camera. The last two are for flying: they have no lenses, zoom or photos. */
enum class Camera(val isForFlying: Boolean = false) {
    MAIN, RIGHT, TOP, PORT_1, PORT_2, PORT_3, PORT_4, FPV(isForFlying = true), VISION_ASSIST(isForFlying = true)
}

enum class Lens { WIDE, ZOOM, THERMAL, NDVI, VISIBLE, POINT_CLOUD }

/** Width divided by height. Photos use the whole sensor, and videos leave out its top and bottom. */
const val PHOTO_SHAPE = 4.0 / 3.0
const val VIDEO_SHAPE = 16.0 / 9.0

/** Something the main video can show: a camera, and which of its lenses. Null keeps the camera's current lens. */
data class CameraView(val camera: Camera, val lens: Lens? = null)

/**
 * What the camera buttons offer: everything the drone announces except what is already on screen.
 * The other lenses come first, so a thermal camera with three lenses shows the other two, like DJI Pilot.
 */
fun otherViews(
    shown: CameraView,
    lenses: List<Lens>,
    cameras: List<Camera>,
): List<CameraView> {
    val otherLenses = lenses.filter { it != shown.lens }.map { CameraView(shown.camera, it) }
    val otherCameras = cameras.filter { it != shown.camera && !it.isForFlying }.map { CameraView(it) }
    return otherLenses + otherCameras
}

/**
 * Keeps every button in the place it had in [previous], and gives the freed place to what is new.
 * So pressing the same button twice goes to a lens and back.
 */
fun List<CameraView>.keepPlaces(previous: List<CameraView>): List<CameraView> {
    val new = filter { it !in previous }.iterator()
    val kept = previous.mapNotNull { old ->
        when {
            old in this -> old
            new.hasNext() -> new.next()
            else -> null
        }
    }
    return kept + new.asSequence()
}

/** Which camera goes in the main video and which in the small one. */
data class VideoSources(val main: Camera?, val small: Camera?) {
    /** Without those that the drone does not have. */
    fun among(available: List<Camera>) = VideoSources(main.takeIf { it in available }, small.takeIf { it in available })
}

/**
 * Keeps what the pilot chose while it is available. Otherwise: payload camera in the main video, FPV in the small one.
 * With a single camera there was nothing to choose, so the next one to appear is placed as at the start.
 */
fun chooseSources(available: List<Camera>, current: VideoSources): VideoSources {
    val payloadFirst = available.sortedBy { it.isForFlying }
    val main = current.main?.takeIf { it in available && current.small != null }
        ?: payloadFirst.firstOrNull { it != current.small }
        ?: payloadFirst.firstOrNull()
    val rest = available - setOfNotNull(main)
    val small = current.small?.takeIf { it in rest }
        ?: rest.find { it == Camera.FPV }
        ?: rest.find { it == Camera.VISION_ASSIST }
        ?: rest.firstOrNull()
    return VideoSources(main, small)
}
