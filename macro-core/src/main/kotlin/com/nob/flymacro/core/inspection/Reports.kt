package com.nob.flymacro.core.inspection

import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.lines.PowerLine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** An Excel file with how much of each line is done, and every photo. Times are those of [zone]. */
fun Inspection.toExcel(zone: TimeZone = TimeZone.getDefault()): ByteArray {
    fun rowOf(progress: LineProgress): List<Any?> {
        val times = progress.photos.map { it.shot.timeMs }
        return listOf(
            progress.line.name, progress.line.folder, progress.line.lengthM.roundToInt(), progress.doneM.roundToInt(),
            Share(progress.percent), progress.towers, progress.photos.size, times.minOrNull()?.let(::Moment), times.maxOrNull()?.let(::Moment),
        )
    }

    val names = lines.associate { it.id to it.name }
    return workbook(
        zone,
        Sheet(
            "Progress",
            listOf("Line", "Folder", "Length (m)", "Inspected (m)", "Done", "Towers with photos", "Photos", "First photo", "Last photo"),
            progress.map(::rowOf) +
                listOf(listOf("Total", null, lengthM.roundToInt(), doneM.roundToInt(), Share(percent), null, photos.size)),
        ),
        Sheet(
            "Photos",
            listOf(
                "Time", "Line", "Metres along the line", "Latitude", "Longitude", "Height over take-off (m)",
                "Camera direction (°)", "Camera tilt (°)", "File number",
            ),
            photos.map { (shot, lineId, alongM) ->
                listOf(
                    Moment(shot.timeMs), names[lineId], alongM?.roundToInt(),
                    Degrees(shot.position.latitude), Degrees(shot.position.longitude), shot.position.heightM.roundToInt(),
                    shot.cameraDeg?.roundToInt(), shot.tiltDeg?.roundToInt(), shot.fileNumber,
                )
            },
        ),
    )
}

/** A map for Google Earth: what is inspected in green, what is missing in red, and the photos. */
fun Inspection.toKml(): String = buildString {
    val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    fun folder(name: String, content: () -> Unit) {
        append("<Folder><name>").append(name).append("</name>\n")
        content()
        append("</Folder>\n")
    }

    fun stretches(line: PowerLine, stretches: List<Stretch>, style: String) {
        for (stretch in stretches) {
            val place = "${stretch.fromM.roundToInt()} m to ${stretch.toM.roundToInt()} m"
            append("<Placemark><name>").append(xml(line.name)).append("</name><description>").append(place)
            append("</description><styleUrl>#").append(style).append("</styleUrl><LineString>")
            append(if (line.hasHeights) "<altitudeMode>absolute</altitudeMode>" else "<tessellate>1</tessellate>")
            append("<coordinates>")
            line.piece(stretch.fromM, stretch.toM).joinTo(this, " ") { coordinates(it, line.hasHeights) }
            append("</coordinates></LineString></Placemark>\n")
        }
    }

    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>")
    append(xml("$name, $percent %")).append("</name>\n")
    for ((style, colour) in listOf(DONE to "ff3ca02e", PENDING to "ff231ce5")) {
        append("<Style id=\"$style\"><LineStyle><color>$colour</color><width>4</width></LineStyle></Style>\n")
    }
    append("<Style id=\"$PHOTO\"><IconStyle><scale>0.6</scale></IconStyle><LabelStyle><scale>0.6</scale></LabelStyle></Style>\n")
    folder("Inspected") { progress.forEach { stretches(it.line, it.done, DONE) } }
    folder("Missing") { progress.forEach { stretches(it.line, it.pending, PENDING) } }
    folder("Photos") {
        photos.forEachIndexed { i, photo ->
            append("<Placemark><name>").append(i + 1).append("</name><TimeStamp><when>")
            append(time.format(Date(photo.shot.timeMs))).append("</when></TimeStamp><styleUrl>#$PHOTO</styleUrl>")
            append("<Point><coordinates>").append(coordinates(photo.shot.position, withHeight = false))
            append("</coordinates></Point></Placemark>\n")
        }
    }
    append("</Document></kml>\n")
}

private const val DONE = "done"
private const val PENDING = "missing"
private const val PHOTO = "photo"

private fun coordinates(point: GeoPoint, withHeight: Boolean) =
    "${point.longitude},${point.latitude}" + if (withHeight) ",${point.heightM}" else ""
