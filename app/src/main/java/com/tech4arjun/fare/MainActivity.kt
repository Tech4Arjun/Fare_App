package com.tech4arjun.fare

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            userAgentValue = packageName
            load(this@MainActivity, getSharedPreferences("osm", Context.MODE_PRIVATE))
        }
        setContent { MaterialTheme { Surface { FareScreen() } } }
    }
}

/** Free road-distance lookup using the public OSRM server (no API key). */
suspend fun fetchRoute(a: GeoPoint, b: GeoPoint): Pair<Double, List<GeoPoint>>? =
    withContext(Dispatchers.IO) {
        try {
            val url = "https://router.project-osrm.org/route/v1/driving/" +
                "${a.longitude},${a.latitude};${b.longitude},${b.latitude}?overview=full&geometries=geojson"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000; conn.readTimeout = 10000
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val route = json.getJSONArray("routes").getJSONObject(0)
            val km = route.getDouble("distance") / 1000.0
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = (0 until coords.length()).map {
                val c = coords.getJSONArray(it); GeoPoint(c.getDouble(1), c.getDouble(0))
            }
            km to pts
        } catch (e: Exception) { null }
    }

@Composable
fun FareScreen() {
    val scope = rememberCoroutineScope()
    var pickup by remember { mutableStateOf<GeoPoint?>(null) }
    var drop by remember { mutableStateOf<GeoPoint?>(null) }
    var route by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var km by remember { mutableStateOf(0.0) }
    var manualKm by remember { mutableStateOf("") }
    var waitMin by remember { mutableStateOf("0") }
    var surge by remember { mutableStateOf("0") }
    var night by remember { mutableStateOf(FareCalculator.isNight()) }
    var status by remember { mutableStateOf("Map par tap karo: 1st tap = Pickup, 2nd tap = Drop") }

    fun reset() { pickup = null; drop = null; route = emptyList(); km = 0.0; status = "Pickup choose karo" }

    val useKm = manualKm.toDoubleOrNull() ?: km
    val fare = FareCalculator.calculate(
        useKm, waitMin.toIntOrNull() ?: 0, night, surge.toDoubleOrNull() ?: 0.0
    )

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(320.dp),
            factory = { ctx ->
                MapView(ctx).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    controller.setZoom(13.0)
                    controller.setCenter(GeoPoint(28.6139, 77.2090)) // change default city
                    overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                            if (pickup == null || drop != null) { reset(); pickup = p; status = "Ab Drop choose karo" }
                            else {
                                drop = p; status = "Route nikal raha hoon..."
                                scope.launch {
                                    val r = fetchRoute(pickup!!, p)
                                    if (r != null) { km = r.first; route = r.second; status = "Distance: ${"%.2f".format(km)} km" }
                                    else status = "Route nahi mila. Internet check karo ya manual km daalo."
                                }
                            }
                            return true
                        }
                        override fun longPressHelper(p: GeoPoint) = false
                    }))
                }
            },
            update = { map ->
                map.overlays.removeAll { it is Marker || it is Polyline }
                pickup?.let { map.overlays.add(Marker(map).apply { position = it; title = "Pickup" }) }
                drop?.let { map.overlays.add(Marker(map).apply { position = it; title = "Drop" }) }
                if (route.isNotEmpty()) map.overlays.add(Polyline().apply { setPoints(route) })
                map.invalidate()
            }
        )

        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(status)
            OutlinedTextField(manualKm, { manualKm = it }, label = { Text("Manual km (optional)") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(waitMin, { waitMin = it }, label = { Text("Wait (min)") }, modifier = Modifier.weight(1f))
                OutlinedTextField(surge, { surge = it }, label = { Text("Surge ₹") }, modifier = Modifier.weight(1f))
            }
            Row { Checkbox(night, { night = it }); Text("Night fare (10pm - 6am)", Modifier.padding(top = 12.dp)) }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Distance: ${"%.2f".format(useKm)} km")
                    Text("Distance fare: ${fare.distanceFare.rupee()}")
                    Text("Base fare: ${fare.baseFare.rupee()}")
                    Text("Wait charges: ${fare.waitFare.rupee()}")
                    if (night) Text("Night +25%: ${fare.nightExtra.rupee()}")
                    if (fare.surge > 0) Text("Surge: ${fare.surge.rupee()}")
                    HorizontalDivider()
                    Text("TOTAL: ${fare.total.rupee()}", style = MaterialTheme.typography.headlineSmall)
                }
            }
            OutlinedButton(onClick = { reset() }, modifier = Modifier.fillMaxWidth()) { Text("Reset") }
        }
    }
}
