package com.vortex.lifeline.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vortex.lifeline.MainActivity
import com.vortex.lifeline.R

object Notify {
    const val CH_REMINDERS = "reminders"
    const val CH_ALERTS = "alerts"

    // Notification ids
    fun medId(reminderId: Long) = 2000 + reminderId.toInt()
    const val DIALYSIS_ID = 3001
    const val OUTAGE_ID = 3100
    const val BOX_FAILED_ID = 3200

    private fun canPost(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannels(ctx: Context) {
        val c = LocaleHelper.wrap(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, c.getString(R.string.notif_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, c.getString(R.string.notif_channel_alerts), NotificationManager.IMPORTANCE_HIGH))
    }

    /** Shows a notification that opens the app when tapped. [withCall] adds a one-tap "Call 112" button. */
    @SuppressLint("MissingPermission") // checked by canPost()
    fun show(ctx: Context, channel: String, id: Int, title: String, text: String, withCall: Boolean = false) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(if (channel == CH_ALERTS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
        if (withCall) {
            val dial = PendingIntent.getActivity(
                ctx, 1, Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, LocaleHelper.wrap(ctx).getString(R.string.notif_action_call), dial)
        }
        NotificationManagerCompat.from(ctx).notify(id, builder.build())
    }
}
