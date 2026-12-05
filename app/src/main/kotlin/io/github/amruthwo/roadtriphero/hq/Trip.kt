// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.util.Log
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.Geo
import io.github.amruthwo.roadtriphero.core.LatLng
import io.github.amruthwo.roadtriphero.core.Route
import io.github.amruthwo.roadtriphero.core.TripInfo
import io.github.amruthwo.roadtriphero.core.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs

/**
 * "Are we there yet?" on HQ. The destination comes from a search (OpenStreetMap Nominatim) or a place
 * shared from a map app. One route request (OSRM, OpenStreetMap data) when the trip starts, then GPS
 * progress along it, all on the phone. Only remaining distance/time is sent to tablets.
 * With no internet: straight-line distance × 1.25 at a typical highway pace.
 */
object Trip {
    private const val TAG = "RTH-Trip"
    private const val USER_AGENT = "RoadTripHero/${BuildConfig.VERSION_NAME} (+https://github.com/amruthwo/RoadTripHero)"
    private const val NOMINATIM = "https://nominatim.openstreetmap.org"
    private const val OSRM = "https://router.project-osrm.org"
    /** Straight-line fallback pace: ~80 km/h, a mix of highway and towns. */
    private const val FALLBACK_SPEED_MPS = 22.0
    private const val OFF_ROUTE_M = 1_000.0
    private const val REROUTE_GAP_MS = 3 * 60_000L

    @Serializable
    data class Place(val name: String, val lat: Double, val lon: Double, val detail: String = "") {
        val latLng get() = LatLng(lat, lon)
    }

    @Serializable
    data class SavedRoute(val polyline: String, val meters: Double, val seconds: Double)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _destination = MutableStateFlow<Place?>(null)
    val destination: StateFlow<Place?> = _destination

    private val _info = MutableStateFlow(TripInfo())
    val info: StateFlow<TripInfo> = _info

    /** A short note for HQ's screen: "Getting the route…", "No internet: straight-line estimate", etc. */
    private val _note = MutableStateFlow("")
    val note: StateFlow<String> = _note

    @Volatile private var route: Route? = null
    @Volatile private var here: LatLng? = null
    @Volatile private var routing = false
    @Volatile private var lastRouteAttempt = 0L
    private var offRouteCount = 0
    private var lastSent: TripInfo? = null

    val useMiles: Boolean get() = Locale.getDefault().country.uppercase() in setOf("US", "GB", "LR", "MM")

    fun load() {
        _destination.value = Prefs.tripDestination
        route = Prefs.tripRoute?.let { Route(Geo.decodePolyline(it.polyline), it.meters, it.seconds) }
        publish(force = true)
    }

    fun setDestination(place: Place) {
        _destination.value = place
        Prefs.tripDestination = place
        Prefs.tripRoute = null
        Prefs.tripStartMeters = 0f
        route = null
        offRouteCount = 0
        lastRouteAttempt = 0
        _note.value = if (here == null) "Waiting for GPS…" else ""
        here?.let { requestRoute(it) }
        publish(force = true)
    }

    fun end() {
        _destination.value = null
        Prefs.tripDestination = null
        Prefs.tripRoute = null
        route = null
        _note.value = ""
        publish(force = true)
    }

    /** From HqService's location listener. */
    fun onLocation(lat: Double, lon: Double) {
        val p = LatLng(lat, lon)
        here = p
        val dest = _destination.value ?: return
        if (Prefs.tripStartMeters <= 0f) Prefs.tripStartMeters = Geo.distanceMeters(p, dest.latLng).toFloat()
        val r = route
        if (r == null) {
            // Try for a route now and then (we may have had no signal); a straight line meanwhile.
            if (System.currentTimeMillis() - lastRouteAttempt > REROUTE_GAP_MS) requestRoute(p)
        } else {
            val fix = r.locate(p)
            offRouteCount = if (fix.offRouteMeters > OFF_ROUTE_M) offRouteCount + 1 else 0
            // Took a different road (or a detour): get a fresh route from here, at most every few minutes.
            if (offRouteCount >= 3 && System.currentTimeMillis() - lastRouteAttempt > REROUTE_GAP_MS) requestRoute(p)
        }
        publish()
    }

    private fun publish(force: Boolean = false) {
        val dest = _destination.value
        val info = if (dest == null) TripInfo() else {
            val p = here
            val r = route
            when {
                p == null -> TripInfo(active = true, destination = dest.name, waitingForGps = true, useMiles = useMiles)
                r != null && offRouteCount < 3 -> {
                    val fix = r.locate(p)
                    val (m, s) = r.remaining(fix)
                    TripInfo(true, dest.name, m, s, r.progress(fix), estimated = false, useMiles = useMiles)
                }
                else -> {
                    val m = Geo.distanceMeters(p, dest.latLng) * Geo.ROAD_FACTOR
                    val start = Prefs.tripStartMeters * Geo.ROAD_FACTOR
                    val prog = if (start > 0) (1 - m / start).toFloat().coerceIn(0f, 1f) else 0f
                    TripInfo(true, dest.name, m, (m / FALLBACK_SPEED_MPS).toLong(), prog, estimated = true, useMiles = useMiles)
                }
            }
        }
        _info.value = info
        // Tablets only need an update when something they'd show changes (or the trip starts/ends).
        val prev = lastSent
        val changed = force || prev == null || prev.active != info.active || prev.waitingForGps != info.waitingForGps ||
            prev.estimated != info.estimated || prev.destination != info.destination ||
            abs(prev.remainingSeconds - info.remainingSeconds) >= 30 || abs(prev.remainingMeters - info.remainingMeters) >= 250
        if (changed) {
            lastSent = info
            Hq.sendToAll(info)
        }
    }

    // ------------------------------------------------------------------ places shared from map apps

    sealed interface Share {
        data object Finding : Share
        data class Found(val place: Place) : Share
        data object NotFound : Share
    }

    /** A place shared into the app, waiting for HQ to confirm it. */
    val pendingShare = MutableStateFlow<Share?>(null)

    fun handleShared(text: String) {
        pendingShare.value = Share.Finding
        scope.launch {
            val place = runCatching { fromShared(text) }.onFailure { Log.i(TAG, "shared place: $it") }.getOrNull()
            pendingShare.value = place?.let { Share.Found(it) } ?: Share.NotFound
        }
    }

    // ------------------------------------------------------------------ routing

    @Serializable private data class OsrmResponse(val code: String, val routes: List<OsrmRoute> = emptyList())
    @Serializable private data class OsrmRoute(val distance: Double, val duration: Double, val geometry: String)

    private fun requestRoute(from: LatLng) {
        val dest = _destination.value ?: return
        if (routing) return
        routing = true
        lastRouteAttempt = System.currentTimeMillis()
        if (route == null) _note.value = "Getting the route…"
        scope.launch {
            try {
                val url = "$OSRM/route/v1/driving/${from.lon},${from.lat};${dest.lon},${dest.lat}?overview=full&geometries=polyline"
                val res = Wire.json.decodeFromString(OsrmResponse.serializer(), get(url))
                val r = res.routes.firstOrNull() ?: error("no route (${res.code})")
                if (_destination.value != dest) return@launch // changed meanwhile
                route = Route(Geo.decodePolyline(r.geometry), r.distance, r.duration)
                Prefs.tripRoute = SavedRoute(r.geometry, r.distance, r.duration)
                offRouteCount = 0
                _note.value = ""
                publish(force = true)
            } catch (e: Exception) {
                Log.i(TAG, "route failed: $e")
                if (route == null) _note.value = "No route yet (no internet?). Using a straight-line estimate."
            } finally {
                routing = false
            }
        }
    }

    // ------------------------------------------------------------------ finding places

    @Serializable private data class NominatimPlace(
        @SerialName("display_name") val displayName: String,
        val lat: String,
        val lon: String,
        val name: String = "",
    )

    /** Searches OpenStreetMap (Nominatim). One request per search; their policy forbids search-as-you-type. */
    suspend fun search(query: String): List<Place> = withContext(Dispatchers.IO) {
        val near = here?.let { "&viewbox=${it.lon - 3},${it.lat + 3},${it.lon + 3},${it.lat - 3}" } ?: ""
        val url = "$NOMINATIM/search?format=jsonv2&limit=8$near&q=${URLEncoder.encode(query, "UTF-8")}"
        Wire.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(NominatimPlace.serializer()), get(url)).map {
            val title = it.name.ifBlank { it.displayName.substringBefore(',') }
            Place(title, it.lat.toDouble(), it.lon.toDouble(), detail = it.displayName)
        }
    }

    /**
     * Makes sense of text shared from a map app: a geo: URI, a link with coordinates in it, a Google Maps
     * short link (followed to find the coordinates), or failing that, a place name or address to search for.
     */
    suspend fun fromShared(text: String): Place? = withContext(Dispatchers.IO) {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val urls = Regex("""(geo:\S+|https?://\S+)""").findAll(text).map { it.value }.toList()
        val nameLine = lines.firstOrNull { !it.startsWith("http") && !it.startsWith("geo:") }

        fun coordsIn(s: String): LatLng? {
            val d = URLDecoder.decode(s, "UTF-8")
            val patterns = listOf(
                Regex("""geo:(-?\d+\.\d+),(-?\d+\.\d+)"""),
                Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)"""),
                Regex("""[?&](?:q|query|daddr|destination|ll|center)=(-?\d+\.\d+),\s*(-?\d+\.\d+)"""),
                Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)"""),
                Regex("""[?&]lat=(-?\d+\.\d+).*?[?&]lon=(-?\d+\.\d+)"""),
                Regex("""(-?\d{1,2}\.\d{4,}),\s*(-?\d{1,3}\.\d{4,})"""),
            )
            for (re in patterns) re.find(d)?.let { m ->
                val lat = m.groupValues[1].toDouble(); val lon = m.groupValues[2].toDouble()
                if (abs(lat) <= 90 && abs(lon) <= 180 && !(lat == 0.0 && lon == 0.0)) return LatLng(lat, lon)
            }
            return null
        }
        fun nameIn(url: String): String? =
            Regex("""/place/([^/@]+)""").find(url)?.groupValues?.get(1)?.let { URLDecoder.decode(it, "UTF-8").replace('+', ' ') }
                ?: Regex("""geo:[^?]*\?q=[^(]*\(([^)]+)\)""").find(URLDecoder.decode(url, "UTF-8"))?.groupValues?.get(1)

        for (u in urls) {
            val full = if (u.startsWith("http") && coordsIn(u) == null) runCatching { followRedirects(u) }.getOrDefault(u) else u
            coordsIn(full)?.let { c -> return@withContext Place(nameLine ?: nameIn(full) ?: "Destination", c.lat, c.lon) }
            nameIn(full)?.let { n -> search(n).firstOrNull()?.let { return@withContext it } }
        }
        coordsIn(text)?.let { c -> return@withContext Place(nameLine ?: "Destination", c.lat, c.lon) }
        // Just an address or place name.
        val query = lines.filter { !it.startsWith("http") }.take(2).joinToString(", ")
        if (query.isNotBlank()) search(query).firstOrNull()?.let { return@withContext it.copy(name = nameLine ?: it.name) }
        null
    }

    private fun followRedirects(start: String): String {
        var url = URL(start)
        repeat(6) {
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.connectTimeout = 8_000; c.readTimeout = 8_000
            val code = c.responseCode
            val loc = c.getHeaderField("Location")
            c.disconnect()
            if (code !in 300..399 || loc == null) return url.toString()
            url = URL(url, loc)
        }
        return url.toString()
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag())
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
