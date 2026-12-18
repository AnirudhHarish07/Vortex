package com.vortex.lifeline.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

enum class Signal { AVAILABLE, EMERGENCY_ONLY, NONE, UNKNOWN }

/** Whether the phone can currently place calls / send SMS over a cellular tower. */
object SignalMonitor {
    fun read(ctx: Context): Signal {
        if (Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) return Signal.NONE
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
            return Signal.UNKNOWN
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return Signal.UNKNOWN
        return try {
            when (tm.serviceState?.state) {
                ServiceState.STATE_IN_SERVICE -> Signal.AVAILABLE
                ServiceState.STATE_EMERGENCY_ONLY -> Signal.EMERGENCY_ONLY
                null -> Signal.UNKNOWN
                else -> Signal.NONE
            }
        } catch (_: SecurityException) {
            Signal.UNKNOWN
        }
    }

    fun updates(ctx: Context): Flow<Signal> = flow {
        while (true) {
            emit(read(ctx))
            delay(5_000)
        }
    }.distinctUntilChanged()
}
