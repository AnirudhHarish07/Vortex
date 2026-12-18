package com.vortex.lifeline.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.os.bundleOf
import com.vortex.lifeline.R
import com.vortex.lifeline.data.AppDatabase
import com.vortex.lifeline.data.Reminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Local alarms: daily medication reminders, dialysis reminders (evening before and morning of the
 * next dialysis date) and the backup-power countdown. They need no network. Alarms are inexact
 * (setAndAllowWhileIdle) so no special permission is needed; they can be a few minutes late in Doze.
 */
object Reminders {
    private const val MED_BASE = 1000
    private const val DIALYSIS_EVE = 900001
    private const val DIALYSIS_DAY = 900002
    private const val OUTAGE_BASE = 900100
    private val outageMinutes = listOf(60, 30, 0)

    private fun alarms(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun pending(ctx: Context, code: Int, extras: Bundle?, flags: Int): PendingIntent? {
        val intent = Intent(ctx, ReminderReceiver::class.java)
        extras?.let { intent.putExtras(it) }
        return PendingIntent.getBroadcast(ctx, code, intent, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun set(ctx: Context, code: Int, at: Long, extras: Bundle) {
        if (at <= System.currentTimeMillis()) return
        val pi = pending(ctx, code, extras, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        alarms(ctx).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun cancel(ctx: Context, code: Int) {
        pending(ctx, code, null, PendingIntent.FLAG_NO_CREATE)?.let { alarms(ctx).cancel(it); it.cancel() }
    }

    private fun nextDaily(hour: Int, minute: Int): Long {
        val now = ZonedDateTime.now()
        var t = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    // ---- Medication ----
    fun scheduleMed(ctx: Context, id: Long, label: String, hour: Int, minute: Int) =
        set(ctx, (MED_BASE + id).toInt(), nextDaily(hour, minute),
            bundleOf("kind" to "MED", "id" to id, "label" to label, "hour" to hour, "minute" to minute))

    fun scheduleMed(ctx: Context, r: Reminder) =
        if (r.enabled) scheduleMed(ctx, r.id, r.label, r.hour, r.minute) else cancelMed(ctx, r.id)

    fun cancelMed(ctx: Context, id: Long) = cancel(ctx, (MED_BASE + id).toInt())

    // ---- Dialysis (date is YYYY-MM-DD, or blank to cancel) ----
    fun scheduleDialysis(ctx: Context, date: String) {
        cancel(ctx, DIALYSIS_EVE); cancel(ctx, DIALYSIS_DAY)
        val d = runCatching { LocalDate.parse(date.trim()) }.getOrNull() ?: return
        val zone = ZoneId.systemDefault()
        set(ctx, DIALYSIS_EVE, d.minusDays(1).atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), bundleOf("kind" to "DIALYSIS_EVE"))
        set(ctx, DIALYSIS_DAY, d.atTime(7, 0).atZone(zone).toInstant().toEpochMilli(), bundleOf("kind" to "DIALYSIS_DAY"))
    }

    // ---- Backup power countdown: warnings at 60 and 30 minutes left, and when it should be empty ----
    fun scheduleOutage(ctx: Context, startedAt: Long, backupHours: Double) {
        cancelOutage(ctx)
        val end = startedAt + (backupHours * 3_600_000).toLong()
        outageMinutes.forEachIndexed { i, m ->
            set(ctx, OUTAGE_BASE + i, end - m * 60_000L, bundleOf("kind" to "OUTAGE", "minutes" to m))
        }
    }

    fun cancelOutage(ctx: Context) = outageMinutes.indices.forEach { cancel(ctx, OUTAGE_BASE + it) }

    /** Re-creates every alarm, for example after a reboot, when alarms are lost. */
    suspend fun rescheduleAll(ctx: Context) {
        val db = AppDatabase.get(ctx)
        db.reminderDao().enabled().forEach { scheduleMed(ctx, it) }
        db.profileDao().get()?.let { scheduleDialysis(ctx, it.nextDialysisDue) }
        val start = PowerOutage.startedAt(ctx)
        val hours = db.profileDao().get()?.backupHours?.toDoubleOrNull()
        if (start > 0 && hours != null && hours > 0) scheduleOutage(ctx, start, hours)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = LocaleHelper.wrap(context)
        when (intent.getStringExtra("kind")) {
            "MED" -> {
                val id = intent.getLongExtra("id", 0)
                val label = intent.getStringExtra("label").orEmpty()
                Notify.show(context, Notify.CH_REMINDERS, Notify.medId(id), c.getString(R.string.notif_med_title), label)
                // Daily: arm tomorrow's alarm.
                Reminders.scheduleMed(context, id, label, intent.getIntExtra("hour", 8), intent.getIntExtra("minute", 0))
            }
            "DIALYSIS_EVE" -> Notify.show(context, Notify.CH_REMINDERS, Notify.DIALYSIS_ID, c.getString(R.string.notif_dialysis_eve_title), c.getString(R.string.notif_dialysis_eve_text))
            "DIALYSIS_DAY" -> Notify.show(context, Notify.CH_REMINDERS, Notify.DIALYSIS_ID, c.getString(R.string.notif_dialysis_day_title), c.getString(R.string.notif_dialysis_day_text))
            "OUTAGE" -> {
                val minutes = intent.getIntExtra("minutes", 0)
                if (minutes > 0) {
                    Notify.show(context, Notify.CH_ALERTS, Notify.OUTAGE_ID, c.getString(R.string.notif_outage_low_title), c.getString(R.string.notif_outage_low_text, minutes), withCall = true)
                } else {
                    Notify.show(context, Notify.CH_ALERTS, Notify.OUTAGE_ID, c.getString(R.string.notif_outage_empty_title), c.getString(R.string.notif_outage_empty_text), withCall = true)
                }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { Reminders.rescheduleAll(context.applicationContext) } finally { pending.finish() }
        }
    }
}
