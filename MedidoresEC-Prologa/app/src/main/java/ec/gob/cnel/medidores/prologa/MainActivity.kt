package ec.gob.cnel.medidores.prologa

import android.app.Activity
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private val providerUri = Uri.parse("content://ec.gob.cnel.prologa.rfprovider/zprologarf")
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val title = TextView(this).apply {
            text = "Medidores EC – Prologa"
            textSize = 23f
            gravity = Gravity.CENTER_VERTICAL
        }
        val subtitle = TextView(this).apply {
            text = "Complemento independiente · diagnóstico de conexión"
            textSize = 14f
            setPadding(0, pad / 3, 0, pad)
        }
        val button = Button(this).apply {
            text = "Comprobar proveedor Prologa"
            setOnClickListener { inspectProvider() }
        }
        output = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
            text = "Esta herramienta solo consulta metadatos. No modifica lecturas ni registros."
            setPadding(0, pad, 0, pad)
        }
        root.addView(title)
        root.addView(subtitle)
        root.addView(button)
        root.addView(output)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun inspectProvider() {
        output.text = "Consultando: $providerUri\n\n"
        try {
            val cursor: Cursor? = contentResolver.query(providerUri, null, null, null, null)
            if (cursor == null) {
                output.append("El proveedor respondió sin Cursor. No se realizó ninguna escritura.")
                return
            }
            cursor.use { c ->
                output.append("Conexión: proveedor accesible\n")
                output.append("Columnas expuestas (${c.columnCount}):\n")
                c.columnNames.forEach { name -> output.append(" • $name\n") }
                output.append("\nRegistros visibles: ${c.count}\n")
                output.append("\nNo se han leído valores personales ni modificado datos.")
            }
        } catch (e: SecurityException) {
            output.append("Permiso denegado: ${e.message}\n")
            output.append("Verifica que Prologa esté instalada y que Android haya concedido READ_PERMISSION.")
        } catch (e: Exception) {
            output.append("No fue posible consultar el proveedor: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
