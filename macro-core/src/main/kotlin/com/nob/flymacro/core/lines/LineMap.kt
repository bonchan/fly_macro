package com.nob.flymacro.core.lines

import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import kotlin.math.hypot

/** What the map shows of the files: the pilot hides it by type, by file or one by one, and selects a line to follow. */
data class LineMap(
    val files: List<LineFile> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val selectedId: String? = null,
    val showLines: Boolean = true,
    val showTowers: Boolean = true,
) {
    /** Only what the map shows. */
    val lines: List<PowerLine> =
        if (showLines) files.flatMap { it.lines }.filter { it.id !in hidden } else emptyList()
    val towers: List<Tower> =
        if (showTowers) files.filter { it.towersId !in hidden }.flatMap { it.towers } else emptyList()

    /** The line to follow. Null while it is hidden, so the drone never follows a line the pilot cannot see. */
    val selected: PowerLine? = lines.find { it.id == selectedId }

    /** [id] is that of a line, or the towers of a file. */
    fun show(id: String, shown: Boolean) = show(setOf(id), shown)

    fun showFile(name: String, shown: Boolean) = show(idsOf(name), shown)

    private fun show(ids: Set<String>, shown: Boolean) = copy(hidden = if (shown) hidden - ids else hidden + ids)

    fun isAllShown(file: LineFile) = idsOf(file.name).none { it in hidden }

    private fun idsOf(fileName: String): Set<String> = files.filter { it.name == fileName }
        .flatMap { file -> file.lines.map { it.id } + file.towersId }.toSet()

    /** Selects a line, or nothing if it already was. */
    fun toggle(line: PowerLine) = copy(selectedId = line.id.takeIf { it != selected?.id })

    /** The line on the map closest to a place, if it is close enough. */
    fun nearest(latitude: Double, longitude: Double, withinM: Double): PowerLine? {
        val frame = LocalFrame(latitude, longitude)
        return lines.map { it to it.distanceM(frame) }.filter { it.second <= withinM }.minByOrNull { it.second }?.first
    }

    private fun PowerLine.distanceM(from: LocalFrame) =
        points.map(from::toLocal).zipWithNext { a, b -> distanceToOrigin(a, b) }.min()

    private fun distanceToOrigin(a: LocalPoint, b: LocalPoint): Double {
        val north = b.northM - a.northM
        val east = b.eastM - a.eastM
        val length2 = north * north + east * east
        val share = if (length2 == 0.0) 0.0 else -(a.northM * north + a.eastM * east) / length2
        val along = share.coerceIn(0.0, 1.0)
        return hypot(a.northM + along * north, a.eastM + along * east)
    }
}
