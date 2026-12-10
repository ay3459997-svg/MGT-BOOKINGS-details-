package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.AppLanguage
import com.example.core.bi
import com.example.data.remote.GeoSearchResult
import com.example.data.remote.RoadRouteResult
import com.example.data.remote.RoutePoint
import com.example.domain.AkkuChatMessage
import com.example.domain.AkkuPendingAction
import com.example.ui.components.OsmMapContainer
import com.example.ui.theme.BrightAzure
import com.example.ui.theme.RoyalCobalt
import com.example.ui.theme.SoftBlueBg
import com.google.android.gms.location.LocationServices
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
        LocationServices.getFusedLocationProviderClient(context).lastLocation.addOnSuccessListener { loc ->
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

@Composable
fun AkkuChatScreen(
    messages: List<AkkuChatMessage>,
    loading: Boolean,
    voiceReplyEnabled: Boolean,
    lang: AppLanguage,
    onSendMessage: (String) -> Unit,
    onConfirmAction: (String, AkkuPendingAction) -> Unit,
    onToggleVoiceReply: () -> Unit,
    onClearChat: () -> Unit,
    onNavigate: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                onSendMessage(spoken)
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(Modifier.fillMaxSize().padding(14.dp)) {
        // AKKU Header
        ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.size(42.dp).clip(CircleShape).background(SoftBlueBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "AKKU", tint = RoyalCobalt)
                }
                Column(Modifier.weight(1f)) {
                    Text("AKKU • MG TRAVELS AI", fontWeight = FontWeight.Bold)
                    Text(
                        bi(lang, "Grounded in your live account records", "आपके लाइव खाता डेटा पर आधारित"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onToggleVoiceReply) {
                    Icon(
                        if (voiceReplyEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                        contentDescription = "Toggle voice response",
                        tint = if (voiceReplyEnabled) RoyalCobalt else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onClearChat) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear chat")
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick Prompt Suggestions
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val prompts = if (lang == AppLanguage.HI) {
                listOf("आज की बुकिंग बताओ", "कुल राजस्व और बकाया", "उपलब्ध ड्राइवर और वाहन", "दैनिक Excel रिपोर्ट बनाओ")
            } else {
                listOf("Upcoming journeys", "Total revenue & pending", "Available drivers & vehicles", "Summarize daily activity", "Sync & backup status", "Generate daily Excel report")
            }
            prompts.forEach { p ->
                SuggestionChip(onClick = { onSendMessage(p) }, label = { Text(p) })
            }
        }

        Spacer(Modifier.height(8.dp))

        // Chat List
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            bi(
                                lang,
                                "Hi! I am AKKU. Ask me to search bookings by ID or customer, check pending payments, find available drivers/vehicles, explain analytics, draft WhatsApp messages, or prepare Excel reports & PDF receipts.",
                                "नमस्ते! मैं AKKU हूँ। मुझसे बुकिंग खोजने, बकाया भुगतान देखने, उपलब्ध ड्राइवर/वाहन ढूँढने, WhatsApp संदेश तैयार करने या Excel/PDF रिपोर्ट बनाने को कहें।"
                            ),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isUser = msg.sender == "USER"
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                ) {
                    Surface(
                        color = if (isUser) RoyalCobalt else MaterialTheme.colorScheme.surface,
                        contentColor = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface,
                        tonalElevation = if (isUser) 0.dp else 2.dp,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.widthIn(max = 340.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(msg.text, style = MaterialTheme.typography.bodyMedium)
                            msg.suggestedRoute?.let { route ->
                                OutlinedButton(onClick = { onNavigate(route) }) {
                                    Text("Open $route")
                                }
                            }
                            msg.pendingAction?.let { act ->
                                Surface(color = SoftBlueBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(act.title, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                                        Text(act.description, style = MaterialTheme.typography.bodySmall, color = Color(0xFF334155))
                                        Button(onClick = { onConfirmAction(msg.id, act) }) {
                                            Text(bi(lang, "Confirm & Execute", "पुष्टि करें और चलाएं"))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(bi(lang, "AKKU is checking your records...", "AKKU आपके रिकॉर्ड देख रहा है..."), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Input Bar + Voice Mic
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(bi(lang, "Ask AKKU anything...", "AKKU से कुछ भी पूछें...")) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f).testTag("akku_input")
            )
            IconButton(onClick = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == AppLanguage.HI) "hi-IN" else "en-IN")
                }
                runCatching { speechLauncher.launch(intent) }
            }) {
                Icon(Icons.Default.Mic, contentDescription = "Voice Input", tint = BrightAzure)
            }
            FloatingActionButton(
                onClick = {
                    val txt = input
                    input = ""
                    onSendMessage(txt)
                },
                containerColor = RoyalCobalt,
                contentColor = Color.White,
                modifier = Modifier.size(48.dp).testTag("akku_send_button")
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send to AKKU")
            }
        }
        Spacer(Modifier.height(54.dp))
    }
}
