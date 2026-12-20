package com.nob.flymacro.standalone.lines

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.nob.flymacro.core.inspection.Coverage
import com.nob.flymacro.core.inspection.InspectionFolder
import com.nob.flymacro.core.inspection.Inspections
import com.nob.flymacro.core.inspection.Shot
import com.nob.flymacro.core.inspection.WaitingPhoto
import com.nob.flymacro.core.web.InspectionLibrary
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.demo.DemoMode
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The pilot's inspections, and which one gets the photos. Kept on the controller when the app closes, whatever happens to
 * the drone's card. Any thread can use it, but most of it waits for the disk.
 */
object InspectionStore : InspectionLibrary {
    private lateinit var folder: InspectionFolder
    private lateinit var saved: SharedPreferences
    private val scope = MainScope()

    private val _changes = MutableStateFlow(Inspections())
    val changes: StateFlow<Inspections> = _changes.asStateFlow()
    override val inspections: Inspections get() = _changes.value

    /** Call once, when the app starts. The inspections come a bit later. */
    fun start(context: Context) {
        folder = InspectionFolder(File(context.filesDir, "inspections"))
        saved = context.getSharedPreferences("inspections", Context.MODE_PRIVATE)
        scope.launch(Dispatchers.IO) { load() }
    }

    @Synchronized
    private fun load() = change(inspections.copy(all = folder.load(), currentId = saved.getString(CURRENT, null)))

    private val waitingNow get() = (DemoMode.drone.value != null).let { isDemo -> inspections.waiting.filter { it.isDemo == isDemo } }
    override val waitingPhotos: Int get() = waitingNow.size
    override val nextCoverage: Coverage get() = inspections.nextCoverage(isDemo = DemoMode.drone.value != null)

    @Synchronized
    override fun create(name: String, coverage: Coverage, withWaiting: Boolean): String? {
        val lines = LineStore.map.lines
        if (lines.isEmpty()) return "Show the lines to inspect first"
        val isDemo = DemoMode.drone.value != null
        return saving {
            val waiting = if (withWaiting) waitingNow else emptyList()
            val new = folder.create(name, lines, coverage, isDemo, System.currentTimeMillis(), waiting)
            val used = new.photos.map { it.shot }.toSet()
            change(Inspections(listOf(new) + inspections.all, new.id, inspections.waiting.filter { it.shot !in used }))
        }
    }

    /** The map then shows the lines of that inspection, and no others. */
    @Synchronized
    override fun use(id: String?) {
        change(inspections.copy(currentId = id))
        val lines = inspections.current?.lines.orEmpty().map { it.id }.toSet()
        if (LineStore.map.files.any { file -> file.lines.any { it.id in lines } }) LineStore.update { it.showOnly(lines) }
    }

    @Synchronized
    override fun setCoverage(id: String, coverage: Coverage): String? {
        val inspection = inspections.all.find { it.id == id } ?: return "That inspection does not exist any more"
        return saving { change(inspections.with(folder.update(inspection.copy(coverage = coverage)))) }
    }

    @Synchronized
    override fun delete(id: String) {
        val inspection = inspections.all.find { it.id == id } ?: return
        folder.delete(inspection)
        change(inspections.copy(all = inspections.all - inspection, currentId = inspections.currentId.takeIf { it != id }))
    }

    /**
     * Adds a photo to the inspection in use. If no inspection can get it, it waits for a new one. Call it from the main
     * thread.
     *
     * @param selectedLineId the line the pilot selected, which gets the photo if the drone is close to it
     * @param onProblem called in the main thread, with what to tell the pilot
     */
    fun addPhoto(shot: Shot, selectedLineId: String?, isDemo: Boolean, onProblem: (Int) -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { addNow(shot, selectedLineId, isDemo) }?.let(onProblem)
        }
    }

    @StringRes
    @Synchronized
    private fun addNow(shot: Shot, selectedLineId: String?, isDemo: Boolean): Int? {
        val inspection = inspections.current
        if (inspection == null || inspection.isDemo != isDemo) {
            val waiting = inspections.waiting + WaitingPhoto(shot, selectedLineId, isDemo)
            change(inspections.copy(waiting = waiting.takeLast(MOST_WAITING)))
            return null
        }
        val photo = inspection.photoOf(shot, selectedLineId)
        val problem = saving { change(inspections.with(folder.addPhoto(inspection, photo))) }
        return when {
            problem != null -> R.string.photo_not_saved
            photo.lineId == null -> R.string.photo_too_far
            else -> null
        }
    }

    /** Returns why it could not, or null. */
    private fun saving(run: () -> Unit): String? = try {
        run()
        null
    } catch (_: IOException) {
        "It could not be saved. Is there room on the controller?"
    }

    private fun change(new: Inspections) {
        if (new.currentId != inspections.currentId) saved.edit { putString(CURRENT, new.currentId) }
        _changes.value = new
    }

    private const val CURRENT = "current"
    private const val MOST_WAITING = 1000
}
