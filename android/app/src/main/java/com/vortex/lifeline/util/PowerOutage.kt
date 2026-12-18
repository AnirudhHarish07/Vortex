package com.vortex.lifeline.util

import android.content.Context

/**
 * Tracks a power cut the user reports ("Power is out"), so the app can count down the household's
 * backup hours. It is an estimate: the box's mains sensor is not read by the phone.
 */
object PowerOutage {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("power", Context.MODE_PRIVATE)

    /** Epoch millis when the outage began, or 0 when the power is on. */
    fun startedAt(ctx: Context): Long = prefs(ctx).getLong("start", 0L)

    fun start(ctx: Context, backupHours: Double?): Long {
        val now = System.currentTimeMillis()
        prefs(ctx).edit().putLong("start", now).apply()
        if (backupHours != null && backupHours > 0) Reminders.scheduleOutage(ctx, now, backupHours)
        return now
    }

    fun stop(ctx: Context) {
        prefs(ctx).edit().putLong("start", 0L).apply()
        Reminders.cancelOutage(ctx)
    }
}
