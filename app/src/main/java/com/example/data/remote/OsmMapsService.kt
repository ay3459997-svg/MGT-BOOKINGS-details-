package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeoSearchResult(
    val displayName: String,
    val shortName: String,
    val lat: Double,
    val lng: Double
)

data class RoutePoint(
    val lat: Double,
    val lng: Double
)

data class RoadRouteResult(
    val distanceKm: Double,
    val durationMinutes: Int,
    val polylinePoints: List<RoutePoint>,
    val providerUsed: String
)

/**
 * OpenStreetMap integration via configurable Nominatim (geocoding) and OSRM (road routing).
 * Respects OpenStreetMap usage policy with explicit User-Agent and never substitutes straight-line
 * distance as road distance.
 */
class OsmMapsService {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val userAgent = "MGTravelsAndroid/1.0 (CarBookingManagement)"

    suspend fun searchAddress(
        query: String,
        nominatimBaseUrl: String = "https://nominatim.openstreetmap.org"
    ): Result<List<GeoSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@runCatching emptyList()
            val base = nominatimBaseUrl.trim().trimEnd('/')
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "$base/search?q=$encoded&format=json&addressdetails=1&limit=7&countrycodes=in"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Geocoding unavailable (${resp.code}). You may enter address manually.")
                }
                val arr = JSONArray(body)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val display = obj.optString("display_name")
                        val short = display.split(",").take(3).joinToString(", ").trim()
                        add(
                            GeoSearchResult(
                                displayName = display,
                                shortName = short.ifBlank { display },
                                lat = obj.optString("lat").toDoubleOrNull() ?: 0.0,
                                lng = obj.optString("lon").toDoubleOrNull() ?: 0.0
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun reverseGeocode(
        lat: Double,
        lng: Double,
        nominatimBaseUrl: String = "https://nominatim.openstreetmap.org"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = nominatimBaseUrl.trim().trimEnd('/')
            val url = "$base/reverse?lat=$lat&lon=$lng&format=json"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", userAgent)
                .addHeader("Accept", "application/json")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Reverse geocoding unavailable (${resp.code})")
                }
                val obj = JSONObject(body)
                obj.optString("display_name").ifBlank { "%.5f, %.5f".format(lat, lng) }
            }
        }
    }

    suspend fun calculateRoadRoute(
        waypoints: List<RoutePoint>,
        osrmBaseUrl: String = "https://router.project-osrm.org"
    ): Result<RoadRouteResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (waypoints.size < 2) {
                throw IllegalArgumentException("At least pickup and destination coordinates are required.")
            }
            val base = osrmBaseUrl.trim().trimEnd('/')
            val coords = waypoints.joinToString(";") { "${it.lng},${it.lat}" }
            val url = "$base/route/v1/driving/$coords?overview=full&geometries=geojson"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", userAgent)
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Road routing service unavailable (${resp.code}). Enter total kilometres manually.")
                }
                val json = JSONObject(body)
                if (json.optString("code") != "Ok") {
                    throw IllegalStateException("No drivable road route found (${json.optString("code")}).")
                }
                val route = json.getJSONArray("routes").getJSONObject(0)
                val distKm = (route.optDouble("distance", 0.0) / 1000.0)
                val durationMin = (route.optDouble("duration", 0.0) / 60.0).toInt()
                val coordsArr = route.getJSONObject("geometry").getJSONArray("coordinates")
                val points = buildList {
                    for (i in 0 until coordsArr.length()) {
                        val pt = coordsArr.getJSONArray(i)
                        add(RoutePoint(lat = pt.getDouble(1), lng = pt.getDouble(0)))
                    }
                }
                RoadRouteResult(
                    distanceKm = kotlin.math.round(distKm * 10.0) / 10.0,
                    durationMinutes = durationMin,
                    polylinePoints = points,
                    providerUsed = base
                )
            }
        }
    }
}
