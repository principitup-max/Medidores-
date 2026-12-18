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
import ec.gob.cnel.medidores.transport.DetectedUsbAdapter
import ec.gob.cnel.medidores.transport.SerialConfig

@Composable
fun DiagnosticoScreen(
    frames: List<HexLogFrame>,
    monitorStatus: String,
    selectedAdapter: DetectedUsbAdapter?,
    serialConfig: SerialConfig,
    isMonitoring: Boolean,
    onStartMonitor: () -> Unit,
    onStopMonitor: () -> Unit,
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
                    Text("MONITOR USB · SOLO LECTURA", style = MaterialTheme.typography.titleMedium)
                    Text(selectedAdapter?.let { it.chipsetLabel + " · VID " + it.vendorIdHex + " / PID " + it.productIdHex + " · " + it.driverName } ?: "No hay antena seleccionada. Conéctala desde Antenas.", style = MaterialTheme.typography.bodySmall)
                    Text("Serial: " + serialConfig.baudRate + " · " + serialConfig.dataBits + " bits · " + serialConfig.stopBits + " stop", style = MaterialTheme.typography.bodySmall)
                    Text(monitorStatus, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onStartMonitor, enabled = !isMonitoring && selectedAdapter?.hasPermission == true && selectedAdapter.driver != null) { Text("Iniciar RX") }
                        OutlinedButton(onClick = onStopMonitor, enabled = isMonitoring) { Text("Detener") }
                    }
                    Text("No envía comandos. Los bytes recibidos se agregan a la bitácora y se incluyen en el PCAP al exportarlo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
