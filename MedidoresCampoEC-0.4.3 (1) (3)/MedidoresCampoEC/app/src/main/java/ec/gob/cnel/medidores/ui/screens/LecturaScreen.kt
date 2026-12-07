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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.protocol.catalog.ObisEntry

data class ObisReadResult(
    val obis: String,
    val nameEs: String,
    val value: String,
    val bccValid: Boolean,
)

@Composable
fun LecturaScreen(
    catalog: List<ObisEntry>,
    selectedObis: Set<String>,
    onToggleObis: (String) -> Unit,
    progressCurrent: Int,
    progressTotal: Int,
    isReading: Boolean,
    results: List<ObisReadResult>,
    onStartRead: () -> Unit,
    onCancelRead: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Lectura de Catálogo OBIS (Solo Lectura)",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Fase 2: peticiones R1 secuenciales con verificación BCC y cierre B0. Escritura deshabilitada.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isReading || progressTotal > 0) {
            item {
                val fraction = if (progressTotal > 0) progressCurrent.toFloat() / progressTotal else 0f
                Column {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Progreso: $progressCurrent / $progressTotal OBIS",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onStartRead,
                    enabled = !isReading && selectedObis.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Leer Seleccionados")
                }
                OutlinedButton(
                    onClick = onCancelRead,
                    enabled = isReading,
                ) {
                    Text("Cancelar")
                }
            }
        }

        items(catalog) { entry ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = selectedObis.contains(entry.obis),
                    onCheckedChange = { onToggleObis(entry.obis) },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "${entry.obis} — ${entry.nameEs}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Catálogo: ${entry.catalogFamily} · Unidad: ${entry.unit}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (results.isNotEmpty()) {
            item {
                Text(
                    text = "Valores Leídos",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(results) { res ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = res.obis, fontFamily = FontFamily.Monospace)
                            Text(text = res.nameEs, style = MaterialTheme.typography.bodySmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(text = res.value, fontFamily = FontFamily.Monospace)
                            Text(
                                text = if (res.bccValid) "BCC OK" else "BCC INVÁLIDO",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
