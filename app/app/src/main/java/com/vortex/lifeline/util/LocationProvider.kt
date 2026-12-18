package com.vortex.lifeline.util

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.BatteryManager
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Live device GPS. GPS needs no mobile data, so this keeps working during a network outage. */
class LocationProvider(private val ctx: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(ctx)

    private fun batteryPercent(): Int =
        ctx.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100

    @SuppressLint("MissingPermission") // caller checks ACCESS_FINE_LOCATION first
    fun updates(): Flow<Location> = callbackFlow {
        // Battery saver: below 20% ask for less frequent, lower-power fixes.
        val low = batteryPercent() in 1..19
        val request = LocationRequest.Builder(
            if (low) Priority.PRIORITY_BALANCED_POWER_ACCURACY else Priority.PRIORITY_HIGH_ACCURACY,
            if (low) 30_000L else 5_000L,
        ).setMinUpdateDistanceMeters(if (low) 50f else 5f).build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it) }
            }
        }
        client.lastLocation.addOnSuccessListener { it?.let { loc -> trySend(loc) } }
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        awaitClose { client.removeLocationUpdates(callback) }
    }
}
