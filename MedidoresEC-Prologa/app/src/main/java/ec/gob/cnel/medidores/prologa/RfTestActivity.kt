package ec.gob.cnel.medidores.prologa

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.*
import ec.gob.cnel.medidores.prologa.rf.domain.MeterSessionManager
import ec.gob.cnel.medidores.prologa.rf.domain.ReadSessionEvent
import ec.gob.cnel.medidores.prologa.rf.protocol.catalog.ObisCatalog
import ec.gob.cnel.medidores.prologa.rf.protocol.iec62056.BrandClassifier
import ec.gob.cnel.medidores.prologa.rf.protocol.iec62056.Iec21
import ec.gob.cnel.medidores.prologa.rf.transport.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class RfTestActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var info: TextView
    private lateinit var log: TextView
    private var adapters: List<DetectedUsbAdapter> = emptyList()
    private var selected: DetectedUsbAdapter? = null
    private var serial = ""
    private var brand = ""
    private var account = ""
    private var mru = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        serial = intent.getStringExtra("serial").orEmpty()
        brand = intent.getStringExtra("brand").orEmpty()
        account = intent.getStringExtra("account").orEmpty()
        mru = intent.getStringExtra("mru").orEmpty()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18,18,18,18) }
        root.addView(TextView(this).apply { text = "PRUEBA DE LECTURA RF · NBJN"; textSize = 21f })
        info = TextView(this).apply { text = "MRU: $mru\nCuenta: $account\nMedidor: $serial\nMarca: $brand\nPuerto: 19200 · 8N1"; textSize = 14f; setPadding(0,12,0,12) }
        root.addView(info)
        root.addView(Button(this).apply { text = "Buscar antena USB / CH340"; setOnClickListener { scan() } })
        root.addView(Button(this).apply { text = "Conectar y leer energía activa (1.8.0)"; setOnClickListener { read() } })
        root.addView(Button(this).apply { text = "Cerrar"; setOnClickListener { finish() } })
        log = TextView(this).apply { textSize = 12f; setTextIsSelectable(true); setPadding(0,12,0,0) }
        val scroll = ScrollView(this); scroll.addView(log); root.addView(scroll, LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }

    private fun scan() {
        adapters = UsbChipsetRegistry.scanAdapters(this)
        if (adapters.isEmpty()) { info.text = "No se detectó adaptador USB. Conecta la antena NBJN mediante OTG."; return }
        val labels = adapters.map { "${it.deviceName} · ${it.chipsetLabel} · VID:${it.vendorIdHex} PID:${it.productIdHex} · permiso:${it.hasPermission}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Seleccionar antena USB").setItems(labels) { _, which ->
            selected = adapters[which]
            val a = selected!!
            if (!a.hasPermission) {
                UsbChipsetRegistry.requestUsbPermission(this, a.device)
                info.text = "Solicitud de permiso USB enviada. Acepta el permiso del sistema y vuelve a pulsar Buscar antena USB / CH340."
            } else info.text = "Antena seleccionada: ${a.chipsetLabel}\n19200 baudios · 8N1 · cuenta $account · $serial"
        }.setNegativeButton("Cancelar", null).show()
    }

    private fun read() {
        val a = selected
        if (a == null) { info.text = "Primero busca y selecciona la antena USB."; return }
        if (!a.hasPermission) { scan(); return }
        if (serial.isBlank()) { info.text = "El registro descargado no contiene número de medidor. No se enviaron comandos."; return }
        val declared = BrandClassifier.fromReference(brand)
        if (declared == BrandClassifier.Brand.UNKNOWN) { info.text = "Marca no reconocida ($brand). Selecciona una marca válida en el catastro antes de leer."; return }
        log.text = "Abriendo puerto USB...\n"
        val transport = Jn106Transport(UsbSerialTransport(this, a.driver ?: run {
            info.text = "No existe driver serial para este adaptador USB."; return
        }))
        scope.launch {
            try {
                MeterSessionManager(transport).runIdentificationAndRead(
                    meterId = serial,
                    obisList = ObisCatalog.quickReadSelection,
                    config = SerialConfig(baudRate=19200, dataBits=8, stopBits=1, parity=0, dtr=false, rts=false, timeoutMs=3000, retries=3),
                    expectedBrand = declared
                ).collect { event ->
                    when(event) {
                        is ReadSessionEvent.FrameLogged -> log.append("${event.frame.direction} ${event.frame.hex}  ${event.frame.detail}\n")
                        is ReadSessionEvent.Identified -> log.append("IDENTIFICADO: ${event.info.manufacturerCode} · ${event.info.meterModel} · ${event.info.brandClassification.brand.label}\n")
                        is ReadSessionEvent.ObisProgress -> log.append("OBIS ${event.entry.obis}: ${event.value} ${event.entry.unit} · BCC ${if(event.bccValid) "OK" else "NO VALIDADO"}\n")
                        is ReadSessionEvent.Failed -> log.append("FALLO: ${event.reason}\n")
                        ReadSessionEvent.Closed -> log.append("Sesión cerrada.\n")
                    }
                }
            } catch (e: Exception) { log.append("ERROR: ${e.message}\n") }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
