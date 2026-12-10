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
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.preference.PreferenceManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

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
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.ui.graphics.Color(0xFFEDEDED)
                ) { AntipodaScreen() }
            }
        }
    }
}

data class Punto(
    val lat: Double,
    val lon: Double,
    val lugar: String,
    val hora: String,
    val estacion: String,
    val temp: String,
    val fecha: String
)

// Antípoda: latitud con signo opuesto, longitud desplazada 180°
fun antipoda(lat: Double, lon: Double): Pair<Double, Double> =
    Pair(-lat, if (lon > 0) lon - 180.0 else lon + 180.0)

// Bandera como emoji a partir del código de país (ES, NZ...): dos letras regionales Unicode
fun banderaEmoji(codigo: String?): String {
    val c = codigo?.uppercase() ?: return ""
    if (c.length != 2 || !c.all { it in 'A'..'Z' }) return ""
    return c.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

fun estacionDelAnio(lat: Double, fecha: LocalDate): String {
    if (abs(lat) < 15) return "Trópico (sin estaciones marcadas)"
    val norte = when (fecha.monthValue) {
        12, 1, 2 -> "Invierno"
        3, 4, 5 -> "Primavera"
        6, 7, 8 -> "Verano"
        else -> "Otoño"
    }
    if (lat >= 0) return norte
    return when (norte) {
        "Invierno" -> "Verano"
        "Verano" -> "Invierno"
        "Primavera" -> "Otoño"
        else -> "Primavera"
    }
}

data class Clima(val zona: ZoneId, val aprox: Boolean, val temp: Double?)

// Zona horaria y temperatura actual vía Open-Meteo (sin API key).
// Si falla, la hora se aproxima por longitud y la temperatura queda sin datos.
suspend fun consultarClima(lat: Double, lon: Double): Clima =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m&timezone=auto"
            )
            val con = url.openConnection() as HttpURLConnection
            con.connectTimeout = 5000
            con.readTimeout = 5000
            val texto = con.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(texto)
            val temp = json.optJSONObject("current")?.optDouble("temperature_2m", Double.NaN)
            Clima(ZoneId.of(json.getString("timezone")), false, temp?.takeIf { !it.isNaN() })
        } catch (e: Exception) {
            val horas = Math.round(lon / 15.0).toInt()
            Clima(ZoneOffset.ofHours(horas), true, null)
        }
    }

data class InfoLocal(val hora: String, val estacion: String, val temp: String, val fecha: String)

suspend fun infoLocal(lat: Double, lon: Double): InfoLocal {
    val c = consultarClima(lat, lon)
    val ahora = ZonedDateTime.now(c.zona)
    val hora = ahora.format(DateTimeFormatter.ofPattern("HH:mm")) + if (c.aprox) " (aprox.)" else ""
    val temp = c.temp?.let { String.format(Locale.getDefault(), "%.1f °C", it) } ?: "no disponible"
    val fecha = ahora.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
    return InfoLocal(hora, estacionDelAnio(lat, ahora.toLocalDate()), temp, fecha)
}

const val RADIO_TIERRA_KM = 6371.0

// Distancia más corta por la superficie (círculo máximo, fórmula de haversine)
fun distanciaSuperficieKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val f1 = Math.toRadians(lat1)
    val f2 = Math.toRadians(lat2)
    val df = f2 - f1
    val dl = Math.toRadians(lon2 - lon1)
    val a = sin(df / 2).pow(2) + cos(f1) * cos(f2) * sin(dl / 2).pow(2)
    return 2 * RADIO_TIERRA_KM * asin(min(1.0, sqrt(a)))
}

// Distancia en línea recta atravesando la Tierra (cuerda)
fun distanciaCuerdaKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val arco = distanciaSuperficieKm(lat1, lon1, lat2, lon2)
    return 2 * RADIO_TIERRA_KM * sin(arco / (2 * RADIO_TIERRA_KM))
}

@Composable
fun AntipodaScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { LocationServices.getFusedLocationProviderClient(ctx) }
    var origen by remember { mutableStateOf<Punto?>(null) }
    var destino by remember { mutableStateOf<Punto?>(null) }
    var estado by remember { mutableStateOf("") }
    var ahora by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            ahora = ZonedDateTime.now()
        }
    }

    @Suppress("DEPRECATION")
    suspend fun nombreLugar(lat: Double, lon: Double): String = withContext(Dispatchers.IO) {
        try {
            val a = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
            if (a == null) "Probablemente en pleno océano"
            else {
                val texto = listOfNotNull(a.locality ?: a.subAdminArea, a.adminArea, a.countryName)
                    .distinct().joinToString(", ")
                val bandera = banderaEmoji(a.countryCode)
                if (bandera.isEmpty()) texto else "$bandera $texto"
            }
        } catch (e: Exception) {
            "Sin datos (¿sin conexión?)"
        }
    }

    @SuppressLint("MissingPermission")
    fun localizar() {
        estado = "Localizando…"

        fun procesar(loc: Location) {
            scope.launch {
                ahora = ZonedDateTime.now()
                val (la, lo) = antipoda(loc.latitude, loc.longitude)
                val infoA = infoLocal(loc.latitude, loc.longitude)
                val infoB = infoLocal(la, lo)
                origen = Punto(
                    loc.latitude, loc.longitude,
                    nombreLugar(loc.latitude, loc.longitude), infoA.hora, infoA.estacion, infoA.temp, infoA.fecha
                )
                destino = Punto(la, lo, nombreLugar(la, lo), infoB.hora, infoB.estacion, infoB.temp, infoB.fecha)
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

    val permiso = rememberLauncherForActivityResult(RequestMultiplePermissions()) { resultado ->
        // Basta con que el usuario conceda uno de los dos (precisa o aproximada)
        if (resultado.values.any { it }) localizar() else estado = "Permiso de ubicación denegado"
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // El botón queda siempre fijo arriba
        Button(onClick = { permiso.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            ) }) {
            Text("¿Qué hay al otro lado del mundo?")
        }
        Spacer(Modifier.height(12.dp))

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MapaAntipoda(origen, destino, ahora)
            Spacer(Modifier.height(12.dp))
            if (estado.isNotEmpty()) Text(estado)

            val o = origen
            val d = destino
            if (o != null && d != null) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "A · Estás en", style = MaterialTheme.typography.labelLarge,
                        color = androidx.compose.ui.graphics.Color(AZUL)
                    )
                    Text("${o.lugar}\n%.4f, %.4f".format(o.lat, o.lon))
                    Text("Fecha: ${o.fecha} · Hora local: ${o.hora}")
                    Text("Temperatura: ${o.temp} · ${o.estacion}")
                    Text(
                        "B · Al otro lado estarías en", style = MaterialTheme.typography.labelLarge,
                        color = androidx.compose.ui.graphics.Color(ROJO)
                    )
                    Text(
                        "${d.lugar}\n%.4f, %.4f".format(d.lat, d.lon),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text("Fecha: ${d.fecha} · Hora local: ${d.hora}")
                    Text("Temperatura: ${d.temp} · ${d.estacion}")
                    val dSuperficie = distanciaSuperficieKm(o.lat, o.lon, d.lat, d.lon)
                    val dCentro = distanciaCuerdaKm(o.lat, o.lon, d.lat, d.lon)
                    val amarillo = androidx.compose.ui.graphics.Color(0xFFF2C94C)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = androidx.compose.ui.graphics.Color(0xFFFFFDF0),
                        border = BorderStroke(1.dp, androidx.compose.ui.graphics.Color(0xFFF0E3A0))
                    ) {
                        Row(Modifier.padding(12.dp).height(IntrinsicSize.Min)) {
                            // Barra lateral amarilla
                            Box(
                                Modifier.width(5.dp).fillMaxHeight()
                                    .background(amarillo, RoundedCornerShape(3.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Distancia entre A y B", style = MaterialTheme.typography.labelLarge,
                                    color = androidx.compose.ui.graphics.Color(0xFF8A6D00)
                                )
                                Text("Por la superficie: ${"%,.0f".format(dSuperficie)} km")
                                Text("Atravesando la Tierra: ${"%,.0f".format(dCentro)} km")
                            }
                        }
                    }
                }
            }
        }
    }
}

fun iconoLetra(ctx: Context, letra: String, color: Int): BitmapDrawable {
    val dp = ctx.resources.displayMetrics.density
    val w = (28 * dp).toInt()
    val h = (22 * dp).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = 7 * dp   // el punto queda a 1/4 del ancho: ese es el ancla
    val cy = h / 2f
    // Punto pequeño con borde blanco
    p.color = color
    c.drawCircle(cx, cy, 4.5f * dp, p)
    p.color = Color.WHITE
    p.style = Paint.Style.STROKE
    p.strokeWidth = 1.5f * dp
    c.drawCircle(cx, cy, 4.5f * dp, p)
    // Letra al lado, con contorno blanco para leerse sobre cualquier fondo
    p.textSize = 14 * dp
    p.textAlign = Paint.Align.LEFT
    p.isFakeBoldText = true
    val tx = cx + 8 * dp
    val ty = cy - (p.descent() + p.ascent()) / 2
    p.style = Paint.Style.STROKE
    p.strokeWidth = 3 * dp
    p.color = Color.WHITE
    c.drawText(letra, tx, ty, p)
    p.style = Paint.Style.FILL
    p.color = color
    c.drawText(letra, tx, ty, p)
    return BitmapDrawable(ctx.resources, bmp)
}

// Línea recta en pantalla entre A y B, sin saltos por el antimeridiano.
// A y B están a 180° de longitud exactos: con solo dos puntos, osmdroid a veces
// dibuja el segmento "por detrás" del mapa. Con puntos intermedios (cada 15°)
// cada tramo es inequívoco. La latitud se interpola en proyección Mercator
// para que el trazo salga recto sobre el mapa plano.
fun lineaRecta(o: Punto, d: Punto, tramos: Int = 12): List<GeoPoint> {
    fun merc(lat: Double) = ln(tan(Math.PI / 4 + Math.toRadians(lat) / 2))
    fun invMerc(y: Double) = Math.toDegrees(2 * atan(exp(y)) - Math.PI / 2)
    val y0 = merc(o.lat)
    val y1 = merc(d.lat)
    return (0..tramos).map { i ->
        val t = i.toDouble() / tramos
        GeoPoint(invMerc(y0 + t * (y1 - y0)), o.lon + t * (d.lon - o.lon))
    }
}

// Posición del Sol (fórmulas aproximadas de la NOAA): declinación y longitud con el Sol en la vertical
fun posicionSol(ahora: ZonedDateTime): Pair<Double, Double> {
    val utc = ahora.withZoneSameInstant(ZoneOffset.UTC)
    val horas = utc.hour + utc.minute / 60.0 + utc.second / 3600.0
    val g = 2 * PI / 365.0 * (utc.dayOfYear - 1 + (horas - 12) / 24.0)
    val declinacion = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) -
        0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
        0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
    val ecuacionTiempoMin = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
        0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
    val lon = (12 - horas - ecuacionTiempoMin / 60.0) * 15
    val lonNormalizada = ((lon + 180) % 360 + 360) % 360 - 180
    return Pair(Math.toDegrees(declinacion), lonNormalizada)
}

// Puntos intermedios de un borde horizontal, para que ningún tramo supere ~20° de longitud
fun tramoHorizontal(lat: Double, desde: Double, hasta: Double): List<GeoPoint> {
    val n = maxOf(1, (abs(hasta - desde) / 20).toInt())
    return (1 until n).map { GeoPoint(lat, desde + (hasta - desde) * it / n) }
}

// Zona donde el Sol está por debajo de [alturaGrados] sobre el horizonte.
// Para cada latitud, la noche es un arco de longitudes centrado en el punto opuesto al Sol.
fun poligonosNoche(declinacionGrados: Double, lonSol: Double, alturaGrados: Double): List<List<GeoPoint>> {
    val dec = Math.toRadians(declinacionGrados)
    val sinAltura = sin(Math.toRadians(alturaGrados))
    val lats = (-85..85 step 2).map { it.toDouble() }

    // Semiancho (en grados de longitud) del arco de noche a esa latitud
    fun semiancho(lat: Double): Double {
        val p = Math.toRadians(lat)
        val c = (sinAltura - sin(p) * sin(dec)) / (cos(p) * cos(dec))
        return when {
            c >= 1.0 -> 180.0   // el Sol nunca llega a esa altura: todo es noche
            c <= -1.0 -> 0.0    // el Sol siempre está por encima: todo es día
            else -> 180.0 - Math.toDegrees(acos(c))
        }
    }

    val centroNoche = lonSol + 180.0   // entre 0 y 360
    val resultado = mutableListOf<List<GeoPoint>>()
    // El arco puede cruzar el borde del mapa: se dibuja también desplazado 360°
    for (desplazamiento in listOf(-360.0, 0.0)) {
        val c = centroNoche + desplazamiento
        val oeste = lats.map { GeoPoint(it, (c - semiancho(it)).coerceIn(-180.0, 180.0)) }
        val este = lats.map { GeoPoint(it, (c + semiancho(it)).coerceIn(-180.0, 180.0)) }
        val arriba = tramoHorizontal(lats.last(), oeste.last().longitude, este.last().longitude)
        val abajo = tramoHorizontal(lats.first(), este.first().longitude, oeste.first().longitude)
        val puntos = oeste + arriba + este.reversed() + abajo
        val ancho = puntos.maxOf { it.longitude } - puntos.minOf { it.longitude }
        if (ancho > 0.5) resultado.add(puntos)
    }
    return resultado
}

@Composable
fun MapaAntipoda(o: Punto?, d: Punto?, ahora: ZonedDateTime) {
    AndroidView(
        // Mapa cuadrado: el mundo en Mercator es cuadrado, así se ve entero
        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds(),
        factory = { c ->
            MapView(c).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                isHorizontalMapRepetitionEnabled = false
                isVerticalMapRepetitionEnabled = false
                // No se puede salir del mundo al desplazar ni acercar demasiado
                setScrollableAreaLimitLatitude(85.05, -85.05, 0)
                setScrollableAreaLimitLongitude(-180.0, 180.0, 0)
                maxZoomLevel = TileSourceFactory.MAPNIK.maximumZoomLevel.toDouble()  // máximo detalle (nivel 19)
                // El mapa está dentro de una columna con scroll: mientras se toca, el scroll no roba el gesto
                setOnTouchListener { v, e ->
                    when (e.action) {
                        MotionEvent.ACTION_DOWN -> v.parent.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.parent.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
                addOnFirstLayoutListener { _, l, _, r, _ ->
                    // Zoom mínimo = mundo entero ajustado al cuadro: no se puede alejar más
                    val z = ln((r - l) / 256.0) / ln(2.0)
                    minZoomLevel = z
                    controller.setZoom(z)
                    controller.setCenter(GeoPoint(0.0, 0.0))
                }
            }
        },
        update = { map ->
            map.overlays.clear()
            val dp = map.context.resources.displayMetrics.density

            // Noche: 3 capas suaves (horizonte, crepúsculo civil y náutico) = oscurece poco a poco
            val (declinacion, lonSol) = posicionSol(ahora)
            for (altura in listOf(0.0, -6.0, -12.0)) {
                for (puntos in poligonosNoche(declinacion, lonSol, altura)) {
                    val noche = Polygon(map).apply {
                        setPoints(puntos)
                        fillPaint.color = Color.argb(43, 11, 27, 58)
                        outlinePaint.color = Color.TRANSPARENT
                        outlinePaint.strokeWidth = 0f
                        setOnClickListener { _, _, _ -> true }
                    }
                    map.overlays.add(noche)
                }
            }

            // Guías: ecuador y Greenwich, con puntos intermedios para que osmdroid las dibuje
            fun guia(puntos: List<GeoPoint>) = Polyline().apply {
                setPoints(puntos)
                outlinePaint.style = Paint.Style.STROKE
                outlinePaint.color = Color.argb(200, 211, 47, 47)
                outlinePaint.strokeWidth = 2f * dp
                outlinePaint.pathEffect = DashPathEffect(floatArrayOf(12f * dp, 8f * dp), 0f)
            }
            val ecuador = (-180..180 step 10).map {
                GeoPoint(0.0, it.toDouble().coerceIn(-179.9, 179.9))
            }
            val greenwich = (listOf(-85.0) + (-80..80 step 10).map { it.toDouble() } + listOf(85.0))
                .map { GeoPoint(it, 0.0) }
            map.overlays.add(guia(ecuador))
            map.overlays.add(guia(greenwich))

            if (o != null && d != null) {
                val linea = Polyline().apply {
                    setPoints(lineaRecta(o, d))
                    outlinePaint.color = Color.DKGRAY
                    outlinePaint.strokeWidth = 2f * dp
                }
                map.overlays.add(linea)

                fun marcador(p: Punto, letra: String, color: Int) = Marker(map).apply {
                    position = GeoPoint(p.lat, p.lon)
                    icon = iconoLetra(map.context, letra, color)
                    setAnchor(0.25f, 0.5f)
                }
                map.overlays.add(marcador(o, "A", AZUL))
                map.overlays.add(marcador(d, "B", ROJO))
            }
            map.invalidate()
        }
    )
}
