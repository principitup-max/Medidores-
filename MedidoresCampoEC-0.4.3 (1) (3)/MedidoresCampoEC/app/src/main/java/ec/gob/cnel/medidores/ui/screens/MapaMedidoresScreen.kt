package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import ec.gob.cnel.medidores.data.MedidorEntity
import ec.gob.cnel.medidores.data.MruResumen
import ec.gob.cnel.medidores.domain.GpsPoint
import ec.gob.cnel.medidores.domain.RouteFileParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.layer.overlay.Marker
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.core.model.LatLong
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val MAP_URL = "https://download.mapsforge.org/maps/v5/south-america/ecuador.map"

private class SelectionMapView(context: android.content.Context) : MapView(context) {
    var selectionRect: RectF? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(55, 40, 150, 255)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(40, 150, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        selectionRect?.let {
            canvas.drawRect(it, fillPaint)
            canvas.drawRect(it, borderPaint)
        }
    }
}

private class MapMarkerState {
    var metersRef: List<MedidorEntity>? = null
    var gps: GpsPoint? = null
    var onSelect: ((MedidorEntity) -> Unit)? = null
    var selectableMeters: List<MedidorEntity> = emptyList()
    var selectionMode: Boolean = false
    var onTapGroup: ((List<MedidorEntity>) -> Unit)? = null
    var onBoxGroup: ((List<MedidorEntity>) -> Unit)? = null
    val meterMarkers = mutableMapOf<String, Pair<MedidorEntity, Marker>>()
    var gpsMarker: Marker? = null
}

@Composable
fun MapaMedidoresScreen(
    meters: List<MedidorEntity>, mruSummaries: List<MruResumen>, selectedMru: String,
    operatorGps: GpsPoint?, onReadMeter: (MedidorEntity) -> Unit, onRefreshGps: () -> Unit, onSelectMru: (String) -> Unit,
    isBatchRunning: Boolean, statusText: String, onReadMeters: (List<MedidorEntity>) -> Unit,
    radiusMeters: Int, selectedPorcion: String, activeSource: String,
) {
    val context = LocalContext.current
    // Reiniciar la selección al cambiar el origen y sincronizarla con MainActivity.
    var selectedMrus by remember(activeSource) {
        mutableStateOf(if (selectedMru.isBlank()) emptySet() else setOf(selectedMru.trim()))
    }
    LaunchedEffect(activeSource, selectedMru) {
        if (selectedMru.isBlank()) selectedMrus = emptySet()
        else if (selectedMru !in selectedMrus) selectedMrus = setOf(selectedMru.trim())
    }
    val routeCodeRegex = remember { Regex("[^A-Z0-9]") }
    fun normalizeRouteCode(value: String): String =
        value.trim().uppercase().replace(routeCodeRegex, "")
    val scopedMeters = remember(meters, selectedMrus, selectedMru, selectedPorcion) {
        val effectiveMrus = selectedMrus.ifEmpty {
            if (selectedMru.isBlank()) emptySet() else setOf(selectedMru)
        }.map(::normalizeRouteCode).filter { it.isNotBlank() }.toSet()
        val byMru = if (effectiveMrus.isEmpty()) meters else meters.filter { meter ->
            val mru = normalizeRouteCode(meter.mru)
            val portion = normalizeRouteCode(meter.porcion)
            effectiveMrus.any { code -> mru == code || mru.startsWith(code) || portion == code }
        }
        if (selectedPorcion.isBlank()) byMru
        else {
            val code = normalizeRouteCode(selectedPorcion)
            byMru.filter { meter ->
                normalizeRouteCode(meter.porcion) == code ||
                    normalizeRouteCode(meter.mru).startsWith(code)
            }
        }
    }
    var gpuMap by remember { mutableStateOf(true) }
    var showAllProgress by remember { mutableStateOf(false) }
    // El radio GPS sirve para proximidad/lectura, nunca para ocultar puntos del mapa.
    // Siempre se dibujan todos los medidores de la MRU/porción seleccionada.
    val visibleMeters = scopedMeters
    val file = remember { File(context.filesDir, "ecuador.map") }
    var ready by remember { mutableStateOf(file.exists() && file.length() > 1_000_000L) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var chosen by remember(activeSource) { mutableStateOf<MedidorEntity?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedMeterIds by remember(activeSource) { mutableStateOf<Set<String>>(emptySet()) }
    val valid = remember(visibleMeters) { visibleMeters.filter { m -> m.latitud != null && m.longitud != null && m.latitud in -90.0..90.0 && m.longitud in -180.0..180.0 && !(m.latitud == 0.0 && m.longitud == 0.0) } }
    val selectedMeters = remember(valid, selectedMeterIds) { valid.filter { it.numeroSerie in selectedMeterIds } }
    val (green, red, gray) = remember(scopedMeters) {
        var read = 0
        var error = 0
        for (meter in scopedMeters) {
            when (meter.estadoLectura) {
                "LEIDO" -> read++
                "ERROR" -> error++
            }
        }
        Triple(read, error, scopedMeters.size - read - error)
    }
    val visibleGreen = green
    val visibleRed = red
    val visibleGray = gray

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("MAPA OFFLINE · ${if (selectedMru.isBlank()) "Todas las MRU" else "MRU $selectedMru"}", style = MaterialTheme.typography.titleMedium)
        val prologaDates = remember(meters, selectedMru) { meters.asSequence().filter { it.origen == "PROLOGA" && (selectedMru.isBlank() || it.mru == selectedMru) }.map { it.prologaFecha.take(10) }.filter { it.isNotBlank() }.distinct().sortedDescending().toList() }
        if (prologaDates.isNotEmpty()) Text("Fecha de ruta Prologa: ${prologaDates.joinToString()}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedButton(onClick = { showAllProgress = !showAllProgress }) {
                Text(if (showAllProgress) "Volver a mi radio" else "Ver avance total")
            }
            Text(if (showAllProgress) "$green leídos · $red errores · $gray pendientes" else "Radio " + radiusMeters + " m · " + visibleGreen + " leídos · " + visibleRed + " errores · " + visibleGray + " pendientes", style = MaterialTheme.typography.bodySmall)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(mruSummaries, key = { it.mru }) { item ->
                FilterChip(selected = item.mru in selectedMrus, onClick = { val next = if (item.mru in selectedMrus) selectedMrus - item.mru else selectedMrus + item.mru; selectedMrus = next; onSelectMru(next.firstOrNull().orEmpty()) }, label = { Text(item.mru) })
            }
        }
        Text(
            (if (selectedMrus.isEmpty()) "Todas las MRU" else "MRU seleccionadas: " + selectedMrus.size) +
                (if (selectedPorcion.isNotBlank()) " · Porción " + selectedPorcion else "") +
                (if (!showAllProgress && operatorGps == null) " · GPS no disponible: mostrando registros de la MRU" else ""),
            style = MaterialTheme.typography.bodySmall
        )
        FilterChip(selected = gpuMap, onClick = { gpuMap = !gpuMap }, label = { Text(if (gpuMap) "MapLibre · puntos offline" else "Mapsforge · calles offline") })
        if (!ready && !gpuMap) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mapa de Ecuador — incluye toda Esmeraldas", style = MaterialTheme.typography.titleSmall)
                    Text("Descarga aproximada: 125 MB. Se guarda en el teléfono para utilizarlo sin internet. No modifica el catastro ni las lecturas.", style = MaterialTheme.typography.bodySmall)
                    if (downloading) {
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        Text("$progress% · $message")
                    } else Button(onClick = { downloading = true; message = "Conectando…" }) { Text("Descargar mapa offline") }
                }
            }
            LaunchedEffect(downloading) {
                if (downloading) {
                    try {
                        withContext(Dispatchers.IO) {
                            val temp = File(context.filesDir, "ecuador.map.part")
                            val backup = File(context.filesDir, "ecuador.map.bak")
                            var completed = false
                            var lastError: Exception? = null

                            // Reanuda desde el último byte guardado. Si el servidor no admite Range,
                            // vuelve a iniciar de forma segura sin borrar el mapa operativo.
                            for (attempt in 1..8) {
                                var conn: HttpURLConnection? = null
                                try {
                                    val offset = temp.takeIf { it.exists() }?.length() ?: 0L
                                    conn = (URL(MAP_URL).openConnection() as HttpURLConnection).apply {
                                        connectTimeout = 60000
                                        readTimeout = 300000
                                        instanceFollowRedirects = true
                                        setRequestProperty("Accept-Encoding", "identity")
                                        setRequestProperty("User-Agent", "MedidoresCampoEC/0.4.3")
                                        setRequestProperty("Connection", "close")
                                        if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                                    }
                                    conn.connect()
                                    val code = conn.responseCode
                                    check(code == HttpURLConnection.HTTP_OK || code == HttpURLConnection.HTTP_PARTIAL) {
                                        "Servidor HTTP $code"
                                    }
                                    val append = offset > 0L && code == HttpURLConnection.HTTP_PARTIAL
                                    if (offset > 0L && !append) temp.delete()

                                    val rangeTotal = Regex("/(\\d+)$")
                                        .find(conn.getHeaderField("Content-Range").orEmpty())
                                        ?.groupValues?.getOrNull(1)?.toLongOrNull()
                                    val expectedTotal = rangeTotal ?: conn.contentLengthLong.let {
                                        if (it > 0L) it + if (append) offset else 0L else -1L
                                    }
                                    var downloaded = if (append) offset else 0L
                                    var lastUiUpdate = System.nanoTime()
                                    var lastSpeedBytes = downloaded
                                    var lastSpeedTime = lastUiUpdate
                                    val buffer = ByteArray(256 * 1024)

                                    conn.inputStream.buffered(256 * 1024).use { input ->
                                        FileOutputStream(temp, append).buffered(256 * 1024).use { output ->
                                            while (true) {
                                                val count = input.read(buffer)
                                                if (count < 0) break
                                                output.write(buffer, 0, count)
                                                downloaded += count
                                                val now = System.nanoTime()
                                                if (now - lastUiUpdate >= 500_000_000L) {
                                                    output.flush()
                                                    val seconds = (now - lastSpeedTime) / 1_000_000_000.0
                                                    val mbps = if (seconds > 0) ((downloaded - lastSpeedBytes) / seconds / 1024.0 / 1024.0) else 0.0
                                                    val percent = if (expectedTotal > 0L) (downloaded * 100 / expectedTotal).toInt().coerceIn(0, 99) else 0
                                                    progress = percent
                                                    message = "${downloaded / 1024 / 1024} MB" +
                                                        (if (expectedTotal > 0L) " / ${expectedTotal / 1024 / 1024} MB" else "") +
                                                        " · ${"%.2f".format(java.util.Locale.US, mbps)} MB/s"
                                                    lastUiUpdate = now
                                                    lastSpeedTime = now
                                                    lastSpeedBytes = downloaded
                                                }
                                            }
                                        }
                                    }
                                    check(temp.length() > 1_000_000L) { "El servidor entregó un archivo incompleto" }
                                    if (expectedTotal > 0L) {
                                        check(temp.length() == expectedTotal) {
                                            "Descarga incompleta: ${temp.length()} de $expectedTotal bytes. Se conservará para reanudar."
                                        }
                                    }

                                    // Sustitución con respaldo: el mapa anterior solo se elimina
                                    // después de confirmar que el nuevo archivo quedó en su lugar.
                                    if (backup.exists()) backup.delete()
                                    if (file.exists()) check(file.renameTo(backup)) { "No se pudo respaldar el mapa anterior" }
                                    if (!temp.renameTo(file)) {
                                        if (backup.exists()) backup.renameTo(file)
                                        error("No se pudo instalar el mapa descargado")
                                    }
                                    backup.delete()
                                    completed = true
                                    break
                                } catch (e: Exception) {
                                    lastError = e
                                    if (attempt < 8) {
                                        message = "Conexión interrumpida; conservando ${temp.length() / 1024 / 1024} MB y reanudando ($attempt/7)…"
                                        Thread.sleep((attempt * 2000L).coerceAtMost(15000L))
                                    }
                                } finally {
                                    conn?.disconnect()
                                }
                            }
                            check(completed) { lastError?.message ?: "No se pudo completar la descarga" }
                        }
                        ready = true
                        progress = 100
                        message = "Mapa descargado y guardado"
                    } catch (e: Exception) {
                        message = "Descarga pausada: ${e.message}. Pulsa reanudar para continuar."
                    } finally {
                        downloading = false
                    }
                }
            }
        } else {
            Text(if (gpuMap) "MapLibre · puntos sin conexión (sin calles)" else "Mapa guardado · disponible sin conexión", color = Color(0xFF39C978), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                FilterChip(
                    selected = selectionMode,
                    onClick = { selectionMode = !selectionMode },
                    label = { Text(if (selectionMode) "Modo selección activo" else "Seleccionar en mapa") },
                )
                OutlinedButton(onClick = { selectedMeterIds = emptySet() }, enabled = selectedMeterIds.isNotEmpty()) { Text("Limpiar") }
                Button(
                    onClick = { onReadMeters(selectedMeters); selectionMode = false },
                    enabled = selectedMeters.isNotEmpty() && !isBatchRunning,
                ) { Text("Leer (" + selectedMeters.size + ")") }
            }
            if (selectionMode) {
                Text("Selecciona medidores tocando sus puntos. Puedes seguir moviendo y acercando el mapa normalmente.", style = MaterialTheme.typography.bodySmall)
            }
            if (gpuMap) {
                GpuMeterMap(valid, operatorGps, Modifier.fillMaxWidth().weight(1f)) { group ->
                    if (selectionMode) {
                        val ids = group.map { it.numeroSerie }.toSet()
                        selectedMeterIds = if (ids.all { it in selectedMeterIds }) selectedMeterIds - ids else selectedMeterIds + ids
                    } else chosen = group.firstOrNull()
                }
            } else AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    AndroidGraphicFactory.createInstance(ctx.applicationContext)
                    SelectionMapView(ctx).apply {
                        val cache = AndroidUtil.createTileCache(ctx, "mapcache", model.displayModel.tileSize, 1f, model.frameBufferModel.overdrawFactor)
                        val layer = TileRendererLayer(cache, MapFile(file), model.mapViewPosition, AndroidGraphicFactory.INSTANCE)
                        layer.setXmlRenderTheme(MapsforgeThemes.DEFAULT)
                        layerManager.layers.add(layer)
                        // Priorizar la ruta: el GPS del operador puede estar lejos de sus medidores.
                        val center = valid.firstOrNull()?.let { LatLong(it.latitud!!, it.longitud!!) }
                            ?: operatorGps?.let { LatLong(it.latitude, it.longitude) }
                            ?: LatLong(0.0, -79.7)
                        setCenter(center)
                        setZoomLevel(12.toByte())
                        // Mapsforge mantiene la rotación desactivada por defecto.
                        // Habilitar giro con dos dedos sin perder pan ni zoom.
                        touchGestureHandler.setRotationEnabled(true)
                        tag = MapMarkerState()
                    }
                },
                update = { map ->
                    val state = (map.tag as? MapMarkerState) ?: MapMarkerState().also { map.tag = it }
                    state.onSelect = { meter -> chosen = meter }
                    state.selectableMeters = valid
                    state.selectionMode = selectionMode
                    state.onTapGroup = { group ->
                        val ids = group.map { it.numeroSerie }.toSet()
                        selectedMeterIds = if (ids.all { it in selectedMeterIds }) selectedMeterIds - ids else selectedMeterIds + ids
                    }
                    state.onBoxGroup = { group -> selectedMeterIds = selectedMeterIds + group.map { it.numeroSerie } }
                    // No instalar OnTouchListener: Mapsforge debe recibir todos los gestos
                    // para desplazar, acercar y girar el mapa de forma nativa.
                    var changed = false

                    // Los marcadores de medidores solo se reconstruyen cuando cambia la lista.
                    // Una recomposición por selección/GPS ya no vuelve a dibujar miles de puntos.
                    if (state.metersRef !== valid) {
                        val incoming = valid.associateBy { it.numeroSerie }
                        val obsolete = state.meterMarkers.keys.filter { id ->
                            incoming[id] != state.meterMarkers[id]?.first
                        }
                        obsolete.forEach { id ->
                            state.meterMarkers.remove(id)?.second?.let { marker ->
                                map.layerManager.layers.remove(marker)
                                marker.onDestroy()
                            }
                        }

                        fun markerBitmap(color: Int, size: Int = 24): org.mapsforge.core.graphics.Bitmap {
                            val drawable = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(color)
                                setStroke(3, android.graphics.Color.WHITE)
                                setSize(size, size)
                                setBounds(0, 0, size, size)
                            }
                            return AndroidGraphicFactory.convertToBitmap(drawable)
                        }

                        valid.forEach { meter ->
                            if (state.meterMarkers.containsKey(meter.numeroSerie)) return@forEach
                            val icon = markerBitmap(when (meter.estadoLectura) {
                                "LEIDO" -> android.graphics.Color.rgb(45, 190, 110)
                                "ERROR" -> android.graphics.Color.rgb(235, 65, 75)
                                else -> android.graphics.Color.rgb(145, 155, 165)
                            })
                            val marker = object : Marker(
                                LatLong(meter.latitud!!, meter.longitud!!), icon, 0, 0
                            ) {
                                override fun onTap(
                                    tapLatLong: LatLong,
                                    layerXY: org.mapsforge.core.model.Point,
                                    tapXY: org.mapsforge.core.model.Point,
                                ): Boolean {
                                    if (kotlin.math.abs(layerXY.x - tapXY.x) <= 48.0 && kotlin.math.abs(layerXY.y - tapXY.y) <= 48.0) {
                                        if (state.selectionMode) {
                                            val group = state.selectableMeters.filter {
                                                kotlin.math.abs(it.latitud!! - meter.latitud!!) < 0.0000001 &&
                                                    kotlin.math.abs(it.longitud!! - meter.longitud!!) < 0.0000001
                                            }
                                            state.onTapGroup?.invoke(group)
                                        } else {
                                            state.onSelect?.invoke(meter)
                                        }
                                        return true
                                    }
                                    return false
                                }
                            }
                            map.layerManager.layers.add(marker)
                            state.meterMarkers[meter.numeroSerie] = meter to marker
                        }
                        state.metersRef = valid
                        changed = true
                    }

                    // El punto GPS se actualiza de forma independiente de los medidores.
                    if (state.gps != operatorGps) {
                        state.gpsMarker?.let { map.layerManager.layers.remove(it) }
                        state.gpsMarker = null
                        operatorGps?.let { gps ->
                            val drawable = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(android.graphics.Color.rgb(45, 135, 255))
                                setStroke(4, android.graphics.Color.WHITE)
                                setSize(30, 30)
                                setBounds(0, 0, 30, 30)
                            }
                            val icon = AndroidGraphicFactory.convertToBitmap(drawable)
                            val marker = Marker(LatLong(gps.latitude, gps.longitude), icon, 0, 0)
                            map.layerManager.layers.add(marker)
                            state.gpsMarker = marker
                        }
                        state.gps = operatorGps
                        changed = true
                    }

                    if (changed) map.layerManager.redrawLayers()
                },
            )
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRefreshGps) { Text("Actualizar GPS") }
                Text("En mapa: " + valid.size + "/" + visibleMeters.size, style = MaterialTheme.typography.bodySmall)
            }
            Text("Medidores de esta selección · toca uno para leer", style = MaterialTheme.typography.titleSmall)
            LazyColumn(Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(valid, key = { it.numeroSerie }) { m ->
                    val bg = when (m.estadoLectura) { "LEIDO" -> Color(0xFF1B6B43); "ERROR" -> Color(0xFF8B252B); else -> MaterialTheme.colorScheme.surfaceVariant }
                    Row(Modifier.fillMaxWidth().background(if (m.numeroSerie in selectedMeterIds) Color(0xFF174D78) else bg, MaterialTheme.shapes.small).clickable { chosen = m }.padding(9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(m.numeroSerie)
                            Text("${m.nombreCliente} · ${m.estadoLectura}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (chosen?.numeroSerie == m.numeroSerie) Text("Seleccionado")
                    }
                }
            }
            chosen?.let { Button(onClick = { onReadMeter(it) }, enabled = !isBatchRunning, modifier = Modifier.fillMaxWidth()) { Text("Leer ${it.numeroSerie}") } }
            if (statusText.isNotBlank()) Text(statusText, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun GpuMeterMap(
    meters: List<MedidorEntity>, gps: GpsPoint?, modifier: Modifier,
    onTap: (List<MedidorEntity>) -> Unit,
) {
    val context = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val currentTap by rememberUpdatedState(onTap)
    val currentMeters by rememberUpdatedState(meters)
    val view = remember {
        org.maplibre.android.MapLibre.getInstance(context.applicationContext)
        org.maplibre.android.maps.MapView(context).apply { onCreate(null) }
    }
    var style by remember { mutableStateOf<org.maplibre.android.maps.Style?>(null) }
    var map by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    DisposableEffect(view, owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> view.onStart()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> view.onResume()
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> view.onPause()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        view.getMapAsync { native ->
            map = native
            native.setStyle(org.maplibre.android.maps.Style.Builder().fromJson(
                """{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"#26333d"}}]}"""
            )) { loaded ->
                loaded.addSource(org.maplibre.android.style.sources.GeoJsonSource("meters"))
                loaded.addSource(org.maplibre.android.style.sources.GeoJsonSource("gps"))
                loaded.addLayer(org.maplibre.android.style.layers.CircleLayer("meter-points", "meters").withProperties(
                    org.maplibre.android.style.layers.PropertyFactory.circleRadius(6f),
                    org.maplibre.android.style.layers.PropertyFactory.circleColor(org.maplibre.android.style.expressions.Expression.get("color")),
                    org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth(1f),
                    org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor("#ffffff")
                ))
                loaded.addLayer(org.maplibre.android.style.layers.CircleLayer("gps-point", "gps").withProperties(
                    org.maplibre.android.style.layers.PropertyFactory.circleRadius(9f),
                    org.maplibre.android.style.layers.PropertyFactory.circleColor("#298aff")
                ))
                style = loaded
            }
            native.addOnMapClickListener { location ->
                val hits = native.queryRenderedFeatures(native.projection.toScreenLocation(location), "meter-points")
                val ids = hits.mapNotNull { it.getStringProperty("serial") }.toSet()
                val group = currentMeters.filter { it.numeroSerie in ids }
                if (group.isNotEmpty()) currentTap(group)
                group.isNotEmpty()
            }
        }
        onDispose {
            owner.lifecycle.removeObserver(observer)
            if (owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) view.onPause()
            if (owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    val features = remember(meters) {
        meters.map { meter ->
            org.maplibre.geojson.Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(meter.longitud!!, meter.latitud!!)).apply {
                addStringProperty("serial", meter.numeroSerie)
                addStringProperty("color", when (meter.estadoLectura) {
                    "LEIDO" -> "#2dbe6e"
                    "ERROR" -> "#eb414b"
                    else -> "#ffffff"
                })
            }
        }
    }
    LaunchedEffect(style, features) {
        style?.getSourceAs<org.maplibre.android.style.sources.GeoJsonSource>("meters")
            ?.setGeoJson(org.maplibre.geojson.FeatureCollection.fromFeatures(features))
    }
    LaunchedEffect(style, gps) {
        val points = gps?.let { listOf(org.maplibre.geojson.Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(it.longitude, it.latitude))) }.orEmpty()
        style?.getSourceAs<org.maplibre.android.style.sources.GeoJsonSource>("gps")
            ?.setGeoJson(org.maplibre.geojson.FeatureCollection.fromFeatures(points))
    }
    val first = meters.firstOrNull()
    LaunchedEffect(map, first?.mru) {
        map?.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
            .target(org.maplibre.android.geometry.LatLng(first?.latitud ?: gps?.latitude ?: 0.0, first?.longitud ?: gps?.longitude ?: -79.7))
            .zoom(14.0).build()
    }
    AndroidView(factory = { view }, modifier = modifier)
}
