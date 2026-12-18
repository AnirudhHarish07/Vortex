package com.vortex.lifeline.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class RoutePoint(val lat: Double, val lon: Double)

data class Route(
    val points: List<RoutePoint>,
    val distanceM: Double,
    val durationS: Double,
    val destName: String,
    val destLat: Double,
    val destLon: Double,
    /** True when this is the last saved route, shown because the server could not be reached. */
    val fromCache: Boolean = false,
)

/**
 * Walking route from an OSRM-compatible server (default: the public FOSSGIS "routed-foot" service,
 * which is meant for light use; point it at your own OSRM on the responder laptop for real use).
 * The last route is saved on the phone so it can still be shown with no connection. Fully offline
 * routing would need a routing engine and map extract on the phone, which this does not include.
 */
object Routing {
    const val DEFAULT_SERVER = "https://routing.openstreetmap.de/routed-foot"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("routing", Context.MODE_PRIVATE)

    fun server(ctx: Context): String = prefs(ctx).getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER

    fun setServer(ctx: Context, url: String) {
        prefs(ctx).edit().putString("server", url.trim().trimEnd('/')).apply()
    }

    /** Fetches a route, or null when the server cannot be reached or finds no route. */
    suspend fun fetch(
        ctx: Context, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, name: String,
    ): Route? = withContext(Dispatchers.IO) {
        val base = server(ctx)
        val url = "$base/route/v1/foot/$fromLon,$fromLat;$toLon,$toLat?overview=full&geometries=geojson"
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", "LifeLine-Android/0.1")
            val text = try {
                if (conn.responseCode !in 200..299) return@withContext null
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val root = JSONObject(text)
            if (root.optString("code") != "Ok") return@withContext null
            val r = root.getJSONArray("routes").getJSONObject(0)
            val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = (0 until coords.length()).map { i ->
                val c = coords.getJSONArray(i); RoutePoint(c.getDouble(1), c.getDouble(0))
            }
            val route = Route(pts, r.getDouble("distance"), r.getDouble("duration"), name, toLat, toLon)
            save(ctx, route)
            route
        } catch (_: Exception) {
            null
        }
    }

    /** The saved route, if it leads to the same destination. */
    fun cached(ctx: Context, toLat: Double, toLon: Double): Route? = try {
        val o = JSONObject(prefs(ctx).getString("last", null) ?: return null)
        if (Math.abs(o.getDouble("lat") - toLat) > 1e-5 || Math.abs(o.getDouble("lon") - toLon) > 1e-5) null
        else {
            val a = o.getJSONArray("pts")
            Route(
                (0 until a.length()).map { i -> a.getJSONArray(i).let { RoutePoint(it.getDouble(0), it.getDouble(1)) } },
                o.getDouble("dist"), o.getDouble("dur"), o.getString("name"), toLat, toLon, fromCache = true,
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun save(ctx: Context, r: Route) {
        // Keep the stored route small: at most ~500 points.
        val step = (r.points.size / 500).coerceAtLeast(1)
        val arr = JSONArray()
        r.points.filterIndexed { i, _ -> i % step == 0 || i == r.points.lastIndex }
            .forEach { arr.put(JSONArray().put(it.lat).put(it.lon)) }
        val o = JSONObject().put("name", r.destName).put("lat", r.destLat).put("lon", r.destLon)
            .put("dist", r.distanceM).put("dur", r.durationS).put("pts", arr)
        prefs(ctx).edit().putString("last", o.toString()).apply()
    }
}
