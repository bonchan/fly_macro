package com.nob.flymacro.standalone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.dji.DjiStatus
import com.nob.flymacro.standalone.dji.Registration
import com.nob.flymacro.standalone.flight.FlightActivity
import com.nob.flymacro.standalone.lines.LinesActivity
import com.nob.flymacro.standalone.macros.MacrosActivity
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** The first screen: shows whether DJI's SDK is registered and what is connected, and opens the flight screen. */
class MainActivity : AppCompatActivity() {

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            show(DjiConnection.status.value)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        padForSystemBars(findViewById(R.id.main))

        val taps = TapCounter(needed = 10, maxGapMs = 1000)
        findViewById<View>(R.id.title).setOnClickListener {
            if (taps.tap(SystemClock.elapsedRealtime())) startActivity(Intent(this, HiddenSettingsActivity::class.java))
        }
        findViewById<View>(R.id.fly).setOnClickListener { startActivity(Intent(this, FlightActivity::class.java)) }
        findViewById<View>(R.id.open_macros).setOnClickListener { startActivity(Intent(this, MacrosActivity::class.java)) }
        findViewById<View>(R.id.open_lines).setOnClickListener { startActivity(Intent(this, LinesActivity::class.java)) }

        if (savedInstanceState == null && !hasPermissions()) {
            requestPermissions.launch(neededPermissions)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DjiConnection.status.combine(DemoMode.drone) { status, _ -> status }.collect(::show)
            }
        }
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
        findViewById<View>(R.id.fly).isEnabled = demoIsOn || status.registration == Registration.Registered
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
