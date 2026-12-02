package com.example.antipodas

import android.Manifest
import android.annotation.SuppressLint
import android.graphics.Color
import android.location.Geocoder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.preference.PreferenceManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // osmdroid exige un user agent propio
        Configuration.getInstance().apply {
            load(this@MainActivity, PreferenceManager.getDefaultSharedPreferences(this@MainActivity))
            userAgentValue = "AntipodasPastman/1.0 (tu-email@ejemplo.com)"
        }
        setContent { MaterialTheme { AntipodaScreen() } }
    }
}

data class Punto(val lat: Double, val lon: Double, val lugar: String)

// Antípoda: latitud con signo opuesto, longitud desplazada 180°
fun antipoda(lat: Double, lon: Double): Pair<Double, Double> =
    Pair(-lat, if (lon > 0) lon - 180.0 else lon + 180.0)

@Composable
fun AntipodaScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { LocationServices.getFusedLocationProviderClient(ctx) }
    var origen by remember { mutableStateOf<Punto?>(null) }
    var destino by remember { mutableStateOf<Punto?>(null) }
    var estado by remember { mutableStateOf("") }

    @Suppress("DEPRECATION")
    suspend fun nombreLugar(lat: Double, lon: Double): String = withContext(Dispatchers.IO) {
        try {
            val a = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
            if (a == null) "Probablemente en pleno océano"
            else listOfNotNull(a.locality ?: a.subAdminArea, a.adminArea, a.countryName)
                .distinct().joinToString(", ")
        } catch (e: Exception) {
            "Sin datos (¿sin conexión?)"
        }
    }

    @SuppressLint("MissingPermission")
    fun localizar() {
        estado = "Localizando…"
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc == null) { estado = "No se pudo obtener la ubicación"; return@addOnSuccessListener }
                scope.launch {
                    val (la, lo) = antipoda(loc.latitude, loc.longitude)
                    origen = Punto(loc.latitude, loc.longitude, nombreLugar(loc.latitude, loc.longitude))
                    destino = Punto(la, lo, nombreLugar(la, lo))
                    estado = ""
                }
            }
            .addOnFailureListener { estado = "Error: ${it.message}" }
    }

    val permiso = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (ok) localizar() else estado = "Permiso de ubicación denegado"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Button(onClick = { permiso.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) {
            Text("¿Qué hay al otro lado del mundo?")
        }
        Spacer(Modifier.height(16.dp))
        if (estado.isNotEmpty()) Text(estado)

        val o = origen
        val d = destino
        if (o != null && d != null) {
            MapaAntipoda(o, d)
            Spacer(Modifier.height(16.dp))
            Text("Estás en", style = MaterialTheme.typography.labelLarge)
            Text("${o.lugar}\n%.4f, %.4f".format(o.lat, o.lon))
            Spacer(Modifier.height(12.dp))
            Text("Al otro lado estarías en", style = MaterialTheme.typography.labelLarge)
            Text(
                "${d.lugar}\n%.4f, %.4f".format(d.lat, d.lon),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
fun MapaAntipoda(o: Punto, d: Punto) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(340.dp),
        factory = { c ->
            MapView(c).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                minZoomLevel = 1.5
                controller.setZoom(2.0)
                controller.setCenter(GeoPoint(20.0, o.lon))
            }
        },
        update = { map ->
            map.overlays.clear()

            // En un mapa plano la "línea por el interior" no se ve: se dibuja
            // el camino por el polo más cercano (ida por tu meridiano, vuelta por el opuesto)
            val polo = if (o.lat >= 0) 90.0 else -90.0
            val linea = Polyline().apply {
                setPoints(
                    listOf(
                        GeoPoint(o.lat, o.lon),
                        GeoPoint(polo, o.lon),
                        GeoPoint(polo, d.lon),
                        GeoPoint(d.lat, d.lon)
                    )
                )
                outlinePaint.color = Color.RED
                outlinePaint.strokeWidth = 6f
            }
            map.overlays.add(linea)

            fun marcador(p: Punto, titulo: String) = Marker(map).apply {
                position = GeoPoint(p.lat, p.lon)
                title = titulo
                snippet = p.lugar
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            map.overlays.add(marcador(o, "Tú"))
            map.overlays.add(marcador(d, "Antípoda"))
            map.invalidate()
        }
    )
}

/*
 * AndroidManifest.xml (dentro de <manifest>):
 *   <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION"/>
 *   <uses-permission android:name="android.permission.INTERNET"/>
 *   <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
 *
 * build.gradle.kts (módulo app), dependencias:
 *   implementation("com.google.android.gms:play-services-location:21.3.0")
 *   implementation("org.osmdroid:osmdroid-android:6.1.20")
 *   implementation("androidx.preference:preference-ktx:1.2.1")
 */
