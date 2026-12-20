package com.nob.flymacro.core.lines

/**
 * What the map shows of the files: the pilot hides it by type, by file or one by one, and selects a line to follow.
 *
 * @property travel the way the pilot goes along the selected line
 */
data class LineMap(
    val files: List<LineFile> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val selectedId: String? = null,
    val showLines: Boolean = true,
    val showTowers: Boolean = true,
    val travel: Travel = Travel(),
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

    /** Shows these lines and no others. Towers stay as they are. */
    fun showOnly(lineIds: Set<String>): LineMap {
        val (wanted, others) = files.flatMap { file -> file.lines.map { it.id } }.partition { it in lineIds }
        return copy(hidden = hidden - wanted.toSet() + others, showLines = true)
    }

    private fun show(ids: Set<String>, shown: Boolean) = copy(hidden = if (shown) hidden - ids else hidden + ids)

    fun isAllShown(file: LineFile) = idsOf(file.name).none { it in hidden }

    private fun idsOf(fileName: String): Set<String> = files.filter { it.name == fileName }
        .flatMap { file -> file.lines.map { it.id } + file.towersId }.toSet()

    /** Selects a line, or nothing if it already was. The pilot can go along it either way again. */
    fun toggle(line: PowerLine) = copy(selectedId = line.id.takeIf { it != selected?.id }, travel = Travel())

    /** The drone took a photo here, which may tell which way the pilot goes along the selected line. */
    fun withPhotoAt(latitude: Double, longitude: Double): LineMap {
        val place = selected?.placeNear(latitude, longitude) ?: return this
        return if (place.distanceM > PHOTO_WITHIN_M) this else copy(travel = travel.withPhotoAt(place.alongM))
    }

    /**
     * A macro starts here. If nothing told the way yet, it is where the nose leans now: after crossing the line it leans
     * the other way.
     */
    fun withMacroFrom(latitude: Double, longitude: Double, headingDeg: Double): LineMap {
        if (travel.direction != null) return this
        val place = selected?.placeNear(latitude, longitude) ?: return this
        if (place.distanceM > PHOTO_WITHIN_M) return this
        return copy(travel = travel.copy(direction = Direction.leaning(place.courseDeg, headingDeg)))
    }

    /** The line on the map closest to a place, if it is close enough. */
    fun nearest(latitude: Double, longitude: Double, withinM: Double): PowerLine? =
        lines.map { it to it.placeNear(latitude, longitude).distanceM }
            .filter { it.second <= withinM }.minByOrNull { it.second }?.first

    companion object {
        /** A photo from farther away is not of the line. */
        const val PHOTO_WITHIN_M = 100.0
    }
}
