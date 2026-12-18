package com.vortex.lifeline.net

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vortex.lifeline.R
import com.vortex.lifeline.data.AppDatabase
import com.vortex.lifeline.data.CachedAlert
import com.vortex.lifeline.data.Profile
import com.vortex.lifeline.util.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

const val DEFAULT_SERVER = "https://vortex-pgfo.onrender.com"

/** Login state kept in app-private storage. Only the token is stored, never the password. */
class CloudSession(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    var baseUrl: String
        get() = prefs.getString("baseUrl", DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) { prefs.edit().putString("baseUrl", v.trim().trimEnd('/')).apply() }
    var boxId: String
        get() = prefs.getString("boxId", "") ?: ""
        set(v) { prefs.edit().putString("boxId", v.trim()).apply() }
    var token: String?
        get() = prefs.getString("token", null)
        set(v) { prefs.edit().putString("token", v).apply() }
    var lastSync: Long
        get() = prefs.getLong("lastSync", 0L)
        set(v) { prefs.edit().putLong("lastSync", v).apply() }
    val signedIn get() = token != null && boxId.isNotBlank()
    fun signOut() { prefs.edit().remove("token").apply() }
}

sealed class SyncResult(val message: String) {
    class Ok(message: String) : SyncResult(message)
    class NotSignedIn(message: String) : SyncResult(message)
    class Offline(message: String) : SyncResult(message)
    class Error(message: String) : SyncResult(message)
}

private fun String.isoToDate(): String =
    runCatching { Instant.parse(this).atZone(ZoneId.systemDefault()).toLocalDate().toString() }.getOrDefault("")

private fun String.dateToIso(): String? =
    runCatching { LocalDate.parse(trim()).atStartOfDay(ZoneId.systemDefault()).toInstant().toString() }.getOrNull()

private fun JSONObject.str(key: String) = if (isNull(key)) "" else optString(key, "")

/** Server household -> local profile, keeping the fields that only live on the phone. */
fun Profile.withServer(h: JSONObject): Profile = copy(
    boxId = h.str("box_id").ifBlank { boxId },
    address = h.str("address"),
    floor = h.str("floor"),
    landmark = h.str("landmark"),
    boxLat = if (h.isNull("lat")) boxLat else h.optDouble("lat"),
    boxLon = if (h.isNull("lon")) boxLon else h.optDouble("lon"),
    contact1Name = h.str("contact1_name"), contact1Phone = h.str("contact1_phone"),
    contact2Name = h.str("contact2_name"), contact2Phone = h.str("contact2_phone"),
    dependency = h.str("dependency").ifBlank { "UNKNOWN" },
    canWalk = h.optBoolean("can_walk", false),
    backupHours = if (h.isNull("backup_hours")) "" else h.optDouble("backup_hours").let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() },
    nextDialysisDue = h.str("next_dialysis_due").isoToDate(),
    consent = h.optBoolean("consent", false),
    serverUpdatedAt = h.str("updated_at"),
    dirty = false,
)

/** Local profile -> the fields PATCH /api/households/:boxId accepts. */
fun Profile.toServerFields(): JSONObject = JSONObject().apply {
    put("address", address); put("floor", floor); put("landmark", landmark)
    boxLat?.let { put("lat", it) }; boxLon?.let { put("lon", it) }
    put("contact1_name", contact1Name); put("contact1_phone", contact1Phone)
    put("contact2_name", contact2Name); put("contact2_phone", contact2Phone)
    put("dependency", dependency); put("can_walk", canWalk)
    backupHours.trim().toDoubleOrNull()?.let { put("backup_hours", it) }
    nextDialysisDue.dateToIso()?.let { put("next_dialysis_due", it) }
    put("consent", consent)
}

/** True when two profiles differ in a field that is synced to the server. */
fun Profile.syncedFieldsDiffer(o: Profile) = toServerFields().toString() != o.toServerFields().toString()

class SyncRepository(private val ctx: Context, private val db: AppDatabase) {
    private val session = CloudSession(ctx)

    suspend fun sync(): SyncResult {
        val token = session.token
        if (token == null || session.boxId.isBlank()) return SyncResult.NotSignedIn(ctx.tr(R.string.sync_signin))
        val api = Api(session.baseUrl, token)
        val boxId = session.boxId
        return try {
            val local = db.profileDao().get() ?: Profile(boxId = boxId)
            val server = api.household(boxId)
            var note = ctx.tr(R.string.sync_ok)
            val merged = if (local.dirty) {
                // Local edits are pushed and win. If a responder changed the record since our
                // last sync, say so, because their edit is replaced.
                val serverMoved = local.serverUpdatedAt.isNotEmpty() && server.str("updated_at") != local.serverUpdatedAt
                if (serverMoved) note = ctx.tr(R.string.sync_ok_conflict)
                local.withServer(api.patchHousehold(boxId, local.toServerFields()))
            } else {
                local.withServer(server)
            }
            db.profileDao().save(merged)
            db.alertDao().replaceAll(parseAlerts(api.alerts()))
            session.lastSync = System.currentTimeMillis()
            SyncResult.Ok(note)
        } catch (e: ApiException) {
            when (e.status) {
                401 -> { session.signOut(); SyncResult.NotSignedIn(ctx.tr(R.string.sync_expired)) }
                404 -> SyncResult.Error(ctx.tr(R.string.sync_not_registered))
                else -> SyncResult.Error(e.message ?: ctx.tr(R.string.sync_server_error))
            }
        } catch (_: IOException) {
            SyncResult.Offline(ctx.tr(R.string.sync_offline))
        }
    }

    private fun parseAlerts(arr: JSONArray): List<CachedAlert> = (0 until arr.length()).map { i ->
        val a = arr.getJSONObject(i)
        val assigned = a.optJSONArray("assignments") ?: JSONArray()
        CachedAlert(
            id = a.getLong("id"),
            event = a.str("event"),
            status = a.str("status"),
            receivedAt = a.str("received_at"),
            route = a.str("route"),
            withdrawn = a.optBoolean("withdrawn", false),
            assignments = (0 until assigned.length()).joinToString(", ") {
                val x = assigned.getJSONObject(it); "${x.str("resource")} (${x.str("status")})"
            },
        )
    }

    companion object {
        /** Re-checks the server every 15 minutes while any network is available. */
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "cloud-sync", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
        fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork("cloud-sync")
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        SyncRepository(applicationContext, AppDatabase.get(applicationContext)).sync()
        return Result.success()
    }
}
