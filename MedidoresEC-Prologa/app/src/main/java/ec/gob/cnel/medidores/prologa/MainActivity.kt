package ec.gob.cnel.medidores.prologa

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import android.content.Intent
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var resultBox: LinearLayout
    private lateinit var isuHost: EditText
    private lateinit var isuPort: EditText
    private lateinit var isuReader: EditText
    private lateinit var isuCompany: EditText
    private lateinit var prologaUrl: EditText
    private lateinit var sapClient: EditText
    private lateinit var prologaUser: EditText
    private lateinit var prologaPassword: EditText
    private var activeSource = "ISU"
    private var allMeters: List<MeterRow> = emptyList()
    private var activeMru: String? = null
    private var routeSummaries: List<RouteSummary> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (18 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(TextView(this).apply { text = "Medidores EC · Integraciones"; textSize = 23f; setTextColor(0xff102a43.toInt()) })
        root.addView(TextView(this).apply {
            text = "Consulta independiente de asignaciones y medidores. Esta versión solo descarga información; no modifica lecturas ni registros."
            textSize = 13f; setTextColor(0xff52606d.toInt()); setPadding(0, 8, 0, 16)
        })
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.addView(Button(this).apply { text = "ISU"; setOnClickListener { showSource("ISU") } }, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(Button(this).apply { text = "PROLOGA"; setOnClickListener { showSource("PROLOGA") } }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(tabs)

        val isuPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "isu" }
        isuPanel.addView(section("Conexión ISU · Servicio de lecturas"))
        isuHost = addField(isuPanel, "IP / servidor", "191.100.20.150")
        isuPort = addField(isuPanel, "Puerto", "11243")
        isuReader = addField(isuPanel, "Código de lector / equipo", "")
        isuCompany = addField(isuPanel, "Empresa", "ES1")
        isuPanel.addView(actionButton("Consultar asignaciones ISU") { loadIsu() })
        root.addView(isuPanel)

        val prologaPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "prologa"; visibility = View.GONE }
        prologaPanel.addView(section("Conexión Prologa · SAP OData"))
        prologaUrl = addField(prologaPanel, "URL OData (incluye /ZMOB_GW_SRV)", "https://201.219.23.39:8200/sap/opu/odata/sap/ZMOB_GW_SRV/")
        sapClient = addField(prologaPanel, "SAP Client", "310")
        prologaUser = addField(prologaPanel, "Usuario / cédula", "")
        prologaPassword = addField(prologaPanel, "Contraseña Prologa", "").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        prologaPanel.addView(actionButton("Consultar rutas y pendientes Prologa") { loadProloga() })
        root.addView(prologaPanel)

        status = TextView(this).apply {
            text = "Selecciona ISU o Prologa y consulta tus asignaciones."
            textSize = 13f; setTextColor(0xff334e68.toInt()); setPadding(0, 16, 0, 8)
        }
        root.addView(status)
        root.addView(section("MRU / rutas encontradas"))
        resultBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(resultBox)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun addField(parent: LinearLayout, label: String, value: String): EditText {
        parent.addView(TextView(this).apply { text = label; textSize = 12f; setTextColor(0xff52606d.toInt()); setPadding(0, 6, 0, 0) })
        val e = EditText(this).apply { setText(value); textSize = 14f; setSingleLine(true); setPadding(12, 4, 12, 4) }
        parent.addView(e)
        return e
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text; textSize = 16f; setTextColor(0xff102a43.toInt()); setPadding(0, 16, 0, 8)
    }

    private fun actionButton(text: String, click: () -> Unit) = Button(this).apply {
        this.text = text; setOnClickListener { click() }
    }

    private fun showSource(source: String) {
        activeSource = source
        val main = status.parent as? LinearLayout ?: return
        for (i in 0 until main.childCount) {
            val v = main.getChildAt(i)
            if (v.tag == "isu") v.visibility = if (source == "ISU") View.VISIBLE else View.GONE
            if (v.tag == "prologa") v.visibility = if (source == "PROLOGA") View.VISIBLE else View.GONE
        }
        status.text = if (source == "ISU") "ISU: consulta la ruta asignada al código de lector." else "Prologa: inicia sesión y consulta las rutas activas asignadas."
    }

    private fun loadIsu() {
        val host = isuHost.text.toString().trim()
        val port = isuPort.text.toString().trim()
        val reader = isuReader.text.toString().trim()
        val company = isuCompany.text.toString().trim().ifBlank { "ES1" }
        runLoad("Consultando ISU…") { IntegrationClients.downloadIsu(host, port, reader, company) }
    }

    private fun loadProloga() {
        val url = prologaUrl.text.toString().trim()
        val client = sapClient.text.toString().trim().ifBlank { "310" }
        val user = prologaUser.text.toString().trim()
        val pass = prologaPassword.text.toString()
        runLoad("Autenticando y consultando Prologa…") { IntegrationClients.downloadProloga(url, client, user, pass) }
    }

    private fun runLoad(message: String, work: () -> Pair<List<RouteSummary>, List<MeterRow>>) {
        status.text = message
        executor.execute {
            try {
                val result = work()
                runOnUiThread {
                    routeSummaries = result.first
                    allMeters = result.second
                    activeMru = null
                    renderResults()
                    val total = allMeters.size
                    val pending = allMeters.count { it.status == "PENDIENTE" }
                    status.text = "$activeSource · ${routeSummaries.size} MRU/rutas · $total medidores · $pending pendientes. Descarga de solo lectura completada."
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Error $activeSource: ${e.message ?: e.javaClass.simpleName}" }
            }
        }
    }

    private fun renderResults() {
        resultBox.removeAllViews()
        if (routeSummaries.isEmpty()) {
            resultBox.addView(TextView(this).apply { text = "No se encontraron MRU ni medidores."; setPadding(0, 8, 0, 8) })
            return
        }
        resultBox.addView(Button(this).apply {
            text = "Ver todas las MRU (${allMeters.size} medidores)"
            setOnClickListener { activeMru = null; renderResults() }
        })
        for (route in routeSummaries) {
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8, 6, 8, 6); setBackgroundColor(0xfff0f4f8.toInt()) }
            card.addView(Button(this).apply {
                text = "${route.mru} · ${route.pending} pendientes / ${route.total} total"
                gravity = Gravity.START
                setOnClickListener { activeMru = route.mru; renderResults() }
            })
            card.addView(TextView(this).apply {
                text = "Origen: ${route.source}   |   Leídos: ${route.read}"
                textSize = 12f; setTextColor(0xff52606d.toInt())
            })
            resultBox.addView(card)
            resultBox.addView(View(this), LinearLayout.LayoutParams(1, 6))
        }
        val visible = allMeters.filter { activeMru == null || it.mru == activeMru }
        resultBox.addView(TextView(this).apply {
            text = "Medidores ${activeMru?.let { "· MRU $it" } ?: "· todas las MRU"} (${visible.size})"
            textSize = 16f; setTextColor(0xff102a43.toInt()); setPadding(0, 14, 0, 8)
        })
        visible.forEach { m ->
            resultBox.addView(TextView(this).apply {
                text = "RF · Toca para leer | ${m.status} · ${m.serial}\nCuenta: ${m.account}   Marca: ${m.brand}   Modelo: ${m.model}\nCliente: ${m.customer}\nDirección: ${m.address}\nAnterior: ${m.previous}   Máxima: ${m.maximum}\nGPS: ${m.latitude}, ${m.longitude}\nID: ${m.rawId}"
                textSize = 12f; setTextColor(0xff243b53.toInt()); setPadding(10, 10, 10, 10)
                setBackgroundColor(if (m.status == "LEÍDO") 0xffe3fcef.toInt() else 0xfffff7e6.toInt())
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, RfTestActivity::class.java).apply {
                        putExtra("serial", m.serial)
                        putExtra("brand", m.brand)
                        putExtra("account", m.account)
                        putExtra("mru", m.mru)
                    })
                }
            })
            resultBox.addView(View(this).apply { setBackgroundColor(0xffd9e2ec.toInt()) }, LinearLayout.LayoutParams(-1, 1))
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
