package com.nob.flymacro.standalone.lines

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.nob.flymacro.core.lines.LineFile
import com.nob.flymacro.core.lines.LineFolder
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.UnreadableFile
import com.nob.flymacro.core.web.LineLibrary
import com.nob.flymacro.standalone.demo.DemoLandscape
import com.nob.flymacro.standalone.demo.DemoMode
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The pilot's lines and towers, and which ones the map shows. Kept when the app closes. Any thread can use it. */
object LineStore : LineLibrary {
    private lateinit var folder: LineFolder
    private lateinit var saved: SharedPreferences

    private val _changes = MutableStateFlow(LineMap())
    val changes: StateFlow<LineMap> = _changes.asStateFlow()
    override val map: LineMap get() = _changes.value

    /** Call once, when the app starts. The files come a bit later, because big ones take a while to read. */
    fun start(context: Context) {
        folder = LineFolder(File(context.filesDir, "lines"))
        saved = context.getSharedPreferences("lines", Context.MODE_PRIVATE)
        _changes.value = LineMap(
            hidden = saved.getStringSet(HIDDEN, null).orEmpty().toSet(),
            selectedId = saved.getString(SELECTED, null),
            showLines = saved.getBoolean(SHOW_LINES, true),
            showTowers = saved.getBoolean(SHOW_TOWERS, true),
        )
        val scope = MainScope()
        scope.launch(Dispatchers.IO) {
            val files = folder.load()
            _changes.update { map -> map.withOwnFiles(files + map.ownFiles.filter { file -> files.none { it.name == file.name } }) }
        }
        scope.launch {
            DemoMode.drone.collect { demo ->
                _changes.update { it.copy(files = it.ownFiles + listOfNotNull((demo?.scene as? DemoLandscape)?.madeUpFile)) }
            }
        }
    }

    /** Those the pilot uploaded, without the made-up line of demo mode. */
    private val LineMap.ownFiles get() = files.filter { it.canDelete }

    private fun LineMap.withOwnFiles(own: List<LineFile>) =
        copy(files = own.sortedBy { it.name.lowercase() } + files.filter { !it.canDelete })

    override fun save(name: String, content: InputStream): String? {
        val file = try {
            folder.save(name, content)
        } catch (e: UnreadableFile) {
            return e.message
        } catch (_: IOException) {
            return "It could not be kept. Is there room on the controller?"
        }
        _changes.update { map -> map.withOwnFiles(map.ownFiles.filter { it.name != file.name } + file) }
        return null
    }

    override fun delete(name: String) {
        folder.delete(name)
        update { map -> map.showFile(name, true).withOwnFiles(map.ownFiles.filter { it.name != name }) }
    }

    override fun open(name: String): InputStream? = folder.find(name)?.inputStream()

    @Synchronized
    override fun update(change: (LineMap) -> LineMap) {
        _changes.update(change)
        val map = map
        saved.edit {
            putStringSet(HIDDEN, map.hidden)
            putString(SELECTED, map.selectedId)
            putBoolean(SHOW_LINES, map.showLines)
            putBoolean(SHOW_TOWERS, map.showTowers)
        }
    }

    private const val HIDDEN = "hidden"
    private const val SELECTED = "selected"
    private const val SHOW_LINES = "show-lines"
    private const val SHOW_TOWERS = "show-towers"
}
