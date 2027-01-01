package com.tech4arjun.fare

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

// Professional Ride-Hailing Color System (Obsidian Navy + Electric Emerald + Signal Coral)
private val BrandObsidian = Color(0xFF0F172A)      // Primary Dark Surface / CTA
private val BrandSlate = Color(0xFF1E293B)         // Secondary Dark Accent
private val PickupEmerald = Color(0xFF10B981)      // Live GPS / Pickup Pin
private val DropCoral = Color(0xFFEF4444)          // Destination Pin
private val SurgeAmber = Color(0xFFF59E0B)         // Highlight / Surge / Bike Accent
private val SurfaceCard = Color(0xFFFFFFFF)
private val SurfaceMuted = Color(0xFFF1F5F9)
private val TextPrimary = Color(0xFF0F172A)
private val TextSecondary = Color(0xFF64748B)
private val BorderSubtle = Color(0xFFE2E8F0)

private val RideAppColorScheme = lightColorScheme(
    primary = BrandObsidian,
    onPrimary = Color.White,
    secondary = PickupEmerald,
    onSecondary = Color.White,
    tertiary = SurgeAmber,
    background = SurfaceMuted,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle
)

// Clean, modern Carto Voyager map tiles (replaces cluttered default OSM tiles)
private val VoyagerTileSource = XYTileSource(
    "CartoVoyager",
    0, 19, 256, ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://b.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://c.basemaps.cartocdn.com/rastertiles/voyager/"
    )
)

data class RouteInfo(
    val km: Double,
    val durationMin: Int,
    val points: List<GeoPoint>
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            userAgentValue = packageName
            load(this@MainActivity, getSharedPreferences("osm", Context.MODE_PRIVATE))
        }
        setContent {
            MaterialTheme(colorScheme = RideAppColorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = SurfaceMuted) {
                    RideFareScreen()
                }
            }
        }
    }
}

/** Fetches road distance, ETA, and route geometry from OSRM. */
suspend fun fetchRoute(a: GeoPoint, b: GeoPoint): RouteInfo? =
    withContext(Dispatchers.IO) {
        try {
            val url = "https://router.project-osrm.org/route/v1/driving/" +
                "${a.longitude},${a.latitude};${b.longitude},${b.latitude}?overview=full&geometries=geojson"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
            }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val route = json.getJSONArray("routes").getJSONObject(0)
            val km = route.getDouble("distance") / 1000.0
            val durationMin = (route.getDouble("duration") / 60.0).roundToInt().coerceAtLeast(1)
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = (0 until coords.length()).map {
                val c = coords.getJSONArray(it)
                GeoPoint(c.getDouble(1), c.getDouble(0))
            }
            RouteInfo(km, durationMin, pts)
        } catch (_: Exception) {
            null
        }
    }

/** Creates sleek Uber/Ola-style circular map pins with white halo and center dot. */
private fun createPinDrawable(context: Context, fillColor: Int, isLiveDot: Boolean = false): BitmapDrawable {
    val size = if (isLiveDot) 54 else 64
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    if (isLiveDot) {
        // Translucent accuracy pulse ring
        paint.color = fillColor
        paint.alpha = 55
        canvas.drawCircle(cx, cy, size * 0.48f, paint)
        paint.alpha = 255
    }

    // Outer white border
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(cx, cy, size * 0.34f, paint)

    // Colored core
    paint.color = fillColor
    canvas.drawCircle(cx, cy, size * 0.25f, paint)

    // Inner white dot
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(cx, cy, size * 0.09f, paint)

    return BitmapDrawable(context.resources, bmp)
}

private fun GeoPoint.shortCoords(): String =
    "${"%.4f".format(latitude)}, ${"%.4f".format(longitude)}"

@SuppressLint("MissingPermission")
@Composable
fun RideFareScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fusedClient = remember { LocationServices.getFusedLocationProviderClient(context) }

    var currentLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var pickup by remember { mutableStateOf<GeoPoint?>(null) }
    var drop by remember { mutableStateOf<GeoPoint?>(null) }
    var activePinTarget by remember { mutableStateOf("DROP") } // "PICKUP" or "DROP"

    var routePoints by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var routeKm by remember { mutableStateOf(0.0) }
    var etaMin by remember { mutableStateOf(0) }
    var isFetchingRoute by remember { mutableStateOf(false) }

    var manualKm by remember { mutableStateOf("") }
    var surge by remember { mutableStateOf("0") }
    var night by remember { mutableStateOf(FareCalculator.isNight()) }
    var showExtras by remember { mutableStateOf(false) }
    var mapRef by remember { mutableStateOf<MapView?>(null) }
    var statusText by remember { mutableStateOf("Locating your GPS position...") }

    fun calculateRouteBetween(start: GeoPoint, end: GeoPoint) {
        scope.launch {
            isFetchingRoute = true
            statusText = "Finding best route..."
            val result = fetchRoute(start, end)
            isFetchingRoute = false
            if (result != null) {
                routeKm = result.km
                etaMin = result.durationMin
                routePoints = result.points
                statusText = "${"%.2f".format(result.km)} km • ~${result.durationMin} min ride"
                // Auto-zoom camera to fit both Pickup & Drop cleanly
                mapRef?.post {
                    val box = BoundingBox.fromGeoPointsSafe(listOf(start, end))
                    mapRef?.zoomToBoundingBox(box.increaseByScale(1.45f), true)
                }
            } else {
                routePoints = listOf(start, end)
                statusText = "Offline route • Enter distance manually below"
            }
        }
    }

    fun startLiveLocationUpdates(centerCamera: Boolean = true) {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            statusText = "Location permission needed • Tap map to pick points"
            return
        }

        // 1. Immediate last known fix
        fusedClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                val pt = GeoPoint(loc.latitude, loc.longitude)
                currentLocation = pt
                if (pickup == null) {
                    pickup = pt
                    statusText = "Tap anywhere on map to set Drop location"
                }
                if (centerCamera) {
                    mapRef?.controller?.animateTo(pt)
                    mapRef?.controller?.setZoom(16.0)
                }
            }
        }

        // 2. Active high-accuracy GPS update
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4000L)
            .setMinUpdateDistanceMeters(5f)
            .setMaxUpdates(3)
            .build()

        fusedClient.requestLocationUpdates(req, object : LocationCallback() {
            override fun onLocationResult(res: LocationResult) {
                val loc = res.lastLocation ?: return
                val pt = GeoPoint(loc.latitude, loc.longitude)
                val wasUnset = pickup == null
                currentLocation = pt
                if (wasUnset) {
                    pickup = pt
                    statusText = "Tap anywhere on map to set Drop location"
                    mapRef?.controller?.animateTo(pt)
                    mapRef?.controller?.setZoom(16.0)
                }
            }
        }, Looper.getMainLooper())
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            startLiveLocationUpdates(centerCamera = true)
        } else {
            statusText = "GPS denied • Tap map to choose Pickup & Drop"
        }
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    fun resetTrip() {
        pickup = currentLocation
        drop = null
        routePoints = emptyList()
        routeKm = 0.0
        etaMin = 0
        manualKm = ""
        activePinTarget = "DROP"
        statusText = if (currentLocation != null) {
            "Pickup set to your GPS • Tap map for Drop"
        } else {
            "Tap map to set Pickup location"
        }
        currentLocation?.let {
            mapRef?.controller?.animateTo(it)
            mapRef?.controller?.setZoom(16.0)
        }
    }

    val effectiveKm = manualKm.toDoubleOrNull() ?: routeKm
    val fare = FareCalculator.calculate(
        km = effectiveKm,
        night = night,
        surge = surge.toDoubleOrNull() ?: 0.0
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // FULL-SCREEN INTERACTIVE MAP
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    mapRef = this
                    setTileSource(VoyagerTileSource)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    controller.setZoom(15.0)
                    controller.setCenter(GeoPoint(22.7196, 75.8577)) // Indore default fallback

                    overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                            if (pickup == null || activePinTarget == "PICKUP") {
                                pickup = p
                                activePinTarget = "DROP"
                                val currentDrop = drop
                                if (currentDrop != null) {
                                    calculateRouteBetween(p, currentDrop)
                                } else {
                                    statusText = "Pickup updated • Now tap Drop location"
                                }
                            } else {
                                drop = p
                                calculateRouteBetween(pickup!!, p)
                            }
                            return true
                        }

                        override fun longPressHelper(p: GeoPoint) = false
                    }))
                }
            },
            update = { map ->
                map.overlays.removeAll { it is Marker || it is Polyline }

                // Route line with dark casing + emerald/obsidian core
                if (routePoints.size >= 2) {
                    val casing = Polyline().apply {
                        setPoints(routePoints)
                        outlinePaint.color = BrandObsidian.toArgb()
                        outlinePaint.strokeWidth = 14f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                    }
                    val innerLine = Polyline().apply {
                        setPoints(routePoints)
                        outlinePaint.color = PickupEmerald.toArgb()
                        outlinePaint.strokeWidth = 8f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                    }
                    map.overlays.add(casing)
                    map.overlays.add(innerLine)
                }

                // Live GPS blue pulse dot (if different from pickup)
                currentLocation?.let { gps ->
                    map.overlays.add(Marker(map).apply {
                        position = gps
                        title = "Your Live Location"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createPinDrawable(context, 0xFF2563EB.toInt(), isLiveDot = true)
                    })
                }

                // Pickup Marker (Emerald)
                pickup?.let { p ->
                    map.overlays.add(Marker(map).apply {
                        position = p
                        title = "Pickup"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createPinDrawable(context, PickupEmerald.toArgb())
                    })
                }

                // Drop Marker (Coral Red)
                drop?.let { d ->
                    map.overlays.add(Marker(map).apply {
                        position = d
                        title = "Drop"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createPinDrawable(context, DropCoral.toArgb())
                    })
                }

                map.invalidate()
            }
        )

        // TOP FLOATING RIDE-HAILING LOCATION CARD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .fillMaxWidth()
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    // Header brand strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(BrandObsidian),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.TwoWheeler,
                                    contentDescription = null,
                                    tint = SurgeAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "RideFare",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = TextPrimary
                            )
                        }

                        // Live GPS pill button
                        Surface(
                            shape = CircleShape,
                            color = PickupEmerald.copy(alpha = 0.12f),
                            modifier = Modifier.clickable {
                                startLiveLocationUpdates(centerCamera = true)
                                currentLocation?.let {
                                    pickup = it
                                    activePinTarget = "DROP"
                                    drop?.let { d -> calculateRouteBetween(it, d) }
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.MyLocation,
                                    contentDescription = "Use Current Location",
                                    tint = PickupEmerald,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "Live GPS",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PickupEmerald
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Pickup Row
                    LocationFieldRow(
                        label = "PICKUP",
                        value = when {
                            pickup != null && pickup == currentLocation ->
                                "Current Location (${pickup!!.shortCoords()})"
                            pickup != null -> pickup!!.shortCoords()
                            else -> "Tap map to set pickup"
                        },
                        dotColor = PickupEmerald,
                        isSelected = activePinTarget == "PICKUP",
                        onClick = {
                            activePinTarget = "PICKUP"
                            statusText = "Tap map to change Pickup point"
                        }
                    )

                    // Connector line
                    Box(
                        modifier = Modifier
                            .padding(start = 11.dp, top = 2.dp, bottom = 2.dp)
                            .width(2.dp)
                            .height(14.dp)
                            .background(BorderSubtle)
                    )

                    // Drop Row
                    LocationFieldRow(
                        label = "DROP",
                        value = drop?.shortCoords() ?: "Tap anywhere on map for destination",
                        dotColor = DropCoral,
                        isSelected = activePinTarget == "DROP",
                        onClick = {
                            activePinTarget = "DROP"
                            statusText = "Tap map to set Drop destination"
                        }
                    )
                }
            }

            // Floating Status / Distance Pill below top card
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = CircleShape,
                color = BrandObsidian.copy(alpha = 0.92f),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isFetchingRoute) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                            color = SurgeAmber
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = statusText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // FLOATING RE-CENTER GPS BUTTON ABOVE BOTTOM SHEET
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.End
            ) {
                FloatingActionButton(
                    onClick = { startLiveLocationUpdates(centerCamera = true) },
                    containerColor = SurfaceCard,
                    contentColor = BrandObsidian,
                    shape = CircleShape,
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(Icons.Rounded.GpsFixed, contentDescription = "Center on GPS")
                }
            }

            // BOTTOM UBER/OLA STYLE FARE SHEET
            Surface(
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                color = SurfaceCard,
                shadowElevation = 16.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .fillMaxWidth()
                ) {
                    // Drag handle pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(BorderSubtle)
                    )

                    Spacer(Modifier.height(12.dp))

                    // Vehicle Ride Tier Card (Bike Moto)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(SurfaceMuted)
                            .border(1.5.dp, BrandObsidian, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SurgeAmber.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.TwoWheeler,
                                    contentDescription = "Bike Ride",
                                    tint = BrandObsidian,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Bike Moto",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = TextPrimary
                                    )
                                    if (etaMin > 0) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "• $etaMin min",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = PickupEmerald
                                        )
                                    }
                                }
                                Text(
                                    "${"%.2f".format(effectiveKm)} km • No wait fee",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = fare.total.rupee(),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp,
                                color = TextPrimary
                            )
                            Text(
                                text = if (night) "Night +25%" else "Standard rate",
                                fontSize = 11.sp,
                                color = if (night) SurgeAmber else TextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Compact Fare Breakdown Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FareChip("Base", fare.baseFare.rupee())
                        FareChip("Distance", fare.distanceFare.rupee())
                        if (night) FareChip("Night", fare.nightExtra.rupee())
                        if (fare.surge > 0) FareChip("Surge", fare.surge.rupee())
                    }

                    // Expandable Manual Km / Surge / Night Options
                    TextButton(
                        onClick = { showExtras = !showExtras },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        Icon(
                            if (showExtras) Icons.Rounded.ExpandLess else Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = TextSecondary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (showExtras) "Hide ride adjustments" else "Adjust manual km, surge or night fare",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }

                    if (showExtras) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = manualKm,
                                onValueChange = { manualKm = it },
                                label = { Text("Manual km", fontSize = 12.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = surge,
                                onValueChange = { surge = it },
                                label = { Text("Surge ₹", fontSize = 12.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Checkbox(
                                checked = night,
                                onCheckedChange = { night = it },
                                colors = CheckboxDefaults.colors(checkedColor = BrandObsidian)
                            )
                            Text(
                                "Night surcharge (+25%, 10 PM – 6 AM)",
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Primary Uber/Ola-style Bottom Action Row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { resetTrip() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(50.dp)
                                .weight(0.35f)
                        ) {
                            Text("Reset", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }

                        Button(
                            onClick = {
                                if (pickup != null && drop != null) {
                                    calculateRouteBetween(pickup!!, drop!!)
                                } else {
                                    statusText = "Tap on the map to select your Drop point"
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandObsidian),
                            modifier = Modifier
                                .height(50.dp)
                                .weight(0.65f)
                        ) {
                            Text(
                                text = if (drop != null) "Confirm Ride • ${fare.total.rupee()}" else "Select Drop on Map",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationFieldRow(
    label: String,
    value: String,
    dotColor: Color,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) SurfaceMuted else Color.Transparent)
            .border(
                width = if (isSelected) 1.dp else 0.dp,
                color = if (isSelected) BrandObsidian.copy(alpha = 0.25f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 0.8.sp
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isSelected) {
            Text(
                "Tap map",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = dotColor
            )
        }
    }
}

@Composable
private fun FareChip(title: String, amount: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$title: ", fontSize = 12.sp, color = TextSecondary)
        Text(amount, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
    }
}
