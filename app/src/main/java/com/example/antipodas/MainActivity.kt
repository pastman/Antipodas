package com.example.antipodas

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.location.Geocoder
import android.location.Location
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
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
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

val AZUL = Color.rgb(25, 118, 210)
val ROJO = Color.rgb(211, 47, 47)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            load(this@MainActivity, PreferenceManager.getDefaultSharedPreferences(this@MainActivity))
            // Si antes pusiste tu email aquí, vuelve a añadirlo
            userAgentValue = "AntipodasPastman/1.0"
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

        fun procesar(loc: Location) {
            scope.launch {
                val (la, lo) = antipoda(loc.latitude, loc.longitude)
                origen = Punto(loc.latitude, loc.longitude, nombreLugar(loc.latitude, loc.longitude))
                destino = Punto(la, lo, nombreLugar(la, lo))
                estado = ""
            }
        }

        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { actual ->
                if (actual != null) {
                    procesar(actual)
                } else {
                    client.lastLocation.addOnSuccessListener { ultima ->
                        if (ultima != null) procesar(ultima)
                        else estado = "Sin ubicación: activa el GPS e inténtalo de nuevo"
                    }
                }
            }
            .addOnFailureListener { estado = "Error: ${it.message}" }
    }

    val permiso = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (ok) localizar() else estado = "Permiso de ubicación denegado"
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Button(onClick = { permiso.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) {
            Text("¿Qué hay al otro lado del mundo?")
        }
        Spacer(Modifier.height(12.dp))

        MapaAntipoda(origen, destino)

        Spacer(Modifier.height(12.dp))
        if (estado.isNotEmpty()) Text(estado)

        val o = origen
        val d = destino
        if (o != null && d != null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("A · Estás en", style = MaterialTheme.typography.labelLarge,
                    color = androidx.compose.ui.graphics.Color(AZUL))
                Text("${o.lugar}\n%.4f, %.4f".format(o.lat, o.lon))
                Text("B · Al otro lado estarías en", style = MaterialTheme.typography.labelLarge,
                    color = androidx.compose.ui.graphics.Color(ROJO))
                Text("${d.lugar}\n%.4f, %.4f".format(d.lat, d.lon),
                    style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

fun iconoLetra(ctx: Context, letra: String, color: Int): BitmapDrawable {
    val dp = ctx.resources.displayMetrics.density
    val size = (30 * dp).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = color
    c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * dp, p)
    p.color = Color.WHITE
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2 * dp
    c.drawCircle(size / 2f, size / 2f, size / 2f - 2 * dp, p)
    p.style = Paint.Style.FILL
    p.textSize = 16 * dp
    p.textAlign = Paint.Align.CENTER
    p.isFakeBoldText = true
    c.drawText(letra, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
    return BitmapDrawable(ctx.resources, bmp)
}

@Composable
fun MapaAntipoda(o: Punto?, d: Punto?) {
    AndroidView(
        // Mapa cuadrado: el mundo en Mercator es cuadrado, así se ve entero
        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        factory = { c ->
            MapView(c).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(false)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                isHorizontalMapRepetitionEnabled = false
                isVerticalMapRepetitionEnabled = false
                // Mapa fijo: se ignoran los gestos
                setOnTouchListener { _, _ -> true }
                addOnFirstLayoutListener { _, _, _, _, _ ->
                    zoomToBoundingBox(BoundingBox(85.05, 180.0, -85.05, -180.0), false)
                }
            }
        },
        update = { map ->
            map.overlays.clear()

            // Ecuador y meridiano de Greenwich: discontinuas, rojas y sutiles
            val dp = map.context.resources.displayMetrics.density
            fun guia(a: GeoPoint, b: GeoPoint) = Polyline().apply {
                setPoints(listOf(a, b))
                outlinePaint.color = Color.argb(140, 211, 47, 47)
                outlinePaint.strokeWidth = 1.5f * dp
                outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10f * dp, 8f * dp), 0f)
            }
            map.overlays.add(guia(GeoPoint(0.0, -180.0), GeoPoint(0.0, 180.0)))
            map.overlays.add(guia(GeoPoint(-85.05, 0.0), GeoPoint(85.05, 0.0)))

            if (o != null && d != null) {
                val linea = Polyline().apply {
                    setPoints(listOf(GeoPoint(o.lat, o.lon), GeoPoint(d.lat, d.lon)))
                    outlinePaint.color = Color.DKGRAY
                    outlinePaint.strokeWidth = 5f
                }
                map.overlays.add(linea)

                fun marcador(p: Punto, letra: String, color: Int) = Marker(map).apply {
                    position = GeoPoint(p.lat, p.lon)
                    icon = iconoLetra(map.context, letra, color)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                }
                map.overlays.add(marcador(o, "A", AZUL))
                map.overlays.add(marcador(d, "B", ROJO))
            }
            map.invalidate()
        }
    )
}
