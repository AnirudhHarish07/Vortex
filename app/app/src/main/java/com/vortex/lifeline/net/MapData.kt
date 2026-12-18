package com.vortex.lifeline.net

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vortex.lifeline.data.AppDatabase
import com.vortex.lifeline.data.Hazard
import com.vortex.lifeline.data.Place
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import java.util.concurrent.TimeUnit

fun parsePlaces(arr: JSONArray): List<Place> = (0 until arr.length()).mapNotNull { i ->
    val o = arr.getJSONObject(i)
    if (o.isNull("name") || o.isNull("lat") || o.isNull("lon")) null
    else Place(name = o.getString("name"), type = o.optString("type", "NGO"), lat = o.getDouble("lat"), lon = o.getDouble("lon"), phone = o.optString("phone", ""))
}

fun parseHazards(arr: JSONArray): List<Hazard> = (0 until arr.length()).map { i ->
    val o = arr.getJSONObject(i)
    Hazard(
        id = o.getLong("id"), kind = o.optString("kind", "OTHER"), title = o.optString("title", ""),
        note = o.optString("note", ""), lat = o.getDouble("lat"), lon = o.getDouble("lon"),
        radiusM = o.getInt("radius_m"), updatedAt = o.optString("updated_at", ""),
    )
}

/**
 * Help locations come bundled with the app (assets/places.json, an OpenStreetMap export made by
 * backend/scripts/import-osm-places.js) so the map is useful on first launch with no network.
 * When the server has its own list, that replaces the bundled one.
 */
class MapDataRepository(private val ctx: Context, private val db: AppDatabase) {
    private val prefs = ctx.applicationContext.getSharedPreferences("mapdata", Context.MODE_PRIVATE)

    suspend fun seedIfEmpty() {
        if (db.placeDao().count() > 0) return
        runCatching {
            val text = ctx.assets.open("places.json").bufferedReader().use { it.readText() }
            db.placeDao().insertAll(parsePlaces(JSONArray(text)))
        }
    }

    /** Returns true when the server was reached. Safe to call often: places refresh at most daily. */
    suspend fun refresh(force: Boolean = false): Boolean = try {
        val api = Api(CloudSession(ctx).baseUrl)
        db.hazardDao().replaceAll(parseHazards(api.hazards()))
        val due = System.currentTimeMillis() - prefs.getLong("placesAt", 0L) > TimeUnit.HOURS.toMillis(24)
        if (force || due) {
            val fresh = parsePlaces(api.places())
            // An empty server list means "not imported yet": keep the bundled data.
            if (fresh.isNotEmpty()) {
                db.placeDao().replaceAll(fresh)
                prefs.edit().putLong("placesAt", System.currentTimeMillis()).apply()
            }
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "map-data", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<MapDataWorker>(30, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}

class MapDataWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        MapDataRepository(applicationContext, AppDatabase.get(applicationContext)).refresh()
        return Result.success()
    }
}
