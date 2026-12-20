package com.nob.flymacro.standalone.lines

import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.TextView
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
import com.nob.flymacro.core.lines.LineFile
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.LineServer
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.padForSystemBars
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The pilot's lines and towers: what the map shows, which line to follow, and the web page to manage the files from a
 * computer. The page only works while this screen is open, to save battery.
 */
class LinesActivity : AppCompatActivity() {
    private var server: LineServer? = null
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
                launch { LineStore.changes.collect(::show) }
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
            LineServer(address, LineStore)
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

    private fun show(map: LineMap) {
        findViewById<MaterialSwitch>(R.id.show_lines).isChecked = map.showLines
        findViewById<MaterialSwitch>(R.id.show_towers).isChecked = map.showTowers
        findViewById<View>(R.id.no_lines).isVisible = map.files.isEmpty()
        rows.show(
            map.files.flatMap { file ->
                val towers = Row(
                    name = getString(R.string.towers),
                    details = file.towers.size.toString(),
                    isShown = file.towersId !in map.hidden,
                    onShow = { shown -> LineStore.update { it.show(file.towersId, shown) } },
                ).takeIf { file.towers.isNotEmpty() }
                listOfNotNull(rowOf(file, map), towers) + file.lines.map { rowOf(it, map) }
            },
        )
    }

    private fun rowOf(file: LineFile, map: LineMap) = Row(
        name = file.name,
        details = file.problem ?: getString(R.string.file_details, file.lines.size, file.towers.size),
        isShown = map.isAllShown(file),
        isFile = true,
        onShow = { shown -> LineStore.update { it.showFile(file.name, shown) } },
        onDelete = { askToDelete(file) }.takeIf { file.canDelete },
    )

    private fun rowOf(line: PowerLine, map: LineMap): Row {
        val isSelected = line.id == map.selected?.id
        val length = if (line.lengthM < 1000) {
            getString(R.string.metres, line.lengthM.toInt())
        } else {
            getString(R.string.kilometres, line.lengthM / 1000)
        }
        val details = listOfNotNull(
            getString(R.string.line_selected).takeIf { isSelected },
            line.folder,
            length,
            getString(if (line.hasHeights) R.string.with_heights else R.string.no_heights),
        )
        return Row(
            name = line.name,
            details = details.joinToString(" · "),
            isShown = line.id !in map.hidden,
            isSelected = isSelected,
            onShow = { shown -> LineStore.update { it.show(line.id, shown) } },
            // The map only follows a line it shows.
            onClick = { LineStore.update { it.copy(showLines = true).show(line.id, true).toggle(line) } },
        )
    }

    private fun askToDelete(file: LineFile) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.delete_question, file.name))
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) { LineStore.delete(file.name) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** A file, its towers or one of its lines. */
    private class Row(
        val name: String,
        val details: String,
        val isShown: Boolean,
        val isFile: Boolean = false,
        val isSelected: Boolean = false,
        val onShow: (Boolean) -> Unit,
        val onClick: (() -> Unit)? = null,
        val onDelete: (() -> Unit)? = null,
    )

    private class RowHolder(val view: View) : RecyclerView.ViewHolder(view) {
        val shown: CheckBox = view.findViewById(R.id.line_shown)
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
            holder.name.typeface = if (row.isFile || row.isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            holder.details.text = row.details
            holder.shown.isChecked = row.isShown
            holder.shown.contentDescription = getString(R.string.show_item, row.name)
            holder.shown.setOnClickListener { row.onShow(holder.shown.isChecked) }
            holder.delete.isVisible = row.onDelete != null
            holder.delete.contentDescription = getString(R.string.delete_item, row.name)
            holder.delete.setOnClickListener { row.onDelete?.invoke() }
            val indent = if (row.isFile) 0 else resources.getDimensionPixelSize(R.dimen.line_indent)
            holder.view.setPaddingRelative(indent, 0, 0, 0)
            holder.view.setOnClickListener { row.onClick?.invoke() }
            holder.view.isClickable = row.onClick != null
        }
    }

    //endregion

    private companion object {
        const val CHECK_MS = 2000L
        val IDLE_NS = TimeUnit.MINUTES.toNanos(10)
    }
}
