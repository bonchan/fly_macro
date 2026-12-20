package com.nob.flymacro.standalone.lines

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.nob.flymacro.core.inspection.Coverage
import com.nob.flymacro.core.inspection.Inspection
import com.nob.flymacro.core.inspection.Inspections
import com.nob.flymacro.core.lines.LineFile
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.core.web.WebServer
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.padForSystemBars
import java.io.IOException
import java.net.InetAddress
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The pilot's inspections, lines and towers: which inspection gets the photos, what the map shows, which line to follow,
 * and the web page to manage it all from a computer. The page only works while this screen is open, to save battery.
 */
class LinesActivity : AppCompatActivity() {
    private var server: WebServer? = null
    private var sharedAt: InetAddress? = null
    private val shareSwitch by lazy { findViewById<MaterialSwitch>(R.id.share) }
    private val shareText by lazy { findViewById<TextView>(R.id.share_text) }
    private val rows = Rows()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_lines)
        padForSystemBars(findViewById(R.id.lines_root))
        findViewById<View>(R.id.done).setOnClickListener { finish() }
        findViewById<View>(R.id.new_inspection).setOnClickListener { askForInspection() }
        shareSwitch.setOnClickListener { if (shareSwitch.isChecked) share() else stopSharing(R.string.share_explanation) }
        findViewById<MaterialSwitch>(R.id.show_lines).setOnClickListener { view ->
            LineStore.update { it.copy(showLines = (view as MaterialSwitch).isChecked) }
        }
        findViewById<MaterialSwitch>(R.id.show_towers).setOnClickListener { view ->
            LineStore.update { it.copy(showTowers = (view as MaterialSwitch).isChecked) }
        }
        findViewById<RecyclerView>(R.id.lines).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rows
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { combine(LineStore.changes, InspectionStore.changes, ::Pair).collect { (map, inspections) -> show(map, inspections) } }
                launch { DjiConnection.status.map { it.flying }.distinctUntilChanged().collect(::allowSharing) }
                while (true) {
                    checkSharing()
                    delay(CHECK_MS)
                }
            }
        }
    }

    override fun onStop() {
        stopSharing(R.string.share_explanation)
        super.onStop()
    }

    //region The web page

    private fun allowSharing(flying: Boolean) {
        shareSwitch.isEnabled = !flying
        stopSharing(if (flying) R.string.share_not_flying else R.string.share_explanation)
    }

    private fun share() {
        val address = controllerAddress() ?: return stopSharing(R.string.share_no_network)
        val server = try {
            WebServer(address, LineStore, InspectionStore)
        } catch (_: IOException) {
            return stopSharing(R.string.share_failed)
        }
        this.server = server
        sharedAt = address
        shareText.setText(R.string.share_how)
        findViewById<TextView>(R.id.share_address).text = server.url
        findViewById<TextView>(R.id.share_code).text = getString(R.string.share_code, server.code)
        showSharing(true)
    }

    private fun stopSharing(explanation: Int) {
        server?.stop()
        server = null
        shareText.setText(explanation)
        showSharing(false)
    }

    private fun showSharing(on: Boolean) {
        shareSwitch.isChecked = on
        findViewById<View>(R.id.share_details).isVisible = on
        // If the screen turns off, Android stops this screen, and the page with it.
        if (on) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** The controller may have joined another network, or the pilot may have forgotten about the page. */
    private fun checkSharing() {
        val server = server ?: return
        if (System.nanoTime() - server.lastUsedNs > IDLE_NS) {
            stopSharing(R.string.share_idle)
        } else if (controllerAddress() != sharedAt) {
            stopSharing(R.string.share_explanation)
            share()
        }
    }

    //endregion

    //region The list

    private fun show(map: LineMap, inspections: Inspections) {
        findViewById<MaterialSwitch>(R.id.show_lines).isChecked = map.showLines
        findViewById<MaterialSwitch>(R.id.show_towers).isChecked = map.showTowers
        findViewById<View>(R.id.new_inspection).isEnabled = map.lines.isNotEmpty()
        findViewById<View>(R.id.no_lines).isVisible = map.files.isEmpty() && inspections.all.isEmpty()
        val files = map.files.flatMap { file ->
            val towers = Row(
                name = getString(R.string.towers),
                details = file.towers.size.toString(),
                isChecked = file.towersId !in map.hidden,
                onCheck = { shown -> LineStore.update { it.show(file.towersId, shown) } },
            ).takeIf { file.towers.isNotEmpty() }
            listOfNotNull(rowOf(file, map), towers) + file.lines.map { rowOf(it, map) }
        }
        rows.show(
            if (inspections.all.isEmpty()) {
                files
            } else {
                listOf(Row(getString(R.string.inspections), getString(R.string.inspections_help), isTitle = true)) +
                    inspections.all.map { rowOf(it, isCurrent = it.id == inspections.currentId) } +
                    Row(getString(R.string.files), getString(R.string.files_help), isTitle = true) + files
            },
        )
    }

    private fun rowOf(inspection: Inspection, isCurrent: Boolean): Row {
        val details = listOfNotNull(
            getString(R.string.inspection_in_use).takeIf { isCurrent },
            getString(R.string.inspection_demo).takeIf { inspection.isDemo },
            getString(R.string.inspection_done, inspection.percent, describeLength(inspection.lengthM)),
            resources.getQuantityString(R.plurals.photos, inspection.photos.size, inspection.photos.size),
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(inspection.createdMs)),
        )
        return Row(
            name = inspection.name,
            details = details.joinToString(" · "),
            isBold = true,
            isChecked = isCurrent,
            checkLabel = R.string.use_item,
            onCheck = { use -> inBackground { InspectionStore.use(inspection.id.takeIf { use }) } },
            onDelete = {
                ask(getString(R.string.delete_inspection_question, inspection.name)) { InspectionStore.delete(inspection.id) }
            },
        )
    }

    private fun describeLength(lengthM: Double) =
        if (lengthM < 1000) getString(R.string.metres, lengthM.toInt()) else getString(R.string.kilometres, lengthM / 1000)

    private fun rowOf(file: LineFile, map: LineMap) = Row(
        name = file.name,
        details = file.problem ?: getString(R.string.file_details, file.lines.size, file.towers.size),
        isBold = true,
        isChecked = map.isAllShown(file),
        onCheck = { shown -> LineStore.update { it.showFile(file.name, shown) } },
        onDelete = { ask(getString(R.string.delete_question, file.name)) { LineStore.delete(file.name) } }.takeIf { file.canDelete },
    )

    private fun rowOf(line: PowerLine, map: LineMap): Row {
        val isSelected = line.id == map.selected?.id
        val details = listOfNotNull(
            getString(R.string.line_selected).takeIf { isSelected },
            line.folder,
            describeLength(line.lengthM),
            getString(if (line.hasHeights) R.string.with_heights else R.string.no_heights),
        )
        return Row(
            name = line.name,
            details = details.joinToString(" · "),
            isBold = isSelected,
            isChecked = line.id !in map.hidden,
            onCheck = { shown -> LineStore.update { it.show(line.id, shown) } },
            // The map only follows a line it shows.
            onClick = { LineStore.update { it.copy(showLines = true).show(line.id, true).toggle(line) } },
        )
    }

    private fun ask(question: String, delete: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setMessage(question)
            .setPositiveButton(R.string.delete) { _, _ -> inBackground(delete) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** For what waits for the disk. */
    private fun inBackground(run: () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) { run() }
    }

    /** With the lines that the map shows now. */
    private fun askForInspection() {
        val lines = LineStore.map.lines.size
        val view = layoutInflater.inflate(R.layout.dialog_inspection, null)
        val name = view.findViewById<TextView>(R.id.inspection_name)
        val span = view.findViewById<TextView>(R.id.tower_span)
        val covers = view.findViewById<TextView>(R.id.photo_covers)
        view.findViewById<TextView>(R.id.inspection_about).text =
            resources.getQuantityString(R.plurals.inspection_about, lines, lines)
        name.text = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date())
        val usual = InspectionStore.nextCoverage
        span.text = usual.spanM.toInt().toString()
        covers.text = usual.photoM.toInt().toString()
        val waiting = InspectionStore.waitingPhotos
        val withWaiting = view.findViewById<CheckBox>(R.id.with_waiting)
        withWaiting.isVisible = waiting > 0
        withWaiting.text = resources.getQuantityString(R.plurals.with_waiting, waiting, waiting)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.new_inspection)
            .setView(view)
            .setPositiveButton(R.string.create) { _, _ ->
                val title = name.text.toString()
                val coverage = Coverage(
                    photoM = covers.text.toString().toDoubleOrNull()?.takeIf { it in Coverage.PHOTO_M } ?: usual.photoM,
                    spanM = span.text.toString().toDoubleOrNull()?.takeIf { it in Coverage.SPAN_M } ?: usual.spanM,
                )
                create(title, coverage, waiting > 0 && withWaiting.isChecked)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun create(name: String, coverage: Coverage, withWaiting: Boolean) {
        lifecycleScope.launch {
            val problem = withContext(Dispatchers.IO) { InspectionStore.create(name, coverage, withWaiting) }
            if (problem != null) Toast.makeText(this@LinesActivity, problem, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * An inspection, a file, its towers or one of its lines. Or a title, which has nothing to check.
     *
     * @property checkLabel what the box does, for screen readers
     */
    private class Row(
        val name: String,
        val details: String,
        val isTitle: Boolean = false,
        val isBold: Boolean = false,
        val isChecked: Boolean = false,
        val checkLabel: Int = R.string.show_item,
        val onCheck: ((Boolean) -> Unit)? = null,
        val onClick: (() -> Unit)? = null,
        val onDelete: (() -> Unit)? = null,
    )

    private class RowHolder(val view: View) : RecyclerView.ViewHolder(view) {
        val check: CheckBox = view.findViewById(R.id.line_shown)
        val name: TextView = view.findViewById(R.id.line_name)
        val details: TextView = view.findViewById(R.id.line_details)
        val delete: View = view.findViewById(R.id.line_delete)
    }

    private inner class Rows : RecyclerView.Adapter<RowHolder>() {
        private var rows = emptyList<Row>()

        fun show(rows: List<Row>) {
            val sameSize = rows.size == this.rows.size
            this.rows = rows
            // Without this, a change of one row would make the whole list blink.
            if (sameSize) notifyItemRangeChanged(0, rows.size, Unit) else notifyDataSetChanged()
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            RowHolder(layoutInflater.inflate(R.layout.row_line, parent, false))

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val row = rows[position]
            holder.name.text = row.name
            holder.name.typeface = if (row.isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            holder.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (row.isTitle) TITLE_SP else NAME_SP)
            holder.details.text = row.details
            holder.check.isVisible = !row.isTitle
            holder.check.isChecked = row.isChecked
            holder.check.contentDescription = getString(row.checkLabel, row.name)
            holder.check.setOnClickListener { row.onCheck?.invoke(holder.check.isChecked) }
            holder.delete.isVisible = row.onDelete != null
            holder.delete.contentDescription = getString(R.string.delete_item, row.name)
            holder.delete.setOnClickListener { row.onDelete?.invoke() }
            val isInFile = !row.isTitle && row.onDelete == null
            val indent = if (isInFile) resources.getDimensionPixelSize(R.dimen.line_indent) else 0
            holder.view.setPaddingRelative(indent, 0, 0, 0)
            holder.view.setOnClickListener { row.onClick?.invoke() }
            holder.view.isClickable = row.onClick != null
        }
    }

    //endregion

    private companion object {
        const val CHECK_MS = 2000L
        const val TITLE_SP = 20f
        const val NAME_SP = 16f
        val IDLE_NS = TimeUnit.MINUTES.toNanos(10)
    }
}
