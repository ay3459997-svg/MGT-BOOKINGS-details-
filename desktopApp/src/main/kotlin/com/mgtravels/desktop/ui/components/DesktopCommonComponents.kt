package com.mgtravels.desktop.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mgtravels.desktop.platform.DesktopPdfReceiptGenerator
import com.mgtravels.desktop.platform.DesktopPlatformServices
import com.mgtravels.desktop.platform.DesktopPreferencesState
import com.mgtravels.desktop.platform.WindowsPaths
import com.mgtravels.desktop.ui.theme.*
import com.mgtravels.shared.core.AppLanguage
import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.core.bi
import com.mgtravels.shared.model.SyncConflict
import com.mgtravels.shared.model.XlsxRestorePreview
import com.mgtravels.shared.remote.RoutePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.math.*

@Composable
fun MgLogoImage(
    modifier: Modifier = Modifier,
    contentDescription: String = "MG TRAVELS Logo"
) {
    val bitmap = remember {
        runCatching {
            val stream = MgLogoMarker::class.java.getResourceAsStream("/images/mg_travels_logo.png")
                ?: return@runCatching null
            val bytes = stream.use { it.readBytes() }
            SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(RoyalCobalt, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("MG", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

private object MgLogoMarker

@Composable
fun StatusBadge(label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun statusColorFor(status: String): Color = when (status) {
    "Confirmed", "Fully Received", "SUCCESSFUL", "UPLOADED", "SAVED_LOCAL", "Available" -> StatusConfirmed
    "Ongoing", "In Progress", "UPLOADING" -> StatusOngoing
    "Completed", "RESTORED" -> StatusCompleted
    "Cancelled", "FAILED", "FAILED_RETRY", "Maintenance" -> StatusCancelled
    else -> StatusPending
}

@Composable
fun KpiCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = MgShapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun DualBackupStatusRow(
    prefs: DesktopPreferencesState,
    lang: AppLanguage,
    onOpenBackups: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            onClick = onOpenBackups,
            modifier = Modifier.weight(1f),
            shape = MgShapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.FolderZip, contentDescription = null, tint = statusColorFor(prefs.localBackupStatus))
                Column(modifier = Modifier.weight(1f)) {
                    Text(bi(lang, "Local PC Backup (Documents)", "लोकल पीसी बैकअप"), style = MaterialTheme.typography.labelLarge)
                    Text(
                        prefs.localBackupMessage.ifBlank { "Documents/MG TRAVELS/Backups/" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusBadge(prefs.localBackupStatus, statusColorFor(prefs.localBackupStatus))
            }
        }
        Card(
            onClick = onOpenBackups,
            modifier = Modifier.weight(1f),
            shape = MgShapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.CloudUpload, contentDescription = null, tint = statusColorFor(prefs.cloudBackupStatus))
                Column(modifier = Modifier.weight(1f)) {
                    Text(bi(lang, "Appwrite Cloud Backup", "Appwrite क्लाउड बैकअप"), style = MaterialTheme.typography.labelLarge)
                    Text(
                        prefs.cloudBackupMessage.ifBlank { "MG-TRAVELS-EXCEL/ (${prefs.appwriteBucketId})" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusBadge(prefs.cloudBackupStatus, statusColorFor(prefs.cloudBackupStatus))
            }
        }
    }
}

private object OsmTileLoader {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val memoryCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 128
        }
    )

    suspend fun getTile(z: Int, x: Int, y: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val maxTiles = 1 shl z
        val wrappedX = ((x % maxTiles) + maxTiles) % maxTiles
        if (y < 0 || y >= maxTiles) return@withContext null
        val key = "$z/$wrappedX/$y"
        memoryCache[key]?.let { return@withContext it }

        val cacheFile = File(WindowsPaths.tileCacheDir(), "$z/${wrappedX}_$y.png")
        val bytes = if (cacheFile.exists() && cacheFile.length() > 0L) {
            runCatching { cacheFile.readBytes() }.getOrNull()
        } else {
            val req = Request.Builder()
                .url("https://tile.openstreetmap.org/$z/$wrappedX/$y.png")
                .addHeader("User-Agent", "MGTravelsDesktop/1.0 (CarBookingManagement)")
                .get()
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null
                    else resp.body?.bytes()?.also { data ->
                        cacheFile.parentFile?.mkdirs()
                        cacheFile.writeBytes(data)
                    }
                }
            }.getOrNull()
        }
        bytes?.let { raw ->
            runCatching {
                SkiaImage.makeFromEncoded(raw).toComposeImageBitmap().also { bmp ->
                    memoryCache[key] = bmp
                }
            }.getOrNull()
        }
    }
}

@Composable
fun DesktopOsmMapCanvas(
    center: RoutePoint,
    pickup: RoutePoint?,
    destination: RoutePoint?,
    stops: List<RoutePoint>,
    routeLine: List<RoutePoint>,
    modifier: Modifier = Modifier,
    onMapClick: (RoutePoint) -> Unit = {}
) {
    var zoom by remember { mutableStateOf(6) }
    var viewCenter by remember(center) { mutableStateOf(center) }
    var tileTick by remember { mutableStateOf(0) }
    val loadedTiles = remember { mutableStateMapOf<String, ImageBitmap?>() }
    val scope = rememberCoroutineScope()

    fun latLngToWorldPixel(lat: Double, lng: Double, z: Int): Pair<Double, Double> {
        val n = (1 shl z) * 256.0
        val x = (lng + 180.0) / 360.0 * n
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        return x to y
    }

    fun worldPixelToLatLng(px: Double, py: Double, z: Int): RoutePoint {
        val n = (1 shl z) * 256.0
        val lng = px / n * 360.0 - 180.0
        val latRad = atan(sinh(PI * (1.0 - 2.0 * py / n)))
        return RoutePoint(Math.toDegrees(latRad), lng)
    }

    Box(
        modifier = modifier
            .clip(MgShapes.medium)
            .background(Color(0xFFE5ECF4))
            .border(1.dp, MaterialTheme.colorScheme.outline, MgShapes.medium)
    ) {
        var canvasWidth by remember { mutableStateOf(600f) }
        var canvasHeight by remember { mutableStateOf(400f) }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(zoom) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val (cx, cy) = latLngToWorldPixel(viewCenter.lat, viewCenter.lng, zoom)
                        viewCenter = worldPixelToLatLng(cx - dragAmount.x, cy - dragAmount.y, zoom)
                    }
                }
                .pointerInput(zoom, canvasWidth, canvasHeight) {
                    detectTapGestures { offset ->
                        val (cx, cy) = latLngToWorldPixel(viewCenter.lat, viewCenter.lng, zoom)
                        val worldX = cx - canvasWidth / 2.0 + offset.x
                        val worldY = cy - canvasHeight / 2.0 + offset.y
                        onMapClick(worldPixelToLatLng(worldX, worldY, zoom))
                    }
                }
        ) {
            canvasWidth = size.width
            canvasHeight = size.height
            val (centerPxX, centerPxY) = latLngToWorldPixel(viewCenter.lat, viewCenter.lng, zoom)
            val topLeftX = centerPxX - size.width / 2.0
            val topLeftY = centerPxY - size.height / 2.0

            val minTileX = floor(topLeftX / 256.0).toInt()
            val maxTileX = floor((topLeftX + size.width) / 256.0).toInt()
            val minTileY = floor(topLeftY / 256.0).toInt()
            val maxTileY = floor((topLeftY + size.height) / 256.0).toInt()

            val dummy = tileTick
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    val key = "$zoom/$tx/$ty"
                    val bmp = loadedTiles[key]
                    if (bmp == null && !loadedTiles.containsKey(key)) {
                        loadedTiles[key] = null
                        scope.launch {
                            val fetched = OsmTileLoader.getTile(zoom, tx, ty)
                            if (fetched != null) {
                                loadedTiles[key] = fetched
                                tileTick++
                            }
                        }
                    }
                    val dx = (tx * 256.0 - topLeftX).toInt()
                    val dy = (ty * 256.0 - topLeftY).toInt()
                    if (bmp != null) {
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(dx, dy),
                            dstSize = IntSize(256, 256)
                        )
                    }
                }
            }

            fun toScreen(pt: RoutePoint): Offset {
                val (px, py) = latLngToWorldPixel(pt.lat, pt.lng, zoom)
                return Offset((px - topLeftX).toFloat(), (py - topLeftY).toFloat())
            }

            if (routeLine.size >= 2) {
                val path = Path()
                routeLine.forEachIndexed { idx, pt ->
                    val off = toScreen(pt)
                    if (idx == 0) path.moveTo(off.x, off.y) else path.lineTo(off.x, off.y)
                }
                drawPath(path, color = RoyalCobalt, style = Stroke(width = 5f))
            }

            pickup?.let {
                val p = toScreen(it)
                drawCircle(Color.White, radius = 11f, center = p)
                drawCircle(StatusConfirmed, radius = 8f, center = p)
            }
            stops.forEach { st ->
                val p = toScreen(st)
                drawCircle(Color.White, radius = 9f, center = p)
                drawCircle(WarmGold, radius = 6f, center = p)
            }
            destination?.let {
                val p = toScreen(it)
                drawCircle(Color.White, radius = 11f, center = p)
                drawCircle(StatusCancelled, radius = 8f, center = p)
            }
            @Suppress("UNUSED_EXPRESSION")
            dummy
        }

        // Zoom & Browser Controls
        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalIconButton(onClick = { if (zoom < 17) zoom++ }) {
                Icon(Icons.Default.Add, contentDescription = "Zoom in")
            }
            FilledTonalIconButton(onClick = { if (zoom > 3) zoom-- }) {
                Icon(Icons.Default.Remove, contentDescription = "Zoom out")
            }
            FilledTonalIconButton(onClick = {
                DesktopPlatformServices.openUrl("https://www.openstreetmap.org/#map=$zoom/${viewCenter.lat}/${viewCenter.lng}")
            }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in Browser")
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                "© OpenStreetMap contributors • Drag to pan, click to pick point",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun PdfPreviewDialog(
    file: File,
    bookingCode: String,
    onDismiss: () -> Unit
) {
    var previewBitmap by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file) {
        withContext(Dispatchers.IO) {
            val buffered = DesktopPdfReceiptGenerator.renderPreviewImage(file)
            if (buffered != null) {
                val baos = java.io.ByteArrayOutputStream()
                ImageIO.write(buffered, "png", baos)
                previewBitmap = SkiaImage.makeFromEncoded(baos.toByteArray()).toComposeImageBitmap()
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MgShapes.large,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.width(680.dp).heightIn(max = 780.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Receipt Preview — $bookingCode", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Close") }
                }
                statusText?.let {
                    Text(it, color = RoyalCobalt, style = MaterialTheme.typography.bodySmall)
                }
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .height(540.dp)
                        .clip(MgShapes.medium)
                        .background(Color(0xFFEDF2F7)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(bmp, contentDescription = "PDF Receipt Preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
                    } else {
                        CircularProgressIndicator()
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { DesktopPlatformServices.revealFolder(file) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Folder")
                    }
                    OutlinedButton(onClick = { DesktopPlatformServices.openFile(file) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open PDF")
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        DesktopPdfReceiptGenerator.printPdf(file).fold(
                            onSuccess = { statusText = "Sent to printer." },
                            onFailure = { statusText = it.message ?: "Print failed" }
                        )
                    }) {
                        Icon(Icons.Default.Print, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Print Receipt")
                    }
                }
            }
        }
    }
}

@Composable
fun RestorePreviewDialog(
    preview: XlsxRestorePreview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MgShapes.large,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.width(620.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Confirm Excel Backup Restore", style = MaterialTheme.typography.titleLarge)
                Text("${preview.sourceLabel} • ${preview.fileName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    StatusBadge("${preview.bookings.size} booking(s)", RoyalCobalt)
                    StatusBadge("Total: ${DateTimeUtils.formatInr(preview.totalRevenue)}", StatusConfirmed)
                }
                HorizontalDivider()
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(preview.bookings) { b ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = MgShapes.small
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("${b.bookingCode} • ${b.customerName}", fontWeight = FontWeight.SemiBold)
                                    Text("${b.journeyDate} (${b.pickupAddress} → ${b.destinationAddress})", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(DateTimeUtils.formatInr(b.totalAmount), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onConfirm) { Text("Restore ${preview.bookings.size} Records") }
                }
            }
        }
    }
}

@Composable
fun ConflictResolverDialog(
    conflict: SyncConflict,
    onKeepLocal: () -> Unit,
    onKeepServer: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Sync Conflict Detected") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(conflict.title, fontWeight = FontWeight.Bold)
                Text("Local (This PC): ${conflict.localSummary}", style = MaterialTheme.typography.bodyMedium)
                Text("Appwrite Cloud: ${conflict.remoteSummary}", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Button(onClick = onKeepServer) { Text("Keep Cloud Version") }
        },
        dismissButton = {
            OutlinedButton(onClick = onKeepLocal) { Text("Keep This PC Version") }
        }
    )
}
