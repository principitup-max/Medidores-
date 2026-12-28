package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ec.gob.cnel.medidores.data.MedidorEntity
import ec.gob.cnel.medidores.data.JornadaResumen
import ec.gob.cnel.medidores.data.MruResumen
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
    mruSummaries: List<MruResumen>,
    selectedMru: String,
    onSelectMru: (String) -> Unit,
    selectedPorcion: String,
    onSelectPorcion: (String) -> Unit,
    portionChoices: List<String>,
    operatorGps: GpsPoint?,
    radiusMeters: Int,
    onRadiusChange: (Int) -> Unit,
    isBatchRunning: Boolean,
    isImporting: Boolean,
    batchStatusText: String,
    activeSource: String,
    onRefreshGps: () -> Unit,
    onImportExcelOrCsv: () -> Unit,
    onImportIsu: (String) -> Unit,
    onImportProloga: (String) -> Unit,
    onSendIsu: (List<MedidorEntity>) -> Unit,
    onAddManualMeter: (numero: String, marca: String, lat: Double?, lon: Double?) -> Unit,
    onUpdateMeterBrand: (MedidorEntity, String) -> Unit,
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
    var manualBrandMenuExpanded by remember { mutableStateOf(false) }
    var manualLat by remember { mutableStateOf("") }
    var manualLon by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    var mruMenuExpanded by remember { mutableStateOf(false) }
    var porcionMenuExpanded by remember { mutableStateOf(false) }
    var showIsuDialog by remember { mutableStateOf(false) }
    var isuReaderCode by remember { mutableStateOf("") }
    var showPrologaDialog by remember { mutableStateOf(false) }
    var prologaReaderCode by remember { mutableStateOf("") }

    if (showIsuDialog) {
        AlertDialog(
            onDismissRequest = { showIsuDialog = false },
            title = { Text("Importar asignación ISU") },
            text = {
                OutlinedTextField(
                    value = isuReaderCode,
                    onValueChange = { isuReaderCode = it.filter { ch -> ch.isLetterOrDigit() || ch.code == 45 || ch.code == 95 }.take(30) },
                    label = { Text("Código del lector") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val code = isuReaderCode.trim()
                    if (code.isNotBlank()) { onImportIsu(code); showIsuDialog = false }
                }, enabled = isuReaderCode.isNotBlank()) { Text("Descargar") }
            },
            dismissButton = { TextButton(onClick = { showIsuDialog = false }) { Text("Cancelar") } },
        )
    }

    if (showPrologaDialog) {
        AlertDialog(
            onDismissRequest = { showPrologaDialog = false },
            title = { Text("Descargar Prologa") },
            text = {
                OutlinedTextField(
                    value = prologaReaderCode,
                    onValueChange = { prologaReaderCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(12) },
                    label = { Text("Código del lector (ej. H28)") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val code = prologaReaderCode.trim()
                    if (code.isNotBlank()) { onImportProloga(code); showPrologaDialog = false }
                }, enabled = prologaReaderCode.isNotBlank()) { Text("Descargar") }
            },
            dismissButton = { TextButton(onClick = { showPrologaDialog = false }) { Text("Cancelar") } },
        )
    }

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

    // Familias con perfil de lectura implementado; no depender de las marcas presentes en Excel/ISU.
    val brandChoices = listOf("AUTO", "STAR", "STAR34", "NINGBO", "JIANAN", "SANXING", "WASION", "XLE", "SUNRISE")

    val visibleMeters = remember(meters, selectedPorcion) { if (selectedPorcion.isBlank()) meters else meters.filter { it.porcion.trim() == selectedPorcion } }
    val pendingIsuUploads = remember(visibleMeters) { visibleMeters.filter { it.origen == "ISU" && it.estadoLectura == "LEIDO" && !it.isuEnviado && it.ultimoValorPrincipal.startsWith("1.8.0=") } }

    val missingCoordsCount = visibleMeters.count { meter ->
        meter.latitud == null || meter.longitud == null ||
            meter.latitud !in -90.0..90.0 || meter.longitud !in -180.0..180.0 ||
            (meter.latitud == 0.0 && meter.longitud == 0.0)
    }

    // Evita recalcular y ordenar toda la MRU en cada pequeña variación del GPS.
    // La cercanía se actualiza cuando el usuario se desplaza aproximadamente 11 m.
    val gpsSortKey = operatorGps?.let {
        "${(it.latitude * 10000).roundToInt()}:${(it.longitude * 10000).roundToInt()}"
    }
    val sortedRows: List<MeterRouteRow> = remember(visibleMeters, gpsSortKey) {
        val gpsForSort = operatorGps
        visibleMeters.mapNotNull { m ->
            val lat = m.latitud
            val lon = m.longitud
            if (lat == null || lon == null || lat !in -90.0..90.0 ||
                lon !in -180.0..180.0 || (lat == 0.0 && lon == 0.0)
            ) return@mapNotNull null
            val dist = gpsForSort?.let {
                RouteFileParser.distanceMeters(it.latitude, it.longitude, lat, lon)
            }
            MeterRouteRow(m, dist)
        }.sortedWith(compareBy<MeterRouteRow> { it.distanceMeters ?: Double.MAX_VALUE }.thenBy { it.meter.numeroSerie })
    }

    // Distancia aproximada al centro geográfico de la MRU; evita recorrer miles de medidores en cada recomposición.
    val rankedMrus = remember(mruSummaries, operatorGps) {
        mruSummaries.map { summary ->
            val distance = if (operatorGps != null && summary.latitud != null && summary.longitud != null) {
                RouteFileParser.distanceMeters(operatorGps.latitude, operatorGps.longitude, summary.latitud, summary.longitud)
            } else null
            summary to distance
        }.sortedWith(compareBy<Pair<MruResumen, Double?>> { it.second ?: Double.MAX_VALUE }.thenBy { it.first.mru })
    }
    val nearestMru = rankedMrus.firstOrNull { it.second != null }

    val targetsInRadius = remember(sortedRows, radiusMeters) {
        sortedRows
            .filter { row ->
                row.meter.estadoLectura != "LEIDO" &&
                    row.distanceMeters != null && row.distanceMeters <= radiusMeters.toDouble()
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
                Text("MRU de trabajo", style = MaterialTheme.typography.titleMedium)
                androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { mruMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (selectedMru.isBlank()) "Elegir cualquier MRU" else "MRU $selectedMru  ▾")
                    }
                    DropdownMenu(
                        expanded = mruMenuExpanded,
                        onDismissRequest = { mruMenuExpanded = false },
                    ) {
                        rankedMrus.forEach { (summary, distance) ->
                            DropdownMenuItem(
                                text = {
                                    val distanceLabel = distance?.let { " · ${it.roundToInt()} m" } ?: " · GPS pendiente"
                                    Text("${summary.mru}$distanceLabel · ${summary.cantidad} medidores")
                                },
                                onClick = { onSelectMru(summary.mru); mruMenuExpanded = false },
                            )
                        }
                    }
                }
                if (nearestMru != null) {
                    Text(
                        "MRU más cercana (medidor individual): ${nearestMru.first.mru} · ${nearestMru.second!!.roundToInt()} m",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (selectedMru.isBlank()) {
                    Text("Elige una MRU; se muestran únicamente sus medidores.")
                } else {
                    Text("MRU $selectedMru · ${visibleMeters.size} registros · ${sortedRows.size} con coordenadas · $missingCoordsCount sin coordenadas válidas", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { porcionMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (selectedPorcion.isBlank()) "Todas las porciones ▾" else "Porción $selectedPorcion ▾")
                        }
                        DropdownMenu(expanded = porcionMenuExpanded, onDismissRequest = { porcionMenuExpanded = false }) {
                            DropdownMenuItem(text = { Text("Todas las porciones") }, onClick = { onSelectPorcion(""); porcionMenuExpanded = false })
                            portionChoices.forEach { portion ->
                                DropdownMenuItem(text = { Text("Porción $portion") }, onClick = { onSelectPorcion(portion); porcionMenuExpanded = false })
                            }
                        }
                    }
                }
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
                            "Tu GPS: %.6f, %.6f · precisión ±${operatorGps.accuracyMeters?.roundToInt()?.toString() ?: "?"} m".format(operatorGps.latitude, operatorGps.longitude)
                        } else {
                            "GPS buscando ubicación nueva…"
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
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = onExportDownload, enabled = !isBatchRunning && !isImporting, modifier = Modifier.weight(1f).height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                Text("Exportar", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(onClick = onImportExcelOrCsv, enabled = !isBatchRunning && !isImporting, modifier = Modifier.weight(1f).height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                Text("Importar Excel", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { isuReaderCode = ""; showIsuDialog = true }, enabled = !isBatchRunning && !isImporting, modifier = Modifier.weight(1f).height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                Text("Importar ISU", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            if (isBatchRunning) {
                                Button(onClick = onCancelBatch, modifier = Modifier.weight(1f).height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                    Text("Cancelar lectura", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                            } else if (isImporting) {
                                OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f).height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                            } else {
                                Button(onClick = { onReadRadiusBatch(targetsInRadius) }, enabled = targetsInRadius.isNotEmpty(), modifier = Modifier.weight(1f).height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                    Text("Leer rápido (${targetsInRadius.size})", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { prologaReaderCode = ""; showPrologaDialog = true },
                                enabled = !isBatchRunning && !isImporting,
                                modifier = Modifier.fillMaxWidth().height(42.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text("Descargar Pro", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        if (activeSource == "ISU") {
                            Spacer(modifier = Modifier.height(6.dp))
                            Button(
                                onClick = { onSendIsu(pendingIsuUploads) },
                                enabled = !isBatchRunning && !isImporting && pendingIsuUploads.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                            ) {
                                Text("Enviar a ISU (${pendingIsuUploads.size})", fontSize = 13.sp, maxLines = 1)
                            }
                            Text(
                                "Envía directamente las lecturas 1.8.0 guardadas de esta MRU/porción. Las ya aceptadas no se vuelven a enviar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Radio automático: $radiusMeters m",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(10, 20, 50, 100, 250, 500, 1000).forEach { r ->
                            FilterChip(
                                selected = radiusMeters == r,
                                onClick = { onRadiusChange(r) },
                                label = { Text("${r}m", fontSize = 11.sp) },
                            )
                        }
                    }
                    if (isImporting) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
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
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("● Leído", color = Color(0xFF66D99A), style = MaterialTheme.typography.labelSmall)
                Text("● Error", color = Color(0xFFFF7777), style = MaterialTheme.typography.labelSmall)
                Text("● Pendiente", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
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
                    Text("Selecciona el protocolo / marca del medidor:", style = MaterialTheme.typography.bodySmall)
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { manualBrandMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Marca: $manualMarca  ▾")
                        }
                        DropdownMenu(
                            expanded = manualBrandMenuExpanded,
                            onDismissRequest = { manualBrandMenuExpanded = false },
                        ) {
                            brandChoices.forEach { brand ->
                                DropdownMenuItem(
                                    text = { Text(brand) },
                                    onClick = {
                                        manualMarca = brand
                                        manualBrandMenuExpanded = false
                                    },
                                )
                            }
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

        if (selectedMru.isNotBlank() && sortedRows.isEmpty()) {
            item {
                Text(
                    if (missingCoordsCount > 0) {
                        "Esta MRU tiene $missingCoordsCount medidores sin coordenadas válidas. No se muestran ni se incluyen en lectura por radio."
                    } else "Esta MRU no tiene medidores registrados.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (activeSource == "ISU") {
            item {
                Text(
                    "Control de rango: M = Mayor · m = Menor · OK = Dentro del rango",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Lista ordenada por cercanía; los medidores sin coordenadas quedan fuera.
        items(sortedRows, key = { it.meter.numeroSerie }) { row ->
            val m = row.meter
            val distText = row.distanceMeters?.let { "${it.roundToInt()} m" } ?: "Sin coords"
            val inRadius = row.distanceMeters == null || row.distanceMeters <= radiusMeters
            val statusColor = when (m.estadoLectura.uppercase()) {
                "LEIDO" -> Color(0xFF143D2B)
                "ERROR" -> Color(0xFF4A2025)
                else -> MaterialTheme.colorScheme.surface
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = statusColor),
            ) {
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
                            text = m.nombreCliente.ifBlank { "Nombre no disponible" },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "Instalación: ${m.instalacion.ifBlank { "—" }} · Cuenta: ${m.cuenta.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "MRU: ${m.mru.ifBlank { "—" }} · Porción: ${m.porcion.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (m.origen == "PROLOGA") {
                            val crossLabel = when (m.estadoCruce) {
                                "CRUZADO_EN_PORCION" -> "CATÁSTRO: instalación encontrada en la misma porción"
                                "SIN_CATASTRO_EN_PORCION" -> "ALERTA: instalación no encontrada en esa porción"
                                "INSTALACION_DUPLICADA_EN_PORCION" -> "ALERTA: instalación duplicada en esa porción"
                                "SIN_INSTALACION" -> "ALERTA: Prologa no entregó instalación"
                                "COINCIDE" -> "CATÁSTRO: medidor e instalación coinciden"
                                "MEDIDOR_DIFERENTE" -> "ALERTA: medidor distinto al catastro"
                                "SIN_CATASTRO" -> "ALERTA: instalación no está en el catastro"
                                "INSTALACION_DUPLICADA" -> "ALERTA: instalación duplicada en el catastro"
                                else -> "Catastro: pendiente de validar"
                            }
                            val crossOk = m.estadoCruce == "CRUZADO_EN_PORCION" || m.estadoCruce == "COINCIDE"
                            Text(crossLabel, color = if (crossOk) Color(0xFF69D9A5) else Color(0xFFFFB36B), style = MaterialTheme.typography.labelSmall)
                        }
                        if (m.direccionServicio.isNotBlank()) {
                            Text(
                                text = "Dirección: ${m.direccionServicio}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(
                            text = "GPS: ${"%.6f".format(m.latitud)} , ${"%.6f".format(m.longitud)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            text = if (m.origen == "PROLOGA") {
                                "Marca catastro: ${m.marcaReferencia} · Ref Prologa: ${m.marcaProloga.ifBlank { "—" }}"
                            } else {
                                "Ref: ${m.marcaReferencia} · Detectada: ${m.marcaDetectada.ifEmpty { "—" }}"
                            } + " · ${m.estadoLectura}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        var brandMenuExpanded by remember(m.numeroSerie) { mutableStateOf(false) }
                        androidx.compose.foundation.layout.Box {
                            OutlinedButton(onClick = { brandMenuExpanded = true }) {
                                Text("Marca seleccionada: ${m.marcaReferencia.ifBlank { "AUTO" }} ▾")
                            }
                            DropdownMenu(
                                expanded = brandMenuExpanded,
                                onDismissRequest = { brandMenuExpanded = false },
                            ) {
                                brandChoices.forEach { brand ->
                                    DropdownMenuItem(
                                        text = { Text(brand) },
                                        onClick = {
                                            onUpdateMeterBrand(m, brand)
                                            brandMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                        if (m.ultimoValorPrincipal.isNotEmpty()) {
                            val rangeFlag = if (m.origen == "ISU") isuReadingRangeFlag(m) else null
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Último valor: ${m.ultimoValorPrincipal}",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                if (rangeFlag != null) {
                                    val flagColor = when (rangeFlag) {
                                        "M" -> Color(0xFFFF8A65)
                                        "m" -> Color(0xFFFFD166)
                                        else -> Color(0xFF69D9A5)
                                    }
                                    Text(
                                        text = rangeFlag,
                                        color = flagColor,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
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
                        Text(
                            when (m.estadoLectura.uppercase()) {
                                "ERROR" -> "Releer"
                                "LEYENDO" -> "Leyendo…"
                                else -> "Leer"
                            },
                        )
                    }
                }
            }
        }
    }

}

/** Indicador local de rango ISU. No forma parte de la trama enviada al servidor. */
private fun isuReadingRangeFlag(meter: MedidorEntity): String? {
    val raw = meter.ultimoValorPrincipal.substringAfter("1.8.0=", "").trim()
    val match = Regex(
        """^\s*([+-]?\d+(?:[.,]\d+)?)\s*(?:[+*]?\s*k?V?Wh)?\s*$""",
        RegexOption.IGNORE_CASE,
    ).matchEntire(raw) ?: return null
    val current = match.groupValues[1].replace(",", ".").toBigDecimalOrNull()
        ?.toBigInteger()?.toBigDecimal() ?: return null
    val previous = meter.isuLecturaAnterior.trim().replace(",", ".")
        .toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO
    val maximum = meter.isuLecturaMaxima.trim().replace(",", ".")
        .takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()

    return when {
        current < previous -> "m"
        maximum != null && current > maximum -> "M"
        else -> "OK"
    }
}
