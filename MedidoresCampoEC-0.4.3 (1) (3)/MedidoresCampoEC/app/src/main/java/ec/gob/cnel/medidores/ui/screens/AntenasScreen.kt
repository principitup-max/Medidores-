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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.transport.DetectedUsbAdapter
import ec.gob.cnel.medidores.transport.DiscoveredBleDevice
import ec.gob.cnel.medidores.transport.PairedBluetoothDevice
import ec.gob.cnel.medidores.transport.SerialConfig

@Composable
fun AntenasScreen(
    usbAdapters: List<DetectedUsbAdapter>,
    bleDevices: List<DiscoveredBleDevice>,
    pairedBtDevices: List<PairedBluetoothDevice>,
    isScanningBle: Boolean,
    selectedSourceLabel: String,
    serialConfig: SerialConfig,
    onSerialConfigChange: (SerialConfig) -> Unit,
    onRefreshAll: () -> Unit,
    onScanBle: () -> Unit,
    onRequestUsbPermission: (DetectedUsbAdapter) -> Unit,
    onSelectUsb: (DetectedUsbAdapter) -> Unit,
    onSelectBle: (DiscoveredBleDevice) -> Unit,
    onSelectPairedBt: (PairedBluetoothDevice) -> Unit,
    onSelectTcpSimulator: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Antenas y Adaptadores",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        text = "Activo: $selectedSourceLabel",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                OutlinedButton(onClick = onRefreshAll) {
                    Text("Actualizar")
                }
            }
        }

        // Configuración serial editable en campo (Sección 7: baudios/paridad por verificar)
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Parámetros Seriales (DTR/RTS apagados)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(9600, 19200, 300).forEach { baud ->
                            FilterChip(
                                selected = serialConfig.baudRate == baud,
                                onClick = { onSerialConfigChange(serialConfig.copy(baudRate = baud)) },
                                label = { Text("$baud") },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "8N1", 2 to "Par (E)", 1 to "Impar (O)").forEach { (parity, label) ->
                            FilterChip(
                                selected = serialConfig.parity == parity,
                                onClick = { onSerialConfigChange(serialConfig.copy(parity = parity)) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }

        // Sección USB-Serial OTG
        item {
            Text(
                text = "USB-Serial OTG (${usbAdapters.size} detectados)",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        if (usbAdapters.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "No se detectaron dispositivos USB OTG",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Conecta tu antena CH34x (1a86), FTDI (0403), CP21xx (10c4) o PL2303 (067b) con adaptador OTG y pulsa Actualizar.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
            items(usbAdapters) { adapter ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = adapter.chipsetLabel, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "VID: 0x${adapter.vendorIdHex} · PID: 0x${adapter.productIdHex} · ${adapter.deviceName}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (adapter.hasPermission) {
                            Button(onClick = { onSelectUsb(adapter) }) {
                                Text("Usar adaptador USB")
                            }
                        } else {
                            Button(onClick = { onRequestUsbPermission(adapter) }) {
                                Text("Solicitar permiso USB")
                            }
                        }
                    }
                }
            }
        }

        // Sección Bluetooth BLE fe60
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Bluetooth BLE (fe60)",
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(onClick = onScanBle, enabled = !isScanningBle) {
                    Text(if (isScanningBle) "Escaneando..." else "Escanear BLE")
                }
            }
        }

        items(bleDevices) { ble ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (ble.hasFe60Service) "${ble.name} [Servicio fe60]" else ble.name,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "${ble.address} · RSSI ${ble.rssi} dBm",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(onClick = { onSelectBle(ble) }) {
                        Text("Conectar BLE")
                    }
                }
            }
        }

        // Sección Bluetooth Clásico SPP emparejados
        item {
            Text(
                text = "Bluetooth Clásico SPP emparejados (${pairedBtDevices.size})",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        items(pairedBtDevices) { bt ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(text = bt.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = bt.address,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = { onSelectPairedBt(bt) }) {
                        Text("Usar Bluetooth SPP")
                    }
                }
            }
        }

        // Simulador TCP de respaldo
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Simulador TCP Local (10.0.2.2:7001)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = onSelectTcpSimulator) {
                        Text("Usar Simulador TCP")
                    }
                }
            }
        }
    }
}
