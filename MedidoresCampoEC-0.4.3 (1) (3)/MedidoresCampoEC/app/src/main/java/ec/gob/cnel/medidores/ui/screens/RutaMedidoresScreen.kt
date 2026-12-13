package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.data.MedidorEntity
import ec.gob.cnel.medidores.data.JornadaResumen
import ec.gob.cnel.medidores.domain.GpsPoint
import ec.gob.cnel.medidores.domain.RouteFileParser
import kotlin.math.roundToInt

data class MeterRouteRow(
    val meter: MedidorEntity,
    val distanceMeters: Double?,
)

@Composable
fun RutaMedidoresScreen(
    meters: List<MedidorEntity>,
    availableMrus: List<String>,
    selectedMru: String,
    onSelectMru: (String) -> Unit,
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
    jornadas: List<JornadaResumen> = emptyList(),
    exportedDays: Set<String> = emptySet(),
    onExportDay: (String) -> Unit = {},
    onDeleteDay: (String) -> Unit = {},
) {
    var manualNumero by remember { mutableStateOf("") }
    var manualMarca by remember { mutableStateOf("AUTO") }
    var manualLat by remember { mutableStateOf("") }
    var manualLon by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    var mruMenuExpanded by remember { mutableStateOf(false) }

    deleteCandidate?.let { day ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Borrar jornada $day") },
            text = { Text("Se eliminarán del teléfono las lecturas de todas las MRU de ese día. El catastro y las demás jornadas permanecerán intactos. Asegúrate de haber guardado el CSV.") },
            confirmButton = {
                TextButton(onClick = { onDeleteDay(day); deleteCandidate = null }) { Text("Borrar lecturas") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancelar") }
            },
        )
    }

    val brandChoices = listOf("AUTO", "NINGBO", "XLE", "SUNRISE", "WASION", "SANXING", "JIANAN", "STAR", "STAR34")

    val sortedRows: List<MeterRouteRow> = remember(meters, operatorGps) {
        meters.map { m ->
            val dist = if (operatorGps != null && m.latitud != null && m.longitud != null) {
                RouteFileParser.distanceMeters(
                    operatorGps.latitude,
                    operatorGps.longitude,
                    m.latitud,
                    m.longitud,
                )
            } else {
                null
            }
            MeterRouteRow(m, dist)
        }.sortedWith(compareBy<MeterRouteRow> { it.distanceMeters ?: Double.MAX_VALUE }.thenBy { it.meter.numeroSerie })
    }

    val targetsInRadius = remember(sortedRows, radiusMeters) {
        sortedRows
            .filter { row ->
                row.meter.estadoLectura != "LEIDO" &&
                    (row.distanceMeters == null || row.distanceMeters <= radiusMeters.toDouble())
            }
            .map { it.meter }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Selecciona la MRU de trabajo", style = MaterialTheme.typography.titleMedium)
                androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = selectedMru.ifBlank { "Seleccionar MRU" },
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("MRU") },
                    )
                    androidx.compose.material3.TextButton(
                        onClick = { mruMenuExpanded = true },
                        modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd),
                    ) { Text("Elegir") }
                    DropdownMenu(
                        expanded = mruMenuExpanded,
                        onDismissRequest = { mruMenuExpanded = false },
                    ) {
                        availableMrus.forEach { mru ->
                            DropdownMenuItem(
                                text = { Text(mru) },
                                onClick = { onSelectMru(mru); mruMenuExpanded = false },
                            )
                        }
                    }
                }
                Text(
                    if (selectedMru.isBlank()) "Selecciona una MRU para cargar únicamente sus medidores."
                    else "MRU $selectedMru · ${meters.size} medidores cargados",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ruta Excel / Cercanía GPS",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        text = if (operatorGps != null) {
                            "Tu GPS: %.5f, %.5f".format(operatorGps.latitude, operatorGps.longitude)
                        } else {
                            "GPS sin fijar (pulsa Actualizar GPS)"
                        },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(onClick = onRefreshGps) {
                    Text("GPS")
                }
            }
        }

        // Importar Excel/CSV + lectura automática en radio X
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onExportDownload,
                            enabled = !isBatchRunning,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Exportar kWh")
                        }
                        OutlinedButton(
                            onClick = onImportExcelOrCsv,
                            enabled = !isBatchRunning,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Importar Excel / CSV")
                        }
                        if (isBatchRunning) {
                            Button(onClick = onCancelBatch) {
                                Text("Cancelar")
                            }
                        } else {
                            Button(
                                onClick = { onReadRadiusBatch(targetsInRadius) },
                                enabled = targetsInRadius.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Leer Radio (${targetsInRadius.size})")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Radio automático: $radiusMeters m",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(50, 100, 250, 500, 1000).forEach { r ->
                            FilterChip(
                                selected = radiusMeters == r,
                                onClick = { onRadiusChange(r) },
                                label = { Text("${r}m") },
                            )
                        }
                    }
                    if (batchStatusText.isNotEmpty()) {
                        Text(
                            text = batchStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        item {
            Text("Jornadas diarias · todas las MRU del día", style = MaterialTheme.typography.titleMedium)
            Text("Las lecturas se agrupan por fecha, aunque recorras varias porciones o MRU.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(jornadas, key = { it.fecha }) { jornada ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(jornada.fecha, style = MaterialTheme.typography.titleMedium)
                    Text("${jornada.cantidad} lecturas guardadas · todas las MRU", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onExportDay(jornada.fecha) }, enabled = !isBatchRunning, modifier = Modifier.weight(1f)) {
                            Text("Exportar día")
                        }
                        OutlinedButton(
                            onClick = { deleteCandidate = jornada.fecha },
                            enabled = !isBatchRunning && exportedDays.contains(jornada.fecha),
                            modifier = Modifier.weight(1f),
                        ) { Text("Borrar del teléfono") }
                    }
                    if (exportedDays.contains(jornada.fecha)) {
                        Text("CSV guardado en esta sesión. Ya puedes borrar las lecturas si verificaste el archivo.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Ingreso manual uno por uno
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Ingresar Medidor Manual",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    OutlinedTextField(
                        value = manualNumero,
                        onValueChange = { manualNumero = it },
                        label = { Text("Número de medidor") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Marca de referencia (la respuesta /?ID! confirma la real):", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        brandChoices.take(4).forEach { b ->
                            FilterChip(
                                selected = manualMarca == b,
                                onClick = { manualMarca = b },
                                label = { Text(b) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        brandChoices.drop(4).take(4).forEach { b ->
                            FilterChip(
                                selected = manualMarca == b,
                                onClick = { manualMarca = b },
                                label = { Text(b) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        brandChoices.drop(8).forEach { b ->
                            FilterChip(
                                selected = manualMarca == b,
                                onClick = { manualMarca = b },
                                label = { Text(b) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = manualLat,
                            onValueChange = { manualLat = it },
                            label = { Text("Latitud (opc.)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = manualLon,
                            onValueChange = { manualLon = it },
                            label = { Text("Longitud (opc.)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (operatorGps != null) {
                                    manualLat = operatorGps.latitude.toString()
                                    manualLon = operatorGps.longitude.toString()
                                }
                            },
                            enabled = operatorGps != null,
                        ) {
                            Text("Usar mi GPS")
                        }
                        Button(
                            onClick = {
                                val clean = manualNumero.trim()
                                if (clean.isNotEmpty()) {
                                    onAddManualMeter(
                                        clean,
                                        manualMarca,
                                        manualLat.toDoubleOrNull(),
                                        manualLon.toDoubleOrNull(),
                                    )
                                    manualNumero = ""
                                }
                            },
                            enabled = manualNumero.isNotBlank(),
                        ) {
                            Text("Agregar a Ruta")
                        }
                    }
                }
            }
        }

        // Lista ordenada por cercanía
        items(sortedRows, key = { it.meter.numeroSerie }) { row ->
            val m = row.meter
            val distText = row.distanceMeters?.let { "${it.roundToInt()} m" } ?: "Sin coords"
            val inRadius = row.distanceMeters == null || row.distanceMeters <= radiusMeters
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${m.numeroSerie} · $distText",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Cuenta: ${m.cuenta.ifBlank { "—" }} · MRU: ${m.mru.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "Ref: ${m.marcaReferencia} · Detectada: ${m.marcaDetectada.ifEmpty { "—" }} · ${m.estadoLectura}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (m.ultimoValorPrincipal.isNotEmpty()) {
                            Text(
                                text = "Último valor: ${m.ultimoValorPrincipal}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (!inRadius) {
                            Text(
                                text = "Fuera de radio ($radiusMeters m)",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onReadSingleMeter(m) },
                        enabled = !isBatchRunning,
                    ) {
                        Text("Leer")
                    }
                }
            }
        }
    }
}
