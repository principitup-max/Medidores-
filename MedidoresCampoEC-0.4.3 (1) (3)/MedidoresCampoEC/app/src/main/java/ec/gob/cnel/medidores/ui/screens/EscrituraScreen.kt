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
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.data.EscrituraEntity
import ec.gob.cnel.medidores.domain.LabPolicy
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EscrituraScreen(
    meterId: String,
    onMeterIdChange: (String) -> Unit,
    selectedSourceLabel: String,
    backupValue: String,
    lastOutcomeText: String,
    isBusy: Boolean,
    auditHistory: List<EscrituraEntity>,
    onReadBackup: (obis: String) -> Unit,
    onExecuteClockWrite: (obis: String, newValue: String, confirmed: Boolean) -> Unit,
    labEnabled: Boolean = false,
    onSetLabMode: (Boolean) -> Unit = {},
    onExecuteLabReset: (obis: String, phrase: String, password: String) -> Unit = { _, _, _ -> },
) {
    var selectedObis by remember { mutableStateOf("0.9.1") }
    var newValue by remember {
        mutableStateOf(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()))
    }
    var confirmed by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Fase 3 · Escritura Controlada de Reloj", style = MaterialTheme.typography.titleLarge)
            Text(
                "Transporte: $selectedSourceLabel · Bloqueados: 1.8.0, 00030000, 08900001",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = meterId,
                        onValueChange = onMeterIdChange,
                        label = { Text("Número de medidor") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedObis == "0.9.1",
                            onClick = {
                                selectedObis = "0.9.1"
                                newValue = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                                confirmed = false
                            },
                            label = { Text("0.9.1 Hora") },
                        )
                        FilterChip(
                            selected = selectedObis == "0.9.2",
                            onClick = {
                                selectedObis = "0.9.2"
                                newValue = SimpleDateFormat("yy-MM-dd", Locale.US).format(Date())
                                confirmed = false
                            },
                            label = { Text("0.9.2 Fecha") },
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onReadBackup(selectedObis) },
                            enabled = !isBusy,
                        ) {
                            Text("1. Respaldar R1")
                        }
                        OutlinedButton(
                            onClick = {
                                val fmt = if (selectedObis == "0.9.1") "HH:mm:ss" else "yy-MM-dd"
                                newValue = SimpleDateFormat(fmt, Locale.US).format(Date())
                            },
                            enabled = !isBusy,
                        ) {
                            Text("Hora/Fecha actual")
                        }
                    }

                    Text(
                        "Respaldo actual: ${backupValue.ifBlank { "Pendiente (ejecutar R1)" }}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    OutlinedTextField(
                        value = newValue,
                        onValueChange = { newValue = it },
                        label = {
                            Text(
                                if (selectedObis == "0.9.1") "Nuevo valor (HH:MM:SS)" else "Nuevo valor (AA-MM-DD)",
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = confirmed,
                            onCheckedChange = { confirmed = it },
                            enabled = !isBusy && backupValue.isNotBlank(),
                        )
                        Text(
                            "Confirmo modificar $selectedObis de '$backupValue' a '$newValue' y verificar por relectura R1.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Button(
                        onClick = { onExecuteClockWrite(selectedObis, newValue, confirmed) },
                        enabled = !isBusy && confirmed && backupValue.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isBusy) "Ejecutando W1 + Relectura..." else "Ejecutar Escritura Controlada W1")
                    }

                    if (lastOutcomeText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            lastOutcomeText,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        item {
            LabResetCard(
                labEnabled = labEnabled,
                isBusy = isBusy,
                onSetLabMode = onSetLabMode,
                onExecuteLabReset = onExecuteLabReset,
            )
        }

        item {
            Text("Bitácora de Escrituras (Room)", style = MaterialTheme.typography.titleMedium)
        }

        items(auditHistory, key = { it.id }) { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${item.medidorSerie} · ${item.obis}", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (item.verificada) "VERIFICADA" else "FALLIDA",
                            color = if (item.verificada) Color(0xFF16A34A) else Color(0xFFDC2626),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "Respaldo: ${item.valorRespaldo} → Nuevo: ${item.valorNuevo} → Relectura: ${item.valorRelectura}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun LabResetCard(
    labEnabled: Boolean,
    isBusy: Boolean,
    onSetLabMode: (Boolean) -> Unit,
    onExecuteLabReset: (String, String, String) -> Unit,
) {
    var gatePhrase by remember { mutableStateOf("") }
    var obis by remember { mutableStateOf(LabPolicy.RESET_OBIS.first()) }
    var phrase by remember { mutableStateOf("") }
    // Solo en memoria: no se guarda en Room ni en preferencias, y se borra al ejecutar.
    var password by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Modo laboratorio",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFFDC2626),
            )
            if (!labEnabled) {
                Text(
                    "Habilita el reset de energía (1.8.0). Se apaga al cerrar la app. Escribe '${LabPolicy.ACTIVATE_PHRASE}' para activarlo.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = gatePhrase,
                    onValueChange = { gatePhrase = it },
                    label = { Text("Frase de activación") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onSetLabMode(true); gatePhrase = "" },
                    enabled = !isBusy && gatePhrase.trim() == LabPolicy.ACTIVATE_PHRASE,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Activar modo laboratorio")
                }
                return@Column
            }
            Text(
                "Reset a 0 con respaldo, relectura y restauración automática si no verifica. Escribe '${LabPolicy.RESET_PHRASE}' para habilitar.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LabPolicy.RESET_OBIS.forEach { code ->
                    FilterChip(
                        selected = obis == code,
                        onClick = { obis = code },
                        label = { Text(code) },
                    )
                }
            }
            OutlinedTextField(
                value = phrase,
                onValueChange = { phrase = it },
                label = { Text("Confirmación") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Contraseña (solo en memoria, opcional)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val pwd = password
                    password = ""
                    onExecuteLabReset(obis, phrase, pwd)
                },
                enabled = !isBusy && phrase.trim() == LabPolicy.RESET_PHRASE,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Ejecutar reset a 0 ($obis)")
            }
            OutlinedButton(
                onClick = { onSetLabMode(false) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Salir de modo laboratorio")
            }
        }
    }
}
