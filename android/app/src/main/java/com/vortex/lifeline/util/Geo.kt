package com.vortex.lifeline.util

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    private const val EARTH_KM = 6371.0
    private fun rad(d: Double) = Math.toRadians(d)

    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = rad(lat2 - lat1)
        val dLon = rad(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_KM * asin(sqrt(a))
    }

    /** Initial bearing from point 1 to point 2, degrees clockwise from north. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLon = rad(lon2 - lon1)
        val y = sin(dLon) * cos(rad(lat2))
        val x = cos(rad(lat1)) * sin(rad(lat2)) - sin(rad(lat1)) * cos(rad(lat2)) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    fun compass(deg: Double): String =
        arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg + 22.5) / 45).toInt()) % 8]

    fun format(km: Double): String =
        if (km < 1) "${(km * 1000).roundToInt()} m" else "%.1f km".format(km)

    /** Cheap rectangle used to pre-filter the places table before exact distances. */
    fun box(lat: Double, lon: Double, radiusKm: Double): DoubleArray {
        val dLat = radiusKm / 111.0
        val dLon = radiusKm / (111.0 * cos(rad(lat)).coerceAtLeast(0.01))
        return doubleArrayOf(lat - dLat, lat + dLat, lon - dLon, lon + dLon)
    }
}
