package com.nob.flymacro.standalone.macros

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.core.macro.Setting
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.padForSystemBars
import com.nob.flymacro.standalone.types.flightType
import kotlin.math.min

/** The macros manager: what each macro button does, and the settings of every macro of one type of flight. */
class MacrosActivity : AppCompatActivity() {
    private val preferences by lazy { MacroPreferences(this, flightType) }
    private val limits by lazy { DemoMode.drone.value?.limits ?: DjiConnection.status.value.limits }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_macros)
        padForSystemBars(findViewById(R.id.macros_root))
        findViewById<View>(R.id.done).setOnClickListener { finish() }

        val macros = MacroCatalog.of(flightType)
        if (macros.isEmpty()) return findViewById<TextView>(R.id.macros_explanation).setText(R.string.no_macros)
        SideButton.FOR_MACROS.forEachIndexed(::addButton)
        macros.forEach(::addMacro)
    }

    private fun addButton(index: Int, button: SideButton) {
        val row = addTo(R.id.macro_buttons, R.layout.row_macro_button)
        row.findViewById<TextView>(R.id.button_name).text =
            if (SideButton.existOn(Build.MODEL)) button.name else getString(R.string.macro_button, index + 1)

        val choices = ButtonAction.allOf(flightType)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, choices.map { it.label(this) })
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        row.findViewById<Spinner>(R.id.button_action).apply {
            this.adapter = adapter
            setSelection(choices.indexOf(preferences.actionOf(button)))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                    preferences.setAction(button, choices[position])

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
    }

    private fun addMacro(type: MacroType) {
        val card = addTo(R.id.macros, R.layout.card_macro)
        card.findViewById<TextView>(R.id.macro_name).text = type.name
        card.findViewById<TextView>(R.id.macro_description).text = type.description

        val rows = card.findViewById<ViewGroup>(R.id.macro_settings)
        val refreshRows = type.settings.map { addSetting(rows, type, it) }
        card.findViewById<View>(R.id.macro_reset).setOnClickListener {
            preferences.reset(type)
            refreshRows.forEach { refresh -> refresh() }
        }
    }

    /** Returns what shows the saved value again. */
    private fun addSetting(rows: ViewGroup, type: MacroType, setting: Setting): () -> Unit {
        val row = layoutInflater.inflate(R.layout.row_macro_setting, rows, false)
        rows.addView(row)
        val less = row.findViewById<View>(R.id.setting_less)
        val more = row.findViewById<View>(R.id.setting_more)
        val max = setting.maxFor(limits)
        fun value() = min(preferences.valuesOf(type)[setting], max)

        fun refresh() {
            row.findViewById<TextView>(R.id.setting_value).text = setting.describe(value())
            less.isEnabled = value() > setting.min
            more.isEnabled = value() < max
        }

        fun change(by: Double) {
            preferences.setValue(type, setting, min(value() + by, max))
            refresh()
        }

        row.findViewById<TextView>(R.id.setting_name).text = setting.name
        less.repeatWhileHeld { change(-setting.step) }
        more.repeatWhileHeld { change(setting.step) }
        refresh()
        return ::refresh
    }

    private fun View.repeatWhileHeld(change: () -> Unit) {
        setOnClickListener { change() }
        setOnLongClickListener {
            post(object : Runnable {
                override fun run() {
                    if (!isPressed || !isEnabled) return
                    change()
                    postDelayed(this, REPEAT_MS)
                }
            })
        }
    }

    private fun addTo(listId: Int, layout: Int): View {
        val list = findViewById<ViewGroup>(listId)
        return layoutInflater.inflate(layout, list, false).also(list::addView)
    }

    private companion object {
        const val REPEAT_MS = 80L
    }
}
