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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.layer.overlay.Marker
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import org.mapsforge.map.rendertheme.InternalRenderTheme
import org.mapsforge.core.model.LatLong
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val MAP_URL = "https://download.mapsforge.org/maps/v5/south-america/ecuador.map"

@Composable
fun MapaMedidoresScreen(
    meters: List<MedidorEntity>, mruSummaries: List<MruResumen>, selectedMru: String,
    operatorGps: GpsPoint?, onReadMeter: (MedidorEntity) -> Unit, onRefreshGps: () -> Unit, onSelectMru: (String) -> Unit,
    isBatchRunning: Boolean, statusText: String,
) {
    val context = LocalContext.current
    var selectedMrus by remember { mutableStateOf(if (selectedMru.isBlank()) emptySet() else setOf(selectedMru)) }
    val visibleMeters = remember(meters, selectedMrus) { if (selectedMrus.isEmpty()) meters else meters.filter { it.mru in selectedMrus } }
    val file = remember { File(context.filesDir, "ecuador.map") }
    var ready by remember { mutableStateOf(file.exists() && file.length() > 1_000_000L) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<MedidorEntity?>(null) }
    val valid = remember(visibleMeters) { visibleMeters.filter { m -> m.latitud != null && m.longitud != null && m.latitud in -90.0..90.0 && m.longitud in -180.0..180.0 && !(m.latitud == 0.0 && m.longitud == 0.0) } }
    val green = visibleMeters.count { it.estadoLectura == "LEIDO" }
    val red = visibleMeters.count { it.estadoLectura == "ERROR" }
    val gray = visibleMeters.size - green - red

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("MAPA OFFLINE · ${if (selectedMru.isBlank()) "Todas las MRU" else "MRU $selectedMru"}", style = MaterialTheme.typography.titleMedium)
        Text("● $green leídos     ● $red errores     ● $gray pendientes", style = MaterialTheme.typography.bodySmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(mruSummaries, key = { it.mru }) { item ->
                FilterChip(selected = item.mru in selectedMrus, onClick = { val next = if (item.mru in selectedMrus) selectedMrus - item.mru else selectedMrus + item.mru; selectedMrus = next; onSelectMru(next.firstOrNull().orEmpty()) }, label = { Text(item.mru) })
            }
        }
        Text(if (selectedMrus.isEmpty()) "Mostrando todas las MRU" else "MRU seleccionadas: ${selectedMrus.size}", style = MaterialTheme.typography.bodySmall)
        if (!ready) {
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
                            val conn = URL(MAP_URL).openConnection() as HttpURLConnection
                            conn.connectTimeout = 20000
                            conn.readTimeout = 60000
                            try {
                                conn.connect()
                                check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
                                val total = conn.contentLengthLong
                                conn.inputStream.buffered().use { input ->
                                    temp.outputStream().buffered().use { output ->
                                        val b = ByteArray(65536); var done = 0L
                                        while (true) {
                                            val n = input.read(b); if (n < 0) break
                                            output.write(b, 0, n); done += n
                                            if (total > 0) progress = (done * 100 / total).toInt().coerceIn(0, 99)
                                        }
                                    }
                                }
                                check(temp.length() > 1_000_000L) { "Archivo incompleto" }
                                if (file.exists()) file.delete()
                                check(temp.renameTo(file)) { "No se pudo guardar el mapa" }
                            } finally { conn.disconnect() }
                        }
                        ready = true; progress = 100; message = "Mapa guardado"
                    } catch (e: Exception) {
                        message = "Error de descarga: ${e.message}"; File(context.filesDir, "ecuador.map.part").delete()
                    } finally { downloading = false }
                }
            }
        } else {
            Text("Mapa guardado · disponible sin conexión", color = Color(0xFF39C978), style = MaterialTheme.typography.bodySmall)
            key(valid.map { it.numeroSerie to it.estadoLectura }) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    AndroidGraphicFactory.createInstance(ctx.applicationContext)
                    MapView(ctx).apply {
                        val cache = AndroidUtil.createTileCache(ctx, "mapcache", model.displayModel.tileSize, 1f, model.frameBufferModel.overdrawFactor)
                        val layer = TileRendererLayer(cache, MapFile(file), model.mapViewPosition, AndroidGraphicFactory.INSTANCE)
                        layer.setXmlRenderTheme(InternalRenderTheme.DEFAULT)
                        layerManager.layers.add(layer)
                        fun markerBitmap(color: Int): org.mapsforge.core.graphics.Bitmap {
                            val drawable = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(color)
                                setStroke(3, android.graphics.Color.WHITE)
                                setSize(24, 24)
                                setBounds(0, 0, 24, 24)
                            }
                            return AndroidGraphicFactory.convertToBitmap(drawable)
                        }
                        val readIcon = markerBitmap(android.graphics.Color.rgb(35, 190, 105))
                        val errorIcon = markerBitmap(android.graphics.Color.rgb(235, 65, 75))
                        val pendingIcon = markerBitmap(android.graphics.Color.rgb(145, 155, 165))
                        valid.forEach { meter ->
                            val icon = when (meter.estadoLectura) {
                                "LEIDO" -> readIcon
                                "ERROR" -> errorIcon
                                else -> pendingIcon
                            }
                            layerManager.layers.add(Marker(LatLong(meter.latitud!!, meter.longitud!!), icon, 0, 0))
                        }
                        val center = operatorGps?.let { LatLong(it.latitude, it.longitude) } ?: valid.firstOrNull()?.let { LatLong(it.latitud!!, it.longitud!!) } ?: LatLong(0.0, -79.7)
                        setCenter(center); setZoomLevel(12.toByte())
                        setOnTouchListener { _, event ->
                            if (event.action == MotionEvent.ACTION_UP) {
                                val nearest = valid.mapNotNull { meter ->
                                    val point = mapViewProjection.toPixels(LatLong(meter.latitud!!, meter.longitud!!))
                                    point?.let {
                                        val dx = it.x - event.x
                                        val dy = it.y - event.y
                                        meter to (dx * dx + dy * dy)
                                    }
                                }.minByOrNull { it.second }
                                if (nearest != null && nearest.second < 900.0) chosen = nearest.first
                            }
                            false
                        }
                    }
                },
            )
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRefreshGps) { Text("Actualizar GPS") }
                Text("Con coordenadas: ${valid.size}/${visibleMeters.size}", style = MaterialTheme.typography.bodySmall)
            }
            Text("Medidores de esta selección · toca uno para leer", style = MaterialTheme.typography.titleSmall)
            LazyColumn(Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(valid, key = { it.numeroSerie }) { m ->
                    val bg = when (m.estadoLectura) { "LEIDO" -> Color(0xFF1B6B43); "ERROR" -> Color(0xFF8B252B); else -> MaterialTheme.colorScheme.surfaceVariant }
                    Row(Modifier.fillMaxWidth().background(bg, MaterialTheme.shapes.small).clickable { chosen = m }.padding(9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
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
