package com.nob.flymacro.standalone.types

import android.app.Activity
import android.content.Intent
import com.nob.flymacro.core.macro.FlightType

private const val FLIGHT_TYPE = "flight-type"

/** Opens one of our screens, for this type of flight. */
fun Activity.open(screen: Class<out Activity>, type: FlightType) =
    startActivity(Intent(this, screen).putExtra(FLIGHT_TYPE, type.id))

/** The type of flight this screen was opened for. */
val Activity.flightType: FlightType
    get() = FlightType.of(intent.getStringExtra(FLIGHT_TYPE)) ?: FlightType.entries.first()
