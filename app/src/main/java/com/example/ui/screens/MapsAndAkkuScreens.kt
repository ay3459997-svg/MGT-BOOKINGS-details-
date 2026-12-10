package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.AppLanguage
import com.example.core.bi
import com.example.data.remote.GeoSearchResult
import com.example.data.remote.RoadRouteResult
import com.example.data.remote.RoutePoint
import com.example.ui.components.OsmMapContainer
import com.example.ui.theme.RoyalCobalt
import kotlinx.coroutines.launch

@Composable
fun MapsExplorerScreen(
    lang: AppLanguage,
    onSearchAddress: suspend (String) -> Result<List<GeoSearchResult>>,
    onReverseGeocode: suspend (Double, Double) -> Result<String>,
    onCalculateRoute: suspend (List<RoutePoint>) -> Result<RoadRouteResult>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GeoSearchResult>>(emptyList()) }
    var pickup by remember { mutableStateOf<RoutePoint?>(null) }
    var destination by remember { mutableStateOf<RoutePoint?>(null) }
    var stops by remember { mutableStateOf<List<RoutePoint>>(emptyList()) }
    var routeLine by remember { mutableStateOf<List<RoutePoint>>(emptyList()) }
    var center by remember { mutableStateOf(RoutePoint(28.6139, 77.2090)) }
    var mode by remember { mutableStateOf("PICKUP") } // PICKUP, DROP, STOP
    var pickupLabel by remember { mutableStateOf("") }
    var dropLabel by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf(bi(lang, "Search an address or tap the OpenStreetMap canvas to set points.", "पता खोजें या मैप पर टैप करके बिंदु चुनें।")) }

    fun recomputeRoute() {
        val p = pickup ?: return
        val d = destination ?: return
        scope.launch {
            onCalculateRoute(listOf(p) + stops + d).fold(
                onSuccess = { res ->
                    routeLine = res.polylinePoints
                    statusBanner = "Road Route: ${res.distanceKm} KM (~${res.durationMinutes} min via OSRM)"
                },
                onFailure = { statusBanner = it.message ?: "OSRM unavailable" }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun centerOnGps() {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val loc = listOfNotNull(
            lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER),
            lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
            lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
        ).maxByOrNull { it.time }
        if (loc != null) {
            val pt = RoutePoint(loc.latitude, loc.longitude)
            center = pt
            pickup = pt
            scope.launch {
                pickupLabel = onReverseGeocode(loc.latitude, loc.longitude).getOrElse { "%.4f, %.4f".format(loc.latitude, loc.longitude) }
            }
            recomputeRoute()
        } else {
            statusBanner = "Current GPS location unavailable."
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) centerOnGps()
    }

    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(bi(lang, "Search India address (Nominatim)...", "पता खोजें (Nominatim)...")) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                scope.launch {
                    onSearchAddress(searchQuery).fold(
                        onSuccess = { results = it },
                        onFailure = { statusBanner = it.message ?: "Search failed" }
                    )
                }
            }) { Icon(Icons.Default.Search, contentDescription = "Search") }
            FilledTonalIconButton(onClick = {
                val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (ok) centerOnGps()
                else permLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }) { Icon(Icons.Default.MyLocation, contentDescription = "My Location") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == "PICKUP", onClick = { mode = "PICKUP" }, label = { Text("Pickup Pin") })
            FilterChip(selected = mode == "DROP", onClick = { mode = "DROP" }, label = { Text("Drop Pin") })
            FilterChip(selected = mode == "STOP", onClick = { mode = "STOP" }, label = { Text("+ Stop") })
            if (stops.isNotEmpty() || destination != null) {
                TextButton(onClick = {
                    pickup = null; destination = null; stops = emptyList(); routeLine = emptyList(); pickupLabel = ""; dropLabel = ""
                }) { Text("Clear") }
            }
        }

        if (results.isNotEmpty()) {
            ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(6.dp)) {
                    results.take(4).forEach { r ->
                        TextButton(onClick = {
                            val pt = RoutePoint(r.lat, r.lng)
                            center = pt
                            when (mode) {
                                "PICKUP" -> { pickup = pt; pickupLabel = r.shortName }
                                "DROP" -> { destination = pt; dropLabel = r.shortName }
                                else -> stops = stops + pt
                            }
                            results = emptyList()
                            recomputeRoute()
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("📍 ${r.displayName}", maxLines = 1, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        OsmMapContainer(
            pickup = pickup,
            destination = destination,
            stops = stops,
            routePolyline = routeLine,
            centerPoint = center,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onMapTap = { lat, lng ->
                val pt = RoutePoint(lat, lng)
                center = pt
                scope.launch {
                    val label = onReverseGeocode(lat, lng).getOrElse { "%.4f, %.4f".format(lat, lng) }
                    when (mode) {
                        "PICKUP" -> { pickup = pt; pickupLabel = label }
                        "DROP" -> { destination = pt; dropLabel = label }
                        else -> stops = stops + pt
                    }
                    recomputeRoute()
                }
            }
        )

        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(statusBanner, fontWeight = FontWeight.SemiBold, color = RoyalCobalt)
                if (pickupLabel.isNotBlank()) Text("Pickup: $pickupLabel", style = MaterialTheme.typography.bodySmall)
                if (dropLabel.isNotBlank()) Text("Drop: $dropLabel", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(54.dp))
    }
}
