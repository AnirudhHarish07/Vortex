package com.vortex.lifeline.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vortex.lifeline.R
import com.vortex.lifeline.data.AppDatabase
import com.vortex.lifeline.data.PendingSms
import com.vortex.lifeline.data.Profile
import java.util.concurrent.TimeUnit

fun canSendSms(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
fun sendSms(ctx: Context, phone: String, body: String) {
    val sms = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
    sms.sendMultipartTextMessage(phone, null, sms.divideMessage(body), null, null)
}

/** Sends a message to the emergency contacts, or queues it for later when there is no cellular service. */
class SosManager(private val ctx: Context, private val db: AppDatabase) {
    suspend fun sendToContacts(profile: Profile, body: String): String {
        val phones = listOf(profile.contact1Phone, profile.contact2Phone)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (phones.isEmpty()) return ctx.tr(R.string.msg_add_contact)
        if (!canSendSms(ctx)) return ctx.tr(R.string.msg_sms_permission)

        if (SignalMonitor.read(ctx) == Signal.NONE) {
            queue(phones, body)
            return ctx.tr(R.string.msg_sms_queued_nosignal)
        }
        return try {
            phones.forEach { sendSms(ctx, it, body) }
            ctx.tr(R.string.msg_sms_sent, phones.size)
        } catch (_: Exception) {
            queue(phones, body)
            ctx.tr(R.string.msg_sms_queued_retry)
        }
    }

    private suspend fun queue(phones: List<String>, body: String) {
        phones.forEach { db.smsDao().insert(PendingSms(phone = it, body = body, createdAt = System.currentTimeMillis())) }
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "sms-retry",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SmsRetryWorker>()
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build(),
        )
    }
}

class SmsRetryWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val dao = AppDatabase.get(applicationContext).smsDao()
        val pending = dao.all()
        if (pending.isEmpty()) return Result.success()
        if (!canSendSms(applicationContext)) return Result.failure()
        if (SignalMonitor.read(applicationContext) == Signal.NONE) return Result.retry()
        return try {
            pending.forEach {
                sendSms(applicationContext, it.phone, it.body)
                dao.delete(it.id)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
