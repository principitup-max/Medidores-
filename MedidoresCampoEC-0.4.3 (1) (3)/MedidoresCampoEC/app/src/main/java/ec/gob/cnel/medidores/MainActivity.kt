package ec.gob.cnel.medidores

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ec.gob.cnel.medidores.domain.DownloadCsv
import ec.gob.cnel.medidores.domain.DownloadRow
import androidx.core.content.ContextCompat
import ec.gob.cnel.medidores.domain.LabPolicy
import ec.gob.cnel.medidores.domain.MeterReadForegroundService
import ec.gob.cnel.medidores.data.LecturaEntity
import ec.gob.cnel.medidores.data.BitacoraEntity
import ec.gob.cnel.medidores.data.MedidorDao
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import ec.gob.cnel.medidores.data.AppDatabase
import ec.gob.cnel.medidores.data.EscrituraEntity
import ec.gob.cnel.medidores.data.MedidorEntity
import ec.gob.cnel.medidores.domain.GpsPoint
import ec.gob.cnel.medidores.domain.HexLogFrame
import ec.gob.cnel.medidores.domain.LocationHelper
import ec.gob.cnel.medidores.domain.MeterSessionManager
import ec.gob.cnel.medidores.domain.ReadSessionEvent
import ec.gob.cnel.medidores.domain.RouteFileParser
import ec.gob.cnel.medidores.domain.SerialPcapExporter
import ec.gob.cnel.medidores.protocol.catalog.ObisCatalog
import ec.gob.cnel.medidores.protocol.iec62056.Iec21
import ec.gob.cnel.medidores.transport.BleGattTransport
import ec.gob.cnel.medidores.transport.DetectedUsbAdapter
import ec.gob.cnel.medidores.transport.DiscoveredBleDevice
import ec.gob.cnel.medidores.transport.PairedBluetoothDevice
import ec.gob.cnel.medidores.transport.RfcommTransport
import ec.gob.cnel.medidores.transport.SerialConfig
import ec.gob.cnel.medidores.transport.TcpSimulatorTransport
import ec.gob.cnel.medidores.transport.Transport
import ec.gob.cnel.medidores.transport.UsbChipsetRegistry
import ec.gob.cnel.medidores.transport.UsbSerialTransport
import ec.gob.cnel.medidores.ui.screens.AntenasScreen
import ec.gob.cnel.medidores.ui.screens.BuscarMedidorScreen
import ec.gob.cnel.medidores.ui.screens.DiagnosticoScreen
import ec.gob.cnel.medidores.ui.screens.EscrituraScreen
import ec.gob.cnel.medidores.ui.screens.LecturaScreen
import ec.gob.cnel.medidores.ui.screens.ObisReadResult
import ec.gob.cnel.medidores.ui.screens.RutaMedidoresScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF123B5D), onPrimary = Color.White,
                    secondary = Color(0xFF007F86), onSecondary = Color.White,
                    tertiary = Color(0xFF3D86A8), background = Color(0xFFF3F6F9),
                    surface = Color.White, surfaceVariant = Color(0xFFE7EEF4),
                    onSurface = Color(0xFF172B3A), onSurfaceVariant = Color(0xFF526777),
                )
            ) { MedidoresApp() }
        }
    }
}

@Composable
fun MedidoresApp() {
    // Modo laboratorio: solo en memoria, se apaga al cerrar la app.
    var labMode by remember { mutableStateOf(false) }
    LabPolicy.enabled = labMode
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.getInstance(context).medidorDao() }

    var currentTab by remember { mutableIntStateOf(0) }
    var serialConfig by remember { mutableStateOf(SerialConfig()) }

    var usbAdapters by remember { mutableStateOf(UsbChipsetRegistry.scanAdapters(context)) }
    var bleDevices by remember { mutableStateOf<List<DiscoveredBleDevice>>(emptyList()) }
    var pairedBtDevices by remember { mutableStateOf<List<PairedBluetoothDevice>>(emptyList()) }
    var isScanningBle by remember { mutableStateOf(false) }

    var selectedSource by remember { mutableStateOf("USB") }
    var selectedUsb by remember { mutableStateOf<DetectedUsbAdapter?>(null) }
    var selectedBle by remember { mutableStateOf<DiscoveredBleDevice?>(null) }
    var selectedBtSpp by remember { mutableStateOf<PairedBluetoothDevice?>(null) }

    var meterId by remember { mutableStateOf("1002009425") }
    var identification by remember { mutableStateOf<Iec21.IdentificationResponse?>(null) }
    var selectedObis by remember {
        mutableStateOf(ObisCatalog.defaultSelection.map { it.obis }.toSet())
    }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var isReading by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    // Ruta Excel/GPS state
    val routeMeters by dao.observeMedidores().collectAsState(initial = emptyList())
    val auditHistory by dao.observeEscrituras().collectAsState(initial = emptyList())
    var clockBackupValue by remember { mutableStateOf("") }
    var clockOutcomeText by remember { mutableStateOf("") }
    var operatorGps by remember { mutableStateOf<GpsPoint?>(null) }
    var radiusMeters by remember { mutableIntStateOf(100) }
    var isBatchRunning by remember { mutableStateOf(false) }
    var batchStatusText by remember { mutableStateOf("") }

    val results = remember { mutableStateListOf<ObisReadResult>() }
    val hexFrames = remember { mutableStateListOf<HexLogFrame>() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pairedBtDevices = runCatching { RfcommTransport.getPairedDevices(context) }.getOrDefault(emptyList())
        operatorGps = LocationHelper.getBestLastKnownLocation(context)
    }

    val pcapExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.tcpdump.pcap")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(SerialPcapExporter.encode(hexFrames.toList()))
                } ?: error("No se pudo abrir el archivo de destino")
            }.onFailure { batchStatusText = "Error exportando PCAP: ${it.message}" }
        }
    }

    val routeFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val displayName = context.contentResolver.query(
                        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
                    )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                        ?: uri.lastPathSegment
                    val imported = RouteFileParser.parseUri(context, uri, displayName)
                    val oldBySerial = routeMeters.associateBy { it.numeroSerie }
                    val merged = imported.map { item ->
                        oldBySerial[item.numeroSerie]?.copy(
                            cuenta = item.cuenta, mru = item.mru, latitud = item.latitud,
                            longitud = item.longitud, marcaReferencia = item.marcaReferencia,
                        ) ?: item
                    }
                    dao.upsertMedidores(merged)
                    val mruList = merged.map { it.mru }.filter { it.isNotBlank() }.distinct()
                    val validGps = merged.count { it.latitud != null && it.longitud != null }
                    batchStatusText = "Importados ${merged.size} medidores · MRU: ${mruList.joinToString()} · GPS válidos: ${validGps}."
                }.onFailure { err ->
                    batchStatusText = "Error importando archivo: ${err.message}"
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                usbAdapters = UsbChipsetRegistry.scanAdapters(context)
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbChipsetRegistry.ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun createTransport(): Transport = when (selectedSource) {
        "USB" -> selectedUsb?.driver?.let { UsbSerialTransport(context, it) }
            ?: throw IllegalStateException("No hay adaptador USB serial seleccionado. Conecta la antena OTG, concede permiso y selecciónala en Antenas.")
        "BLE" -> selectedBle?.device?.let { BleGattTransport(context, it) }
            ?: throw IllegalStateException("No hay dispositivo BLE seleccionado.")
        "BT_SPP" -> selectedBtSpp?.device?.let { RfcommTransport(it) }
            ?: throw IllegalStateException("No hay dispositivo Bluetooth SPP seleccionado.")
        "TCP_SIMULADOR" -> TcpSimulatorTransport()
        else -> throw IllegalStateException("Transporte no reconocido: $selectedSource")
    }

    fun selectedSourceLabel(): String = when (selectedSource) {
        "USB" -> "USB: ${selectedUsb?.chipsetLabel ?: "Sin seleccionar"}"
        "BLE" -> "BLE: ${selectedBle?.name ?: "Sin seleccionar"}"
        "BT_SPP" -> "SPP: ${selectedBtSpp?.name ?: "Sin seleccionar"}"
        else -> "Simulador TCP (10.0.2.2:7001)"
    }

    fun startSingleSession(targetMeterId: String = meterId) {
        activeJob?.cancel()
        results.clear()
        val chosenEntries = ObisCatalog.defaultSelection.filter { selectedObis.contains(it.obis) }
        progressCurrent = 0
        progressTotal = chosenEntries.size
        isReading = true

        activeJob = scope.launch {
            try {
                val manager = MeterSessionManager(createTransport())
                manager.runIdentificationAndRead(targetMeterId, chosenEntries, serialConfig).collect { event ->
                    when (event) {
                    is ReadSessionEvent.Identified -> identification = event.info
                    is ReadSessionEvent.ObisProgress -> {
                        progressCurrent = event.index
                        progressTotal = event.total
                        dao.guardarLectura(targetMeterId, event)
                        results.add(
                            ObisReadResult(
                                obis = event.entry.obis,
                                nameEs = event.entry.nameEs,
                                value = event.value,
                                bccValid = event.bccValid,
                            ),
                        )
                    }
                    is ReadSessionEvent.FrameLogged -> {
                        hexFrames.add(0, event.frame)
                        dao.guardarFrame(event.frame)
                    }
                        is ReadSessionEvent.Closed -> isReading = false
                        is ReadSessionEvent.Failed -> isReading = false
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                val frame = HexLogFrame("ERROR", "", "", err.message ?: "No se pudo iniciar la sesión USB")
                hexFrames.add(0, frame)
                dao.guardarFrame(frame)
                batchStatusText = frame.detail
            } finally {
                isReading = false
            }
        }
    }

    fun startBatchRouteRead(targets: List<MedidorEntity>) {
        if (targets.isEmpty()) return
        activeJob?.cancel()
        isBatchRunning = true
        isReading = true
        val chosenEntries = ObisCatalog.defaultSelection.filter { it.obis == "1.8.0" }

        activeJob = scope.launch {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MeterReadForegroundService::class.java),
            )
            try {
                for ((idx, meter) in targets.withIndex()) {
                    batchStatusText = "Leyendo ${idx + 1}/${targets.size}: ${meter.numeroSerie}"
                    dao.upsertMedidor(meter.copy(estadoLectura = "LEYENDO"))

                    var detectedBrand = meter.marcaDetectada
                    var prefix = meter.prefijoIdentificacion
                    var firstValue = ""
                    var hadError = false

                    val manager = MeterSessionManager(createTransport())
                    manager.runIdentificationAndRead(meter.numeroSerie, chosenEntries, serialConfig).collect { event ->
                        when (event) {
                            is ReadSessionEvent.Identified -> {
                                identification = event.info
                                detectedBrand = event.info.brandClassification.brand.label
                                prefix = event.info.rawLine
                            }
                            is ReadSessionEvent.ObisProgress -> {
                                if (!event.bccValid || event.value.startsWith("ERROR:")) hadError = true
                                if (firstValue.isEmpty() && event.bccValid && !event.value.startsWith("ERROR:")) {
                                    firstValue = "${event.entry.obis}=${event.value}"
                                }
                                dao.guardarLectura(meter.numeroSerie, event)
                            }
                            is ReadSessionEvent.FrameLogged -> {
                                hexFrames.add(0, event.frame)
                                dao.guardarFrame(event.frame)
                            }
                            is ReadSessionEvent.Failed -> hadError = true
                            else -> Unit
                        }
                    }

                    dao.upsertMedidor(
                        meter.copy(
                            marcaDetectada = detectedBrand,
                            prefijoIdentificacion = prefix,
                            estadoLectura = if (hadError) "ERROR" else "LEIDO",
                            ultimoValorPrincipal = firstValue,
                            ultimaLecturaMs = System.currentTimeMillis(),
                        ),
                    )
                }
                batchStatusText = "Lectura por lote finalizada (${targets.size} medidores)."
            } catch (_: CancellationException) {
                batchStatusText = "Lectura por lote cancelada por el operador."
            } finally {
                context.stopService(Intent(context, MeterReadForegroundService::class.java))
                runCatching { dao.pruneBitacora() }
                isBatchRunning = false
                isReading = false
            }
        }
    }

    Scaffold(
        topBar = {
            Surface(color = Color(0xFF123B5D), shadowElevation = 4.dp) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Usb, contentDescription = null, tint = Color(0xFF58D3D0))
                    androidx.compose.foundation.layout.Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text("MEDIDORES EC", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("LECTURA · RF · DIAGNÓSTICO", color = Color(0xFFB9D3E3), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Default.Usb, contentDescription = "Antenas") },
                    label = { Text("Antenas") },
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Default.Place, contentDescription = "Ruta") },
                    label = { Text("Ruta") },
                )
                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { currentTab = 2 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Medidor") },
                    label = { Text("Medidor") },
                )
                NavigationBarItem(
                    selected = currentTab == 3,
                    onClick = { currentTab = 3 },
                    icon = { Icon(Icons.Default.List, contentDescription = "Lectura") },
                    label = { Text("Lectura") },
                )
                NavigationBarItem(
                    selected = currentTab == 4,
                    onClick = { currentTab = 4 },
                    icon = { Icon(Icons.Default.Schedule, contentDescription = "Reloj") },
                    label = { Text("Reloj") },
                )
                NavigationBarItem(
                    selected = currentTab == 5,
                    onClick = { currentTab = 5 },
                    icon = { Icon(Icons.Default.Terminal, contentDescription = "Diagnóstico") },
                    label = { Text("Hex") },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (currentTab) {
                0 -> AntenasScreen(
                    usbAdapters = usbAdapters,
                    bleDevices = bleDevices,
                    pairedBtDevices = pairedBtDevices,
                    isScanningBle = isScanningBle,
                    selectedSourceLabel = selectedSourceLabel(),
                    serialConfig = serialConfig,
                    onSerialConfigChange = { serialConfig = it },
                    onRefreshAll = {
                        usbAdapters = UsbChipsetRegistry.scanAdapters(context)
                        pairedBtDevices = runCatching {
                            RfcommTransport.getPairedDevices(context)
                        }.getOrDefault(emptyList())
                    },
                    onScanBle = {
                        scope.launch {
                            isScanningBle = true
                            bleDevices = runCatching {
                                BleGattTransport.scanNearbyDevices(context)
                            }.getOrDefault(emptyList())
                            isScanningBle = false
                        }
                    },
                    onRequestUsbPermission = { adapter ->
                        UsbChipsetRegistry.requestUsbPermission(context, adapter.device)
                    },
                    onSelectUsb = { adapter ->
                        selectedUsb = adapter
                        selectedSource = "USB"
                    },
                    onSelectBle = { ble ->
                        selectedBle = ble
                        selectedSource = "BLE"
                    },
                    onSelectPairedBt = { bt ->
                        selectedBtSpp = bt
                        selectedSource = "BT_SPP"
                    },
                    onSelectTcpSimulator = {
                        selectedSource = "TCP_SIMULADOR"
                    },
                )
                1 -> RutaMedidoresScreen(
                    meters = routeMeters,
                    operatorGps = operatorGps,
                    radiusMeters = radiusMeters,
                    onRadiusChange = { radiusMeters = it },
                    isBatchRunning = isBatchRunning,
                    batchStatusText = batchStatusText,
                    onRefreshGps = {
                        operatorGps = LocationHelper.getBestLastKnownLocation(context)
                    },
                    onImportExcelOrCsv = {
                        routeFileLauncher.launch(
                            arrayOf(
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/vnd.ms-excel",
                                "text/csv",
                                "text/comma-separated-values",
                                "*/*",
                            ),
                        )
                    },
                    onAddManualMeter = { numero, marca, lat, lon ->
                        scope.launch {
                            dao.upsertMedidor(
                                MedidorEntity(
                                    numeroSerie = numero,
                                    marcaReferencia = marca,
                                    latitud = lat,
                                    longitud = lon,
                                    estadoLectura = "PENDIENTE",
                                ),
                            )
                        }
                    },
                    onReadSingleMeter = { m ->
                        startBatchRouteRead(listOf(m))
                    },
                    onReadRadiusBatch = { targets ->
                        startBatchRouteRead(targets)
                    },
                    onExportDownload = {
                        scope.launch {
                            val ultimos = dao.kwhTotalesRecientes().distinctBy { it.medidorSerie }
                            val marcas = routeMeters.associate { it.numeroSerie to it.marcaDetectada }
                            val rows = ultimos.map {
                                DownloadRow(
                                    medidor = it.medidorSerie,
                                    marca = marcas[it.medidorSerie].orEmpty(),
                                    kwhTotal = it.valor,
                                    fechaMs = it.timestampMs,
                                )
                            }
                            val texto = DownloadCsv.build(rows)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Descarga kWh total")
                                putExtra(Intent.EXTRA_TEXT, texto)
                            }
                            context.startActivity(Intent.createChooser(send, "Exportar kWh"))
                        }
                    },
                    onCancelBatch = {
                        activeJob?.cancel()
                        isBatchRunning = false
                        isReading = false
                    },
                )
                2 -> BuscarMedidorScreen(
                    meterId = meterId,
                    onMeterIdChange = { meterId = it },
                    identification = identification,
                    isBusy = isReading,
                    onIdentifyAndRead = {
                        startSingleSession(meterId)
                        currentTab = 3
                    },
                )
                3 -> LecturaScreen(
                    catalog = ObisCatalog.defaultSelection,
                    selectedObis = selectedObis,
                    onToggleObis = { obis ->
                        selectedObis = if (selectedObis.contains(obis)) {
                            selectedObis - obis
                        } else {
                            selectedObis + obis
                        }
                    },
                    progressCurrent = progressCurrent,
                    progressTotal = progressTotal,
                    isReading = isReading,
                    results = results,
                    onStartRead = { startSingleSession(meterId) },
                    onCancelRead = {
                        activeJob?.cancel()
                        isReading = false
                        hexFrames.add(0, HexLogFrame("INFO", "", "", "Lectura cancelada por el operador"))
                    },
                )
                4 -> EscrituraScreen(
                    meterId = meterId,
                    onMeterIdChange = { meterId = it },
                    selectedSourceLabel = selectedSourceLabel(),
                    backupValue = clockBackupValue,
                    lastOutcomeText = clockOutcomeText,
                    isBusy = isReading,
                    auditHistory = auditHistory,
                    onReadBackup = { obis ->
                        isReading = true
                        clockOutcomeText = ""
                        scope.launch {
                            runCatching {
                                val entry = ObisCatalog.clockEntries.firstOrNull { it.obis == obis }
                                    ?: ObisCatalog.clockEntries.first()
                                val manager = MeterSessionManager(createTransport())
                                manager.runIdentificationAndRead(meterId, listOf(entry), serialConfig).collect { ev ->
                                    when (ev) {
                                        is ReadSessionEvent.ObisProgress -> clockBackupValue = ev.value
                                        is ReadSessionEvent.FrameLogged -> hexFrames.add(0, ev.frame)
                                        is ReadSessionEvent.Failed -> clockOutcomeText = ev.reason
                                        else -> Unit
                                    }
                                }
                            }.onFailure { err ->
                                clockOutcomeText = err.message ?: "Error leyendo respaldo"
                            }
                            isReading = false
                        }
                    },
                    onExecuteClockWrite = { obis, newValue, confirmed ->
                        isReading = true
                        clockOutcomeText = ""
                        scope.launch {
                            runCatching {
                                val manager = MeterSessionManager(createTransport())
                                val outcome = manager.runControlledClockWrite(
                                    meterId = meterId,
                                    obis = obis,
                                    newValue = newValue,
                                    confirmed = confirmed,
                                    config = serialConfig,
                                )
                                outcome.frames.reversed().forEach { hexFrames.add(0, it) }
                                dao.insertEscritura(
                                    EscrituraEntity(
                                        medidorSerie = meterId,
                                        obis = outcome.obis,
                                        valorRespaldo = outcome.backupValue,
                                        valorNuevo = outcome.newValue,
                                        valorRelectura = outcome.rereadValue,
                                        verificada = outcome.verified,
                                        timestampMs = System.currentTimeMillis(),
                                    ),
                                )
                                clockBackupValue = outcome.rereadValue
                                clockOutcomeText = if (outcome.verified) {
                                    "VERIFICADO: ${outcome.obis} = ${outcome.rereadValue} (ACK recibido)"
                                } else {
                                    "ERROR: Relectura=${outcome.rereadValue} vs Esperado=${outcome.newValue}"
                                }
                            }.onFailure { err ->
                                clockOutcomeText = "Error: ${err.message}"
                            }
                            isReading = false
                        }
                    },
                    labEnabled = labMode,
                    onSetLabMode = { labMode = it },
                    onExecuteLabReset = { obis, phrase, password ->
                        isReading = true
                        clockOutcomeText = ""
                        scope.launch {
                            runCatching {
                                val manager = MeterSessionManager(createTransport())
                                val outcome = manager.runLabReset(meterId, obis, phrase, password, serialConfig)
                                outcome.frames.reversed().forEach { hexFrames.add(0, it) }
                                dao.insertEscritura(
                                    EscrituraEntity(
                                        medidorSerie = meterId,
                                        obis = outcome.obis,
                                        valorRespaldo = outcome.backupValue,
                                        valorNuevo = outcome.newValue,
                                        valorRelectura = outcome.rereadValue,
                                        verificada = outcome.verified,
                                        timestampMs = System.currentTimeMillis(),
                                    ),
                                )
                                clockBackupValue = outcome.rereadValue
                                clockOutcomeText = if (outcome.verified) {
                                    "RESET VERIFICADO (lab): ${outcome.obis} = ${outcome.rereadValue}"
                                } else {
                                    "RESET NO VERIFICADO: relectura=${outcome.rereadValue} · restaurado=${outcome.restored}"
                                }
                            }.onFailure { err -> clockOutcomeText = "Error: ${err.message}" }
                            isReading = false
                        }
                    },
                )
                5 -> DiagnosticoScreen(
                    frames = hexFrames,
                    onClear = { hexFrames.clear() },
                    onExportPcap = {
                        pcapExportLauncher.launch("medidores_ec_serial_${System.currentTimeMillis()}.pcap")
                    },
                )
            }
        }
    }
}

private suspend fun MedidorDao.guardarLectura(serie: String, p: ReadSessionEvent.ObisProgress) {
    insertLectura(
        LecturaEntity(
            medidorSerie = serie,
            obis = p.entry.obis,
            descripcion = p.entry.nameEs,
            valor = p.value,
            bccValido = p.bccValid,
            timestampMs = System.currentTimeMillis(),
        ),
    )
}

private suspend fun MedidorDao.guardarFrame(f: HexLogFrame) {
    insertBitacora(
        BitacoraEntity(
            direccion = f.direction,
            hex = f.hex,
            ascii = f.ascii,
            detalle = f.detail,
            timestampMs = f.timestampMs,
        ),
    )
}
