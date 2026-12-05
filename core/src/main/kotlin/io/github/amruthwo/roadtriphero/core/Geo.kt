// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLng(val lat: Double, val lon: Double)

object Geo {
    private const val EARTH_M = 6_371_000.0

    fun distanceMeters(a: LatLng, b: LatLng): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Decodes a Google/OSRM encoded polyline (precision 5 by default). */
    fun decodePolyline(encoded: String, precision: Int = 5): List<LatLng> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLng>()
        var i = 0; var lat = 0L; var lon = 0L
        fun next(): Long {
            var result = 0L; var shift = 0
            while (true) {
                val b = encoded[i++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        }
        while (i < encoded.length) {
            lat += next(); lon += next()
            out += LatLng(lat / factor, lon / factor)
        }
        return out
    }

    /** Straight-line fallback: roads are on average about 25% longer than the crow flies. */
    const val ROAD_FACTOR = 1.25
}

/** A driving route, with where along it a position is. */
class Route(val points: List<LatLng>, val totalMeters: Double, val totalSeconds: Double) {
    private val cumulative = DoubleArray(points.size).also { c ->
        for (k in 1 until points.size) c[k] = c[k - 1] + Geo.distanceMeters(points[k - 1], points[k])
    }
    private val geometryMeters = cumulative.lastOrNull() ?: 0.0

    /** Where [p] is along the route: metres travelled, and how far off the route it is. */
    data class Fix(val alongMeters: Double, val offRouteMeters: Double, val segment: Int)

    fun locate(p: LatLng): Fix {
        if (points.size < 2) return Fix(0.0, points.firstOrNull()?.let { Geo.distanceMeters(it, p) } ?: 0.0, 0)
        var best = Fix(0.0, Double.MAX_VALUE, 0)
        val kx = cos(Math.toRadians(p.lat)) * 111_320.0 // metres per degree of longitude here
        val ky = 110_574.0
        for (k in 0 until points.size - 1) {
            val a = points[k]; val b = points[k + 1]
            val ax = (a.lon - p.lon) * kx; val ay = (a.lat - p.lat) * ky
            val bx = (b.lon - p.lon) * kx; val by = (b.lat - p.lat) * ky
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val cx = ax + t * dx; val cy = ay + t * dy
            val d = sqrt(cx * cx + cy * cy)
            if (d < best.offRouteMeters) best = Fix(cumulative[k] + t * (cumulative[k + 1] - cumulative[k]), d, k)
        }
        return best
    }

    /** Remaining distance (using the router's total, which is more exact than the simplified geometry) and time. */
    fun remaining(fix: Fix): Pair<Double, Long> {
        val fractionLeft = if (geometryMeters > 0) (1 - fix.alongMeters / geometryMeters).coerceIn(0.0, 1.0) else 1.0
        return totalMeters * fractionLeft to (totalSeconds * fractionLeft).roundToLong()
    }

    fun progress(fix: Fix): Float = if (geometryMeters > 0) (fix.alongMeters / geometryMeters).toFloat().coerceIn(0f, 1f) else 0f
}

/** Friendly text for distances and durations, for kids. */
object TripText {
    fun distance(meters: Double, miles: Boolean): String {
        val v = if (miles) meters / 1609.344 else meters / 1000
        val unit = if (miles) "mile" else "km"
        return when {
            v < 0.2 -> "almost there"
            v < 10 -> "${"%.1f".format(v)} ${if (miles) "miles" else unit}"
            else -> "${v.roundToLong()} ${if (miles) "miles" else unit}"
        }
    }

    fun duration(seconds: Long): String {
        val m = (seconds + 59) / 60
        return when {
            m <= 1 -> "about a minute"
            m < 60 -> "about $m minutes"
            else -> {
                val h = m / 60; val r = (m % 60) / 5 * 5
                val hs = if (h == 1L) "1 hour" else "$h hours"
                if (r == 0L) "about $hs" else "about $hs $r min"
            }
        }
    }
}
