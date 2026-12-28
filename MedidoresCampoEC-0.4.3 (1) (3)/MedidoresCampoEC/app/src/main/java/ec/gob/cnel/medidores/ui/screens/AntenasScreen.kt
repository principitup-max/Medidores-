package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.transport.DetectedUsbAdapter
import ec.gob.cnel.medidores.transport.SerialConfig

@Composable
fun AntenasScreen(
    usbAdapters: List<DetectedUsbAdapter>,
    selectedDeviceId: Int?,
    serialConfig: SerialConfig,
    onSerialConfigChange: (SerialConfig) -> Unit,
    onRefresh: () -> Unit,
    onRequestUsbPermission: (DetectedUsbAdapter) -> Unit,
    onSelectUsb: (DetectedUsbAdapter) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Conexión de antena", style = MaterialTheme.typography.headlineSmall)
            Text("Conexión física por USB OTG · Sin Bluetooth ni simuladores", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (selectedDeviceId == null) "ANTENA NO SELECCIONADA" else "ANTENA USB SELECCIONADA",
                        color = if (selectedDeviceId == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        usbAdapters.firstOrNull { it.device.deviceId == selectedDeviceId }?.let { "${it.chipsetLabel} · ${it.deviceName}" }
                            ?: "Conecta la antena al teléfono con un adaptador OTG.",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Text("Buscar / actualizar USB") }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Comunicación serial", style = MaterialTheme.typography.titleMedium)
                    Text("Selecciona el perfil según la antena. Los dos protocolos Sanxing quedan disponibles; el anterior no se elimina.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Text("Perfiles Sanxing", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = serialConfig.baudRate == 19200 && serialConfig.dataBits == 8 && serialConfig.parity == 0,
                            onClick = { onSerialConfigChange(serialConfig.copy(baudRate = 19200, dataBits = 8, parity = 0, stopBits = 1)) },
                            label = { Text("Anterior · 8N1") },
                        )
                        FilterChip(
                            selected = serialConfig.baudRate == 19200 && serialConfig.dataBits == 7 && serialConfig.parity == 2,
                            onClick = { onSerialConfigChange(serialConfig.copy(baudRate = 19200, dataBits = 7, parity = 2, stopBits = 1)) },
                            label = { Text("Original · 7E1") },
                        )
                    }
                    Text("Otros parámetros (pruebas)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(9600, 19200).forEach { baud ->
                            FilterChip(
                                selected = serialConfig.baudRate == baud,
                                onClick = { onSerialConfigChange(serialConfig.copy(baudRate = baud)) },
                                label = { Text("$baud") },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            SerialConfig(dataBits = 8, parity = 2) to "8E1",
                            SerialConfig(dataBits = 8, parity = 1) to "8O1",
                        ).forEach { (profile, label) ->
                            FilterChip(
                                selected = serialConfig.dataBits == profile.dataBits && serialConfig.parity == profile.parity,
                                onClick = {
                                    onSerialConfigChange(serialConfig.copy(dataBits = profile.dataBits, parity = profile.parity))
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }
        item { Text("Dispositivos detectados · ${usbAdapters.size}", style = MaterialTheme.typography.titleMedium) }
        if (usbAdapters.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("No se detecta una antena USB", style = MaterialTheme.typography.titleMedium)
                        Text("Comprueba el cable OTG y vuelve a buscar. Se reconocen adaptadores CH340/CH34x, FTDI, CP21xx y PL2303.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            items(usbAdapters, key = { it.device.deviceId }) { adapter ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (adapter.hasPermission) onSelectUsb(adapter) else onRequestUsbPermission(adapter)
                    },
                    colors = CardDefaults.cardColors(
                        containerColor = if (adapter.device.deviceId == selectedDeviceId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(adapter.chipsetLabel, style = MaterialTheme.typography.titleMedium)
                        Text("${adapter.deviceName} · VID ${adapter.vendorIdHex} / PID ${adapter.productIdHex}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider()
                        Text("Identificación del dispositivo", style = MaterialTheme.typography.labelLarge)
                        Text("Fabricante USB: ${adapter.manufacturerName}", style = MaterialTheme.typography.bodySmall)
                        Text("Producto USB: ${adapter.productName}", style = MaterialTheme.typography.bodySmall)
                        Text("Número de serie USB: ${adapter.serialNumber ?: if (adapter.hasPermission) "No informado" else "Autoriza el USB para consultarlo"}", style = MaterialTheme.typography.bodySmall)
                        Text("Clase: ${adapter.deviceClassLabel}", style = MaterialTheme.typography.bodySmall)
                        Text("Controlador detectado: ${adapter.driverName} · Puertos: ${adapter.portCount}", style = MaterialTheme.typography.bodySmall)
                        Text(adapter.interfacesSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            when {
                                adapter.device.deviceId == selectedDeviceId && adapter.hasPermission -> "Seleccionada y autorizada"
                                adapter.hasPermission -> "Permiso USB concedido"
                                else -> "Requiere permiso USB"
                            },
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            if (adapter.device.deviceId == selectedDeviceId && adapter.hasPermission) "Antena conectada · seleccionada"
                            else if (adapter.hasPermission) "Toca esta antena para conectarla"
                            else "Toca esta antena para autorizarla y conectarla",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
