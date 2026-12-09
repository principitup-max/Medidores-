package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.data.MedidorEntity
import ec.gob.cnel.medidores.domain.GpsPoint
import ec.gob.cnel.medidores.domain.RouteFileParser
import kotlin.math.roundToInt

data class MeterRouteRow(val meter: MedidorEntity, val distanceMeters: Double?)

@Composable
fun RutaMedidoresScreen(
    meters: List<MedidorEntity>,
    operatorGps: GpsPoint?,
    radiusMeters: Int,
    onRadiusChange: (Int) -> Unit,
    isBatchRunning: Boolean,
    batchStatusText: String,
    onRefreshGps: () -> Unit,
    onImportExcelOrCsv: () -> Unit,
    onAddManualMeter: (numero: String, marca: String, lat: Double?, lon: Double?) -> Unit,
    onReadSingleMeter: (MedidorEntity) -> Unit,
    onReadRadiusBatch: (List<MedidorEntity>) -> Unit,
    onCancelBatch: () -> Unit,
    onExportDownload: () -> Unit = {},
) {
    var selectedMru by remember { mutableStateOf("TODAS") }
    var selectedMeters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var radiusText by remember { mutableStateOf(radiusMeters.toString()) }
    var manualNumero by remember { mutableStateOf("") }
    LaunchedEffect(radiusMeters) { radiusText = radiusMeters.toString() }

    val mruOptions = remember(meters) { meters.map { it.mru }.filter { it.isNotBlank() }.distinct().sorted() }
    val filtered = remember(meters, selectedMru) {
        if (selectedMru == "TODAS") meters else meters.filter { it.mru == selectedMru }
    }
    val sortedRows = remember(filtered, operatorGps) {
        filtered.map { meter ->
            val distance = if (operatorGps != null && meter.latitud != null && meter.longitud != null) {
                RouteFileParser.distanceMeters(operatorGps.latitude, operatorGps.longitude, meter.latitud, meter.longitud)
            } else null
            MeterRouteRow(meter, distance)
        }.sortedWith(compareBy<MeterRouteRow> { it.distanceMeters ?: Double.MAX_VALUE }.thenBy { it.meter.numeroSerie })
    }
    val nearbyRows = remember(sortedRows, radiusMeters) {
        sortedRows.filter { it.distanceMeters != null && it.distanceMeters <= radiusMeters.toDouble() }
    }
    val nearbyMeters = nearbyRows.map { it.meter }
    val selectedNearby = nearbyMeters.filter { it.numeroSerie in selectedMeters }
    val allSelected = nearbyMeters.isNotEmpty() && selectedNearby.size == nearbyMeters.size

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Muestreo por proximidad", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (operatorGps != null) "GPS: %.6f, %.6f · precisión ±${operatorGps.accuracyMeters?.roundToInt() ?: "?"} m".format(operatorGps.latitude, operatorGps.longitude)
                        else "GPS sin posición válida. Actualiza tu GPS.",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(onClick = onRefreshGps) { Text("Actualizar GPS") }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Planilla de ruta", style = MaterialTheme.typography.titleMedium)
                    Text("Importa .xls, .xlsx o CSV. La marca se detecta al comunicar con el medidor.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onImportExcelOrCsv, enabled = !isBatchRunning, modifier = Modifier.weight(1f)) { Text("Importar Excel") }
                        OutlinedButton(onClick = onExportDownload, enabled = !isBatchRunning, modifier = Modifier.weight(1f)) { Text("Exportar 1.8.0") }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Seleccionar MRU", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = selectedMru == "TODAS", onClick = { selectedMru = "TODAS"; selectedMeters = emptySet() }, label = { Text("Todas") })
                        mruOptions.forEach { mru ->
                            FilterChip(selected = selectedMru == mru, onClick = { selectedMru = mru; selectedMeters = emptySet() }, label = { Text(mru) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = radiusText,
                            onValueChange = { raw ->
                                radiusText = raw.filter(Char::isDigit)
                                radiusText.toIntOrNull()?.takeIf { it in 1..10000 }?.let(onRadiusChange)
                            },
                            label = { Text("Radio en metros") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${nearbyRows.size} cerca", modifier = Modifier.padding(top = 18.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                selectedMeters = if (allSelected) selectedMeters - nearbyMeters.map { it.numeroSerie }.toSet()
                                else selectedMeters + nearbyMeters.map { it.numeroSerie }
                            },
                            enabled = nearbyMeters.isNotEmpty() && !isBatchRunning,
                        ) { Text(if (allSelected) "Quitar selección" else "Seleccionar todos") }
                        Button(
                            onClick = { onReadRadiusBatch(selectedNearby) },
                            enabled = selectedNearby.isNotEmpty() && !isBatchRunning,
                        ) { Text("Leer seleccionados (${selectedNearby.size})") }
                        if (isBatchRunning) OutlinedButton(onClick = onCancelBatch) { Text("Cancelar") }
                    }
                    if (batchStatusText.isNotBlank()) Text(batchStatusText, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (operatorGps == null) {
            item { Card { Text("Activa GPS y pulsa Actualizar GPS para calcular la distancia.", modifier = Modifier.padding(14.dp)) } }
        } else if (nearbyRows.isEmpty()) {
            item { Card { Text("No hay medidores georreferenciados dentro de ${radiusMeters} m para ${selectedMru}.", modifier = Modifier.padding(14.dp)) } }
        }
        items(nearbyRows, key = { it.meter.numeroSerie }) { row ->
            val meter = row.meter
            val checked = meter.numeroSerie in selectedMeters
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { value ->
                            selectedMeters = if (value) selectedMeters + meter.numeroSerie else selectedMeters - meter.numeroSerie
                        },
                        enabled = !isBatchRunning,
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        Text("${meter.numeroSerie} · ${row.distanceMeters?.roundToInt()} m", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleSmall)
                        Text("Cuenta: ${meter.cuenta.ifBlank { "—" }} · MRU: ${meter.mru.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall)
                        Text("Marca: ${meter.marcaDetectada.ifBlank { "Pendiente" }} · ${meter.estadoLectura}", style = MaterialTheme.typography.bodySmall)
                        if (meter.ultimoValorPrincipal.isNotBlank()) Text("1.8.0: ${meter.ultimoValorPrincipal}", fontFamily = FontFamily.Monospace)
                    }
                    OutlinedButton(onClick = { onReadSingleMeter(meter) }, enabled = !isBatchRunning) { Text("Leer") }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Agregar medidor manual", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(value = manualNumero, onValueChange = { manualNumero = it }, label = { Text("Número de medidor") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(
                        onClick = {
                            if (manualNumero.isNotBlank()) {
                                onAddManualMeter(manualNumero.trim(), "AUTO", operatorGps?.latitude, operatorGps?.longitude)
                                manualNumero = ""
                            }
                        },
                        enabled = manualNumero.isNotBlank() && !isBatchRunning,
                    ) { Text("Agregar con mi GPS") }
                }
            }
        }
    }
}
