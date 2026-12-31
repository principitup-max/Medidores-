package ec.gob.cnel.medidores

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.room.withTransaction
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import ec.gob.cnel.medidores.data.AppDatabase
import ec.gob.cnel.medidores.data.LecturaEntity
import ec.gob.cnel.medidores.data.MedidorEntity
import ec.gob.cnel.medidores.data.PrologaUserEntity
import ec.gob.cnel.medidores.data.MruResumen
import ec.gob.cnel.medidores.domain.DownloadCsv
import ec.gob.cnel.medidores.domain.DownloadRow
import ec.gob.cnel.medidores.domain.JornadaCsv
import ec.gob.cnel.medidores.domain.JornadaCsvRow
import ec.gob.cnel.medidores.domain.GpsPoint
import ec.gob.cnel.medidores.domain.HexLogFrame
import ec.gob.cnel.medidores.domain.SerialPcapExporter
import ec.gob.cnel.medidores.domain.LocationHelper
import ec.gob.cnel.medidores.domain.MeterReadForegroundService
import ec.gob.cnel.medidores.domain.ReadSessionEvent
import ec.gob.cnel.medidores.domain.RouteFileParser
import ec.gob.cnel.medidores.domain.IsuClient
import ec.gob.cnel.medidores.domain.IsuUploadClient
import ec.gob.cnel.medidores.domain.PrologaClient
import ec.gob.cnel.medidores.domain.PrologaCredentialImporter
import ec.gob.cnel.medidores.security.PrologaSecretVault
import ec.gob.cnel.medidores.protocol.catalog.BrandProfiles
import ec.gob.cnel.medidores.protocol.catalog.ObisCatalog
import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier
import ec.gob.cnel.medidores.transport.DetectedUsbAdapter
import ec.gob.cnel.medidores.transport.Jn106Transport
import ec.gob.cnel.medidores.transport.SerialConfig
import ec.gob.cnel.medidores.transport.Transport
import ec.gob.cnel.medidores.transport.UsbChipsetRegistry
import ec.gob.cnel.medidores.transport.UsbSerialTransport
import ec.gob.cnel.medidores.domain.MeterSessionManager
import ec.gob.cnel.medidores.ui.screens.AntenasScreen
import ec.gob.cnel.medidores.ui.screens.DiagnosticoScreen
import ec.gob.cnel.medidores.ui.screens.RutaMedidoresScreen
import ec.gob.cnel.medidores.ui.screens.PrologaUsersScreen
import ec.gob.cnel.medidores.ui.screens.MapaMedidoresScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Navy = Color(0xFF071522)
private val Panel = Color(0xFF102638)
private val Cyan = Color(0xFF42E8D5)
private val Muted = Color(0xFF9BB4C5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(7, 21, 34)
        window.navigationBarColor = android.graphics.Color.rgb(7, 21, 34)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Cyan, onPrimary = Navy,
                    secondary = Color(0xFF66A9FF), background = Navy,
                    surface = Panel, surfaceVariant = Color(0xFF18364B),
                    onSurface = Color(0xFFEAF5FA), onSurfaceVariant = Muted,
                ),
            ) { MedidoresApp() }
        }
    }
}

@Composable
fun MedidoresApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val database = remember { AppDatabase.getInstance(context) }
    val dao = remember { database.medidorDao() }
    var currentTab by remember { mutableIntStateOf(1) }
    val hexFrames = remember { mutableStateListOf<HexLogFrame>() }
    var serialConfig by remember { mutableStateOf(SerialConfig()) }
    var usbAdapters by remember { mutableStateOf(UsbChipsetRegistry.scanAdapters(context)) }
    var selectedUsb by remember { mutableStateOf(usbAdapters.firstOrNull { it.hasPermission }) }
    var operatorGps by remember { mutableStateOf<GpsPoint?>(null) }
    var locationPermissionGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    var autoFollowGps by remember { mutableStateOf(true) }
    var radiusMeters by remember { mutableIntStateOf(100) }
    var isBatchRunning by remember { mutableStateOf(false) }
    var isImportingCatastro by remember { mutableStateOf(false) }
    val sourcePreferences = remember { context.getSharedPreferences("medidores_ec_preferences", Context.MODE_PRIVATE) }
    var activeSource by remember { mutableStateOf(sourcePreferences.getString("active_source", "EXCEL") ?: "EXCEL") }
    var sourceMenuExpanded by remember { mutableStateOf(false) }
    var batchStatusText by remember { mutableStateOf("") }
    val pcapExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.tcpdump.pcap"),
    ) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(SerialPcapExporter.encode(hexFrames.toList())) }
                ?: error("No se pudo abrir el archivo de destino")
        }.onFailure { batchStatusText = "Error exportando PCAP: ${it.message}" }
    }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var pendingExportDay by remember { mutableStateOf<String?>(null) }
    var exportedDays by remember { mutableStateOf(setOf<String>()) }
    val jornadas by dao.observeJornadas().collectAsState(initial = emptyList())
    val jornadaExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val day = pendingExportDay
        if (uri != null && day != null) scope.launch {
            runCatching {
                val rows = withContext(Dispatchers.IO) { dao.lecturasParaExportar(day) }
                val csv = JornadaCsv.build(rows.map {
                    JornadaCsvRow(it.fecha, it.cuenta, it.mru, it.medidorSerie, it.marca, it.valor, it.timestampMs)
                })
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(csv) }
                        ?: error("No se pudo guardar el archivo")
                }
                exportedDays = exportedDays + day
                batchStatusText = "Jornada $day exportada: ${rows.size} lecturas de todas las MRU."
            }.onFailure { batchStatusText = "Error exportando jornada: ${it.message}" }
        }
        pendingExportDay = null
    }
    val mruSummaries by dao.observeMruResumenesPorOrigen(activeSource).collectAsState(initial = emptyList())
    val porciones by dao.observePorcionesPorOrigen(activeSource).collectAsState(initial = emptyList())
    var selectedMru by remember { mutableStateOf("") }
    var selectedPorcion by remember { mutableStateOf("") }
    val routeMeters by dao.observeMedidoresPorMruYOrigen(selectedMru, activeSource).collectAsState(initial = emptyList())
    val mapMetersFlow = remember(dao, activeSource, currentTab) {
        if (currentTab == 2) dao.observeMedidoresPorOrigen(activeSource)
        else kotlinx.coroutines.flow.flowOf(emptyList<MedidorEntity>())
    }
    val allMeters by mapMetersFlow.collectAsState(initial = emptyList())
    val prologaUsers by dao.observePrologaUsers().collectAsState(initial = emptyList())

    // La cercanía se calcula contra cada medidor individual, no contra el centroide de la MRU.
    // La selección manual desactiva el seguimiento automático hasta volver a pulsar GPS.
    // El seguimiento GPS usa los resúmenes indexados de MRU; nunca carga el catastro completo en memoria.
    LaunchedEffect(operatorGps, mruSummaries, autoFollowGps) {
        val here = operatorGps
        if (autoFollowGps && here != null) {
            val nearest = mruSummaries.asSequence()
                .filter { it.mru.isNotBlank() && it.latitud != null && it.longitud != null }
                .minByOrNull { s -> RouteFileParser.distanceMeters(here.latitude, here.longitude, s.latitud!!, s.longitud!!) }
            if (nearest != null) {
                selectedMru = nearest.mru
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        locationPermissionGranted = granted
        if (granted) operatorGps = LocationHelper.getBestLastKnownLocation(context)
        else batchStatusText = "Permiso de ubicación denegado. Activa el GPS y concede el permiso para buscar medidores cercanos."
    }
    val prologaDatabaseLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && !isImportingCatastro && !isBatchRunning) {
            isImportingCatastro = true
            batchStatusText = "Importando usuarios desde la base del visor Prologa…"
            scope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        PrologaCredentialImporter.readUsers(context, uri)
                    }
                    withContext(Dispatchers.IO) {
                        database.withTransaction {
                            imported.forEach { dao.upsertPrologaUser(it) }
                        }
                    }
                    batchStatusText = "Usuarios Prologa importados/actualizados: ${imported.size}. Las claves quedaron cifradas en este teléfono."
                } catch (error: Exception) {
                    batchStatusText = "No se pudieron importar los usuarios: ${error.message ?: "archivo no válido"}."
                } finally {
                    isImportingCatastro = false
                }
            }
        }
    }

    val routeFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && !isImportingCatastro && !isBatchRunning) {
            isImportingCatastro = true
            batchStatusText = "Archivo seleccionado. Preparando importación del catastro; no cierres la aplicación."
            scope.launch {
                var processed = 0
                var lastProgressMs = 0L
                try {
                    val importedCount = withContext(Dispatchers.IO) {
                        database.withTransaction {
                            // Si el Excel falla a mitad de lectura, Room revierte y conserva el catastro anterior.
                            dao.deleteMedidoresPorOrigen("EXCEL")
                            val count = RouteFileParser.parseUriBatches(context, uri, uri.lastPathSegment, batchSize = 250) { batch ->
                                dao.upsertMedidores(batch.map { it.copy(origen = "EXCEL") })
                                processed += batch.size
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastProgressMs >= 500L) {
                                    lastProgressMs = now
                                    withContext(Dispatchers.Main) {
                                        batchStatusText = "Importando catastro… $processed medidores procesados. No cierres la aplicación."
                                    }
                                }
                            }
                            check(count > 0) { "El archivo no contiene medidores; se conserva el catastro anterior." }
                            count
                        }
                    }
                    activeSource = "EXCEL"
                    sourcePreferences.edit().putString("active_source", "EXCEL").apply()
                    selectedMru = ""
                    selectedPorcion = ""
                    autoFollowGps = true
                    batchStatusText = "Catastro Excel importado correctamente: $importedCount medidores. Buscando el medidor más cercano a tu GPS."
                } catch (error: Exception) {
                    batchStatusText = "No se pudo importar el catastro: ${error.message ?: "error desconocido"}. El catastro anterior se conserva."
                } finally {
                    isImportingCatastro = false
                }
            }
        }
    }

    fun importIsu(readerCode: String) {
        if (isImportingCatastro || isBatchRunning) return
        isImportingCatastro = true
        batchStatusText = "Consultando ISU para el lector $readerCode…"
        scope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) { IsuClient.download(readerCode) }
                require(downloaded.isNotEmpty()) { "ISU devolvió una asignación vacía; se conserva la descarga anterior." }
                withContext(Dispatchers.IO) {
                    database.withTransaction {
                        dao.deleteMedidoresPorOrigen("ISU")
                        dao.upsertMedidores(downloaded)
                    }
                }
                activeSource = "ISU"
                sourcePreferences.edit()
                    .putString("active_source", "ISU")
                    .putString("isu_reader_code", readerCode.trim())
                    .apply()
                selectedMru = ""
                selectedPorcion = ""
                autoFollowGps = true
                batchStatusText = "ISU descargado correctamente para el lector $readerCode: ${downloaded.size} medidores en ${downloaded.map { it.mru }.distinct().size} MRU."
            } catch (error: Exception) {
                batchStatusText = "No se pudo importar ISU: ${error.message ?: "error desconocido"}. Se conserva la descarga ISU anterior."
            } finally {
                isImportingCatastro = false
            }
        }
    }

    fun importProloga(readerCode: String) {
        if (isImportingCatastro || isBatchRunning) return
        isImportingCatastro = true
        batchStatusText = "Buscando credenciales Prologa para $readerCode…"
        scope.launch {
            var rawSaved = false
            try {
                val user = withContext(Dispatchers.IO) { dao.getPrologaUserByCode(readerCode.trim().uppercase()) }
                    ?: throw IllegalStateException("No existe el usuario $readerCode. Regístralo en Ajustes → Prologa.")
                if (!user.enabled) throw IllegalStateException("El usuario ${user.code} está desactivado en la configuración Prologa.")
                val password = withContext(Dispatchers.IO) { PrologaSecretVault.decrypt(user.encryptedPassword) }
                batchStatusText = "Descargando rutas y fechas Prologa de ${user.code}…"
                val downloaded = withContext(Dispatchers.IO) { PrologaClient.download(user.code, user.cedula, password) }
                require(downloaded.isNotEmpty()) { "Prologa no devolvió medidores." }
                // Primero se conserva la descarga original de Prologa, sin consultar ni modificar Excel.
                withContext(Dispatchers.IO) {
                    database.withTransaction {
                        dao.deleteMedidoresPorOrigen("PROLOGA")
                        dao.upsertMedidores(downloaded)
                    }
                }
                rawSaved = true
                batchStatusText = "Descarga guardada. Cruzando instalaciones dentro de cada porción Prologa…"
                val result = try {
                    withContext(Dispatchers.IO) {
                        val byPortion = downloaded.groupBy {
                            val route = it.mru.trim()
                            if (route.length > 3) route.dropLast(3) else route
                        }
                        val excelRows = byPortion.flatMap { (portion, routeMeters) ->
                            val installations = routeMeters.map { it.instalacion.trim() }
                                .filter { it.isNotBlank() }.distinct()
                            if (portion.isBlank() || installations.isEmpty()) emptyList()
                            else installations.chunked(400).flatMap { chunk ->
                                dao.findCatastroByInstallationsInPortion(chunk, portion)
                            }
                        }
                        val excelByKey = excelRows.groupBy {
                            it.instalacion.trim() + "|" + (it.porcion.trim().ifBlank { if (it.mru.length > 3) it.mru.dropLast(3) else it.mru.trim() })
                        }
                        val enriched = downloaded.map { prologa ->
                            val route = prologa.mru.trim()
                            val portion = if (route.length > 3) route.dropLast(3) else route
                            val installation = prologa.instalacion.trim()
                            val matches = if (installation.isBlank() || portion.isBlank()) emptyList()
                                else excelByKey[installation + "|" + portion].orEmpty()
                            when {
                                installation.isBlank() -> prologa.copy(marcaReferencia = "PENDIENTE", estadoCruce = "SIN_INSTALACION")
                                matches.isEmpty() -> prologa.copy(marcaReferencia = "PENDIENTE", estadoCruce = "SIN_CATASTRO_EN_PORCION")
                                matches.size > 1 -> prologa.copy(marcaReferencia = "PENDIENTE", estadoCruce = "INSTALACION_DUPLICADA_EN_PORCION")
                                else -> {
                                    val catastro = matches.first()
                                    prologa.copy(
                                        marcaReferencia = catastro.marcaReferencia,
                                        cuenta = catastro.cuenta,
                                        nombreCliente = catastro.nombreCliente.ifBlank { prologa.nombreCliente },
                                        direccionServicio = catastro.direccionServicio.ifBlank { prologa.direccionServicio },
                                        porcion = catastro.porcion.ifBlank { portion },
                                        latitud = catastro.latitud ?: prologa.latitud,
                                        longitud = catastro.longitud ?: prologa.longitud,
                                        estadoCruce = "CRUZADO_EN_PORCION",
                                    )
                                }
                            }
                        }
                        database.withTransaction { dao.upsertMedidores(enriched) }
                        enriched
                    }
                } catch (lookupError: Exception) {
                    null
                }
                activeSource = "PROLOGA"
                sourcePreferences.edit().putString("active_source", "PROLOGA").putString("prologa_reader_code", user.code).apply()
                selectedMru = ""
                selectedPorcion = ""
                autoFollowGps = true
                if (result == null) {
                    batchStatusText = "Prologa descargado: ${downloaded.size} medidores. No se pudo completar el cruce con Excel; se conserva intacta la descarga original."
                } else {
                    val assigned = result.count { it.estadoCruce == "CRUZADO_EN_PORCION" }
                    val missing = result.count { it.estadoCruce == "SIN_CATASTRO_EN_PORCION" || it.estadoCruce == "SIN_INSTALACION" }
                    val duplicates = result.count { it.estadoCruce == "INSTALACION_DUPLICADA_EN_PORCION" }
                    batchStatusText = "Prologa: ${result.size} medidores · ${result.map { it.mru }.distinct().size} MRU · ${result.map { it.porcion }.filter { it.isNotBlank() }.distinct().size} porciones · $assigned cruzados · $missing sin coincidencia · $duplicates duplicados. Fechas de ruta conservadas."
                }
            } catch (error: Exception) {
                batchStatusText = if (rawSaved) "Prologa descargado, pero ocurrió un error posterior: ${error.message ?: "error desconocido"}. La ruta descargada se conserva."
                    else "No se pudo descargar Prologa: ${error.message ?: "error desconocido"}. Se conserva la descarga anterior."
            } finally {
                isImportingCatastro = false
            }
        }
    }
    LaunchedEffect(Unit) {
        val launchActivity = context as? android.app.Activity
        if (launchActivity?.intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val attached = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launchActivity.intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                launchActivity.intent.getParcelableExtra(UsbManager.EXTRA_DEVICE) as? android.hardware.usb.UsbDevice
            }
            val adapter = usbAdapters.firstOrNull { it.device.deviceId == attached?.deviceId }
            if (adapter != null) {
                if (adapter.hasPermission) selectedUsb = adapter
                else UsbChipsetRegistry.requestUsbPermission(context, adapter.device)
            }
        }
        if (!locationPermissionGranted) permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        else operatorGps = LocationHelper.getBestLastKnownLocation(context)
    }
    DisposableEffect(context, locationPermissionGranted) {
        if (!locationPermissionGranted) onDispose { }
        else {
            val stopUpdates = LocationHelper.startLocationUpdates(context) { fresh -> operatorGps = fresh }
            onDispose { stopUpdates() }
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                usbAdapters = UsbChipsetRegistry.scanAdapters(context)
                val attachedDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE) as? android.hardware.usb.UsbDevice
                }
                val preferredId = attachedDevice?.deviceId ?: selectedUsb?.device?.deviceId
                selectedUsb = usbAdapters.firstOrNull { it.device.deviceId == preferredId && it.hasPermission }
                    ?: usbAdapters.firstOrNull { it.hasPermission }
                if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
                    val newlyAttached = usbAdapters.firstOrNull { it.device.deviceId == attachedDevice?.deviceId }
                        ?: usbAdapters.lastOrNull()
                    if (newlyAttached != null && !newlyAttached.hasPermission) {
                        UsbChipsetRegistry.requestUsbPermission(context, newlyAttached.device)
                    } else if (newlyAttached != null) {
                        selectedUsb = newlyAttached
                    }
                }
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
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun createTransport(): Transport {
        val adapter = selectedUsb ?: throw IllegalStateException(
            "Conecta y selecciona la antena USB OTG antes de iniciar la lectura.",
        )
        val driver = adapter.driver ?: throw IllegalStateException(
            "El adaptador USB fue detectado, pero Android no encontró un controlador serial compatible.",
        )
        if (!adapter.hasPermission) throw IllegalStateException("Falta conceder permiso USB al adaptador.")
        return Jn106Transport(UsbSerialTransport(context, driver) { direction, bytes ->
            val snapshot = bytes.copyOf()
            val hex = snapshot.joinToString(" ") { "%02X".format(it) }
            val ascii = snapshot.joinToString("") { b ->
                val value = b.toInt() and 0xFF
                if (value in 32..126) value.toChar().toString() else "."
            }
            scope.launch(Dispatchers.Main) {
                if (hexFrames.size >= 5000) hexFrames.removeAt(hexFrames.lastIndex)
                hexFrames.add(0, HexLogFrame(direction, hex, ascii, "USB serial real · " + snapshot.size + " bytes"))
            }
        })
    }

    fun startBatchRouteRead(targets: List<MedidorEntity>) {
        if (targets.isEmpty() || isBatchRunning || isImportingCatastro) return
        if (selectedUsb?.hasPermission != true || selectedUsb?.driver == null) {
            batchStatusText = "Primero conecta y selecciona la antena USB OTG en Antenas."
            currentTab = 0
            return
        }
        activeJob?.cancel()
        val retryCount = targets.count { it.estadoLectura == "ERROR" }
        batchStatusText = if (retryCount > 0) {
            "Preparando reintento de " + retryCount + " medidor(es)…"
        } else {
            "Preparando lectura de " + targets.size + " medidor(es)…"
        }
        isBatchRunning = true
        activeJob = scope.launch {
            ContextCompat.startForegroundService(
                context, Intent(context, MeterReadForegroundService::class.java),
            )
            var ok = 0
            var errors = 0
            try {
                val quickEnergy = ObisCatalog.quickReadSelection
                    .singleOrNull { it.obis == "1.8.0" }
                    ?: error("No existe el registro rápido 1.8.0 en el catálogo.")
                for ((index, meter) in targets.withIndex()) {
                    batchStatusText = "Leyendo ${index + 1}/${targets.size} · ${meter.numeroSerie}"
                    dao.upsertMedidor(meter.copy(estadoLectura = "LEYENDO"))
                    var detectedBrand = meter.marcaDetectada
                    var identificationPrefix = meter.prefijoIdentificacion
                    var kwhValue = ""
                    var failed = false
                    val expectedBrand = BrandClassifier.fromReference(meter.marcaReferencia) ?: BrandClassifier.Brand.UNKNOWN
                    batchStatusText = "Validando protocolo · " + (index + 1) + "/" + targets.size + " · " + meter.numeroSerie
                    // STAR entrega el registro equivalente de energía total como 99.3.0.
                    // La lectura se guarda bajo el OBIS funcional 1.8.0 para conservar
                    // compatibilidad con el listado y el exportador, sin perder decimales.
                    // MeterSessionManager realiza la traducción STAR 1.8.0 -> 99.3.0.
                    // Aquí solo calculamos el OBIS de respuesta esperado; no preconvertimos
                    // la lista que recibe el gestor para evitar traducirla dos veces.
                    val readEntries = listOf(quickEnergy)
                    val requestedObis = if (
                        expectedBrand == BrandClassifier.Brand.STAR ||
                        expectedBrand == BrandClassifier.Brand.STAR34
                    ) {
                        BrandProfiles.entriesFor(expectedBrand, listOf(quickEnergy)).singleOrNull()?.obis
                    } else {
                        quickEnergy.obis
                    } ?: error("No hay equivalencia de energía total para ${expectedBrand.label}.")
                    try {
                        MeterSessionManager(createTransport()).runIdentificationAndRead(
                            meter.numeroSerie,
                            readEntries,
                            serialConfig,
                            expectedBrand = expectedBrand,
                            expectedBrandReference = meter.marcaReferencia,
                        ).collect { event ->
                            when (event) {
                                is ReadSessionEvent.Identified -> {
                                    detectedBrand = event.info.brandClassification.brand.label
                                    identificationPrefix = event.info.rawLine
                                }
                                is ReadSessionEvent.ObisProgress -> {
                                    if (event.entry.obis == requestedObis && event.bccValid &&
                                        !event.value.startsWith("ERROR", ignoreCase = true)
                                    ) {
                                        kwhValue = event.value.trim()
                                        dao.insertLectura(
                                            LecturaEntity(
                                                medidorSerie = meter.numeroSerie,
                                                obis = "1.8.0",
                                                descripcion = if (requestedObis == "1.8.0") {
                                                    "Energía activa total (+A)"
                                                } else {
                                                    "Energía activa total (+A) · fuente STAR $requestedObis"
                                                },
                                                valor = kwhValue,
                                                bccValido = true,
                                                timestampMs = System.currentTimeMillis(),
                                                jornadaFecha = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                                            ),
                                        )
                                    } else if (event.entry.obis == requestedObis) failed = true
                                }
                                is ReadSessionEvent.Failed -> failed = true
                                is ReadSessionEvent.FrameLogged -> {
                                    if (event.frame.direction != "TX" && event.frame.direction != "RX") {
                                        hexFrames.add(0, event.frame)
                                    }
                                }
                                else -> Unit
                            }
                        }
                        if (kwhValue.isBlank()) failed = true
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        failed = true
                        batchStatusText = "Error ${meter.numeroSerie}: ${error.message}"
                    }
                    dao.upsertMedidor(
                        meter.copy(
                            marcaDetectada = detectedBrand,
                            prefijoIdentificacion = identificationPrefix,
                            estadoLectura = if (failed) "ERROR" else "LEIDO",
                            ultimoValorPrincipal = if (kwhValue.isNotBlank()) "1.8.0=$kwhValue" else meter.ultimoValorPrincipal,
                            ultimaLecturaMs = if (kwhValue.isNotBlank()) System.currentTimeMillis() else meter.ultimaLecturaMs,
                            isuEnviado = if (kwhValue.isNotBlank()) false else meter.isuEnviado,
                        ),
                    )
                    if (failed) errors++ else ok++
                }
                batchStatusText = "Ruta terminada · $ok leídos · $errors con error."
            } catch (_: CancellationException) {
                batchStatusText = "Lectura detenida. Se conservaron los resultados ya guardados."
            } catch (error: Exception) {
                batchStatusText = "Proceso detenido: ${error.message}"
            } finally {
                context.stopService(Intent(context, MeterReadForegroundService::class.java))
                isBatchRunning = false
            }
        }
    }

    Scaffold(
        containerColor = Navy,
        topBar = {
            Surface(color = Navy, shadowElevation = 0.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(color = Panel, shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Default.Usb, null, tint = Cyan, modifier = Modifier.padding(12.dp).size(25.dp))
                    }
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text("MEDIDORES EC", style = MaterialTheme.typography.titleLarge)
                        Text("RF FIELD SYSTEM  ·  QUICK READ", color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                    Box {
                        Surface(color = Color(0xFF153B40), shape = MaterialTheme.shapes.extraLarge) {
                            TextButton(onClick = { sourceMenuExpanded = true }) {
                                Text(activeSource, color = Cyan)
                            }
                        }
                        DropdownMenu(expanded = sourceMenuExpanded, onDismissRequest = { sourceMenuExpanded = false }) {
                            DropdownMenuItem(text = { Text("EXCEL") }, onClick = {
                                activeSource = "EXCEL"
                sourcePreferences.edit().putString("active_source", "EXCEL").apply()
                selectedMru = ""; selectedPorcion = ""; autoFollowGps = false
                                sourceMenuExpanded = false
                            })
                            DropdownMenuItem(text = { Text("ISU") }, onClick = {
                                activeSource = "ISU"
                                sourcePreferences.edit().putString("active_source", "ISU").apply()
                                selectedMru = ""; selectedPorcion = ""; autoFollowGps = false
                                sourceMenuExpanded = false
                            })
                            DropdownMenuItem(text = { Text("PROLOGA") }, onClick = {
                                activeSource = "PROLOGA"
                                sourcePreferences.edit().putString("active_source", "PROLOGA").apply()
                                selectedMru = ""; selectedPorcion = ""; autoFollowGps = false
                                sourceMenuExpanded = false
                            })
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Panel, contentColor = Muted) {
                NavigationBarItem(
                    selected = currentTab == 0, onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Default.Usb, "USB") }, label = { Text("Antenas") },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF1C4654)),
                )
                NavigationBarItem(
                    selected = currentTab == 1, onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Default.Place, "Ruta") }, label = { Text("Ruta") },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF1C4654)),
                )
                NavigationBarItem(
                    selected = currentTab == 2, onClick = { currentTab = 2 },
                    icon = { Icon(Icons.Default.Place, "Mapa") }, label = { Text("Mapa") },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF1C4654)),
                )
                NavigationBarItem(
                    selected = currentTab == 3, onClick = { currentTab = 3 },
                    icon = { Icon(Icons.Default.Schedule, "Reloj") }, label = { Text("Reloj") },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF1C4654)),
                )
                NavigationBarItem(
                    selected = currentTab == 4, onClick = { currentTab = 4 },
                    icon = { Icon(Icons.Default.Terminal, "HEX") }, label = { Text("HEX") },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF1C4654)),
                )
                NavigationBarItem(
                    selected = currentTab == 5, onClick = { currentTab = 5 },
                    icon = { Icon(Icons.Default.Settings, "Ajustes") }, label = { Text("Ajustes") },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF1C4654)),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (currentTab) {
                0 -> AntenasScreen(
                    usbAdapters = usbAdapters,
                    selectedDeviceId = selectedUsb?.device?.deviceId,
                    serialConfig = serialConfig,
                    onSerialConfigChange = { serialConfig = it },
                    onRefresh = {
                        usbAdapters = UsbChipsetRegistry.scanAdapters(context)
                        val id = selectedUsb?.device?.deviceId
                        selectedUsb = usbAdapters.firstOrNull { it.device.deviceId == id }
                            ?: usbAdapters.firstOrNull { it.hasPermission }
                    },
                    onRequestUsbPermission = { UsbChipsetRegistry.requestUsbPermission(context, it.device) },
                    onSelectUsb = { selectedUsb = it },
                )
                1 -> RutaMedidoresScreen(
                    meters = routeMeters,
                    mruSummaries = mruSummaries,
                    selectedMru = selectedMru,
                    onSelectMru = { selectedMru = it; selectedPorcion = ""; autoFollowGps = false },
                    selectedPorcion = selectedPorcion,
                    onSelectPorcion = { selectedPorcion = it; autoFollowGps = false },
                    portionChoices = porciones,
                    operatorGps = operatorGps,
                    radiusMeters = radiusMeters,
                    onRadiusChange = { radiusMeters = it },
                    isBatchRunning = isBatchRunning,
                    isImporting = isImportingCatastro,
                    batchStatusText = batchStatusText,
                    activeSource = activeSource,
                    onRefreshGps = { autoFollowGps = true; operatorGps = LocationHelper.getBestLastKnownLocation(context) },
                    onImportIsu = { code -> importIsu(code) },
                    onImportProloga = { code -> importProloga(code) },
                    onSendIsu = { metersToSend ->
                        if (isImportingCatastro || isBatchRunning) {
                            batchStatusText = "Espera a que termine el proceso actual."
                        } else if (metersToSend.isEmpty()) {
                            batchStatusText = "No hay lecturas ISU pendientes de envío en esta MRU/porción."
                        } else {
                            val readerCode = sourcePreferences.getString("isu_reader_code", "").orEmpty()
                            if (readerCode.isBlank()) {
                                batchStatusText = "Falta el código del lector. Vuelve a descargar la asignación ISU."
                            } else {
                                isImportingCatastro = true
                                batchStatusText = "Enviando ${metersToSend.size} lectura(s) directamente a ISU…"
                                scope.launch {
                                    var accepted = 0
                                    val failures = mutableListOf<String>()
                                    try {
                                        for ((index, meter) in metersToSend.withIndex()) {
                                            try {
                                                val reading = meter.ultimoValorPrincipal.substringAfter("1.8.0=", "")
                                                withContext(Dispatchers.IO) {
                                                    IsuUploadClient.uploadReading(meter, reading, readerCode)
                                                }
                                                dao.upsertMedidor(meter.copy(isuEnviado = true))
                                                accepted++
                                            } catch (error: Exception) {
                                                failures += "${meter.numeroSerie}: ${error.message ?: "error"}"
                                            }
                                            batchStatusText = "Envío ISU ${index + 1}/${metersToSend.size} · $accepted aceptadas · ${failures.size} errores"
                                        }
                                        batchStatusText = if (failures.isEmpty()) {
                                            "ISU recibió $accepted lectura(s). Quedaron marcadas como enviadas."
                                        } else {
                                            "ISU aceptó $accepted lectura(s); ${failures.size} fallaron. " + failures.take(3).joinToString(" | ")
                                        }
                                    } finally {
                                        isImportingCatastro = false
                                    }
                                }
                            }
                        }
                    },
                    onImportExcelOrCsv = {
                        routeFileLauncher.launch(
                            arrayOf(
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "text/csv", "text/comma-separated-values", "*/*",
                            ),
                        )
                    },
                    onAddManualMeter = { numero, marca, lat, lon ->
                        scope.launch {
                            dao.upsertMedidor(
                                MedidorEntity(
                                    numeroSerie = numero, marcaReferencia = marca, mru = selectedMru,
                                    porcion = selectedPorcion, origen = "MANUAL",
                                    latitud = lat, longitud = lon, estadoLectura = "PENDIENTE",
                                ),
                            )
                        }
                    },
                    onUpdateMeterBrand = { meter, brand ->
                        scope.launch {
                            dao.upsertMedidor(meter.copy(marcaReferencia = brand))
                            batchStatusText = "Marca de ${meter.numeroSerie} guardada: $brand"
                        }
                    },
                    onReadSingleMeter = { startBatchRouteRead(listOf(it)) },
                    onReadRadiusBatch = { startBatchRouteRead(it) },
                    onCancelBatch = { activeJob?.cancel() },
                    jornadas = jornadas,
                    exportedDays = exportedDays,
                    onExportDay = { day ->
                        pendingExportDay = day
                        jornadaExportLauncher.launch("lecturas_jornada_$day.csv")
                    },
                    onDeleteDay = { day ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                dao.resetEstadoMedidoresJornada(day)
                                dao.borrarJornada(day)
                            }
                            exportedDays = exportedDays - day
                            batchStatusText = "Jornada $day borrada del teléfono. El catastro sigue intacto."
                        }
                    },
                    onExportDownload = {
                        scope.launch {
                            val latest = withContext(Dispatchers.IO) { dao.kwhTotalesRecientes() }
                                .distinctBy { it.medidorSerie }
                            val brands = routeMeters.associate { it.numeroSerie to it.marcaDetectada }
                            val rows = latest.map {
                                DownloadRow(it.medidorSerie, brands[it.medidorSerie].orEmpty(), it.valor, it.timestampMs)
                            }
                            val csv = DownloadCsv.build(rows)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, "Lecturas 1.8.0 - Energía activa")
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            context.startActivity(Intent.createChooser(send, "Exportar lecturas"))
                        }
                    },
                )
                2 -> MapaMedidoresScreen(
                    meters = allMeters,
                    mruSummaries = mruSummaries,
                    selectedMru = selectedMru,
                    operatorGps = operatorGps,
                    onReadMeter = { startBatchRouteRead(listOf(it)) },
                    onReadMeters = { startBatchRouteRead(it) },
                    onRefreshGps = { autoFollowGps = true; operatorGps = LocationHelper.getBestLastKnownLocation(context) },
                    onSelectMru = { selectedMru = it; selectedPorcion = ""; autoFollowGps = false },
                    isBatchRunning = isBatchRunning,
                    statusText = batchStatusText,
                    radiusMeters = radiusMeters,
                    selectedPorcion = selectedPorcion,
                    activeSource = activeSource,
                )
                3 -> ClockWritePlaceholder()
                4 -> DiagnosticoScreen(
                    frames = hexFrames,
                    onClear = { hexFrames.clear() },
                    onExportPcap = { pcapExportLauncher.launch("medidores_ec_serial_${System.currentTimeMillis()}.pcap") },
                )
                5 -> PrologaUsersScreen(
                    users = prologaUsers,
                    onSave = { code, name, cedula, password, enabled, previous ->
                        scope.launch {
                            runCatching {
                                val normalized = code.trim().uppercase()
                                val encrypted = if (password.isNotBlank()) PrologaSecretVault.encrypt(password)
                                    else previous?.encryptedPassword.orEmpty()
                                require(encrypted.isNotBlank()) { "Ingresa la contraseña Prologa." }
                                if (previous != null && previous.code != normalized) dao.deletePrologaUser(previous.code)
                                dao.upsertPrologaUser(
                                    PrologaUserEntity(
                                        code = normalized,
                                        name = name.trim(),
                                        cedula = cedula.trim(),
                                        encryptedPassword = encrypted,
                                        enabled = enabled,
                                        updatedAt = System.currentTimeMillis(),
                                    ),
                                )
                                batchStatusText = "Usuario Prologa $normalized guardado."
                            }.onFailure { batchStatusText = "No se pudo guardar el usuario: ${it.message}" }
                        }
                    },
                    onToggle = { user, enabled ->
                        scope.launch { dao.upsertPrologaUser(user.copy(enabled = enabled, updatedAt = System.currentTimeMillis())) }
                    },
                    onDelete = { user ->
                        scope.launch {
                            dao.deletePrologaUser(user.code)
                            batchStatusText = "Credenciales locales de ${user.code} eliminadas."
                        }
                    },
                    onImportDatabase = {
                        prologaDatabaseLauncher.launch(arrayOf("application/octet-stream", "application/x-sqlite3", "*/*"))
                    },
                )
            }
        }
    }
}

@Composable
private fun ClockWritePlaceholder() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("RELOJ · ESCRITURA", style = MaterialTheme.typography.headlineSmall, color = Cyan)
        Text("Esta sección queda reservada para configurar o escribir la hora y fecha del medidor. No ejecuta lecturas ni modificaciones por ahora.", color = Muted, style = MaterialTheme.typography.bodyLarge)
        Text("El procedimiento de escritura lo definiremos y validaremos por separado antes de habilitarlo.", color = Muted)
    }
}
