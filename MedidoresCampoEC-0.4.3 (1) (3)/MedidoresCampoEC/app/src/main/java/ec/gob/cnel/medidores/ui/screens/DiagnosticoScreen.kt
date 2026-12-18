package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.domain.HexLogFrame

@Composable
fun DiagnosticoScreen(
    frames: List<HexLogFrame>,
    onClear: () -> Unit,
    onExportPcap: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("CAPTURA PCAP · COMUNICACIÓN REAL", style = MaterialTheme.typography.titleMedium)
                    Text("El registro captura automáticamente todos los bytes TX/RX que intercambia la aplicación con la antena durante las lecturas. No abre un segundo puerto USB ni envía comandos desde esta pantalla.", style = MaterialTheme.typography.bodySmall)
                    Text("Exporta el PCAP después de realizar las pruebas de lectura.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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
                        text = "Diagnóstico — Bitácora Hex",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        text = "Trazas TX/RX en hexadecimal y ASCII para verificación en campo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onExportPcap) { Text("PCAP") }
                    OutlinedButton(onClick = onClear) { Text("Limpiar") }
                }
            }
        }

        if (frames.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Sin tramas registradas todavía.")
                    }
                }
            }
        } else {
            items(frames) { frame ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "[${frame.direction}] ${frame.detail}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        if (frame.hex.isNotEmpty()) {
                            Text(
                                text = "HEX:   ${frame.hex}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (frame.ascii.isNotEmpty()) {
                            Text(
                                text = "ASCII: ${frame.ascii}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
