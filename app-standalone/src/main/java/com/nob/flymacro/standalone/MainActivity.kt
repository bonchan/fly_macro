package com.nob.flymacro.standalone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.dji.DjiStatus
import com.nob.flymacro.standalone.dji.Registration
import com.nob.flymacro.standalone.flight.FlightActivity
import com.nob.flymacro.standalone.macros.MacrosActivity
import com.nob.flymacro.standalone.types.FlightInUse
import com.nob.flymacro.standalone.types.open
import com.nob.flymacro.standalone.types.setup
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The first screen: shows whether DJI's SDK is registered and what is connected, and lets the pilot choose a type of
 * flight. If the app closed in the middle of one, it goes back to it as soon as it can.
 */
class MainActivity : AppCompatActivity() {
    private val flightInUse by lazy { FlightInUse.of(this) }
    private val flyButtons = mutableListOf<View>()

    /** The flight to go back to, until it opens or the pilot does something else. */
    private var toReopen: FlightType? = null

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            show(DjiConnection.status.value)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Some launchers open this screen again on top of the flight, instead of showing the app as it was.
        if (!isTaskRoot && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) return finish()

        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        padForSystemBars(findViewById(R.id.main))

        val taps = TapCounter(needed = 10, maxGapMs = 1000)
        findViewById<View>(R.id.title).setOnClickListener {
            if (!taps.tap(SystemClock.elapsedRealtime())) return@setOnClickListener
            forgetFlight()
            startActivity(Intent(this, HiddenSettingsActivity::class.java))
        }
        FlightType.entries.forEach(::addType)
        // Also with saved state: after a crash, Android may start the app again by itself, as if it had never closed.
        toReopen = flightInUse.type

        if (savedInstanceState == null && !hasPermissions()) {
            requestPermissions.launch(neededPermissions)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DjiConnection.status.combine(DemoMode.drone) { status, _ -> status }.collect(::show)
            }
        }
    }

    private fun addType(type: FlightType) {
        val types = findViewById<ViewGroup>(R.id.flight_types)
        val row = layoutInflater.inflate(R.layout.row_flight_type, types, false) as ViewGroup
        types.addView(row)
        val flyButton = row.findViewById<Button>(R.id.fly)
        flyButton.text = getString(R.string.fly, type.title)
        flyButton.setOnClickListener { fly(type) }
        flyButtons += flyButton

        val macros = if (MacroCatalog.of(type).isEmpty()) emptyMap() else mapOf(R.string.macros to MacrosActivity::class.java)
        for ((name, screen) in macros + type.setup.screens) {
            val button = layoutInflater.inflate(R.layout.button_screen, row, false) as Button
            button.setText(name)
            button.setOnClickListener {
                forgetFlight()
                open(screen, type)
            }
            row.addView(button)
        }
    }

    /** The flight screen remembers itself once it works. */
    private fun fly(type: FlightType) {
        forgetFlight()
        open(FlightActivity::class.java, type)
    }

    private fun forgetFlight() {
        toReopen = null
        flightInUse.forget()
        findViewById<View>(R.id.reopening).isVisible = false
    }

    private fun show(status: DjiStatus) {
        val registration = when (val state = status.registration) {
            Registration.Starting -> getString(R.string.registration_starting)
            Registration.Registered -> getString(R.string.registration_done)
            is Registration.Failed -> getString(R.string.registration_failed, state.reason)
        }
        findViewById<TextView>(R.id.status).text = listOf(
            getString(R.string.status_registration, registration),
            getString(R.string.status_controller, connectionText(status.controllerConnected)),
            getString(R.string.status_drone, connectionText(status.droneConnected)),
            getString(R.string.status_model, status.droneModel ?: getString(R.string.unknown)),
            getString(
                R.string.status_permissions,
                getString(if (hasPermissions()) R.string.permissions_granted else R.string.permissions_missing),
            ),
        ).joinToString("\n")

        val demoIsOn = DemoMode.drone.value != null
        findViewById<View>(R.id.demo_note).isVisible = demoIsOn
        // DJI's SDK does not talk to the drone until the app is registered.
        val canFly = demoIsOn || status.registration == Registration.Registered
        flyButtons.forEach { it.isEnabled = canFly }
        reopenFlight(canFly)
    }

    private fun reopenFlight(canFly: Boolean) {
        val type = toReopen ?: return
        // While some are missing, Android is asking the pilot for them.
        if (canFly && hasPermissions()) return fly(type)
        findViewById<TextView>(R.id.reopening).apply {
            text = getString(R.string.reopening, type.title)
            isVisible = true
        }
    }

    private fun connectionText(connected: Boolean): String =
        getString(if (connected) R.string.connected else R.string.not_connected)

    private fun hasPermissions(): Boolean = neededPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private companion object {
        val neededPermissions: Array<String> = buildList {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            // Android 13 replaced these two, and no longer grants them.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }
}
