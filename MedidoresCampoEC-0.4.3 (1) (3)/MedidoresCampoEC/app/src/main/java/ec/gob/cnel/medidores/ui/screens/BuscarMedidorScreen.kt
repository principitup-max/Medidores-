package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.protocol.iec62056.Iec21

@Composable
fun BuscarMedidorScreen(
    meterId: String,
    onMeterIdChange: (String) -> Unit,
    brandReference: String,
    onBrandReferenceChange: (String) -> Unit,
    identification: Iec21.IdentificationResponse?,
    isBusy: Boolean,
    onIdentifyAndRead: () -> Unit,
) {
    var brandMenuExpanded by remember { mutableStateOf(false) }
    val brandOptions = listOf(
        "AUTO", "NINGBO", "JIANAN", "XILE", "SUNRISE", "WASION",
        "STAR", "SANXING", "WASION34", "HEXING",
        "CONTELECA", "SONGHE", "SENTAI", "TRJ", "JH",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Identificar Medidor (IEC 62056-21)",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "La marca se determina automáticamente a partir de la respuesta a /?ID! (tabla NBJN 2.3).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = meterId,
            onValueChange = onMeterIdChange,
            label = { Text("Número de serie / ID (ej. 1002009425)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = brandReference,
                onValueChange = {},
                readOnly = true,
                label = { Text("Marca del medidor") },
                supportingText = { Text("AUTO intenta identificarla; elegir una marca fuerza su perfil.") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().clickable { brandMenuExpanded = true },
            )
            DropdownMenu(
                expanded = brandMenuExpanded,
                onDismissRequest = { brandMenuExpanded = false },
                modifier = Modifier.fillMaxWidth(),
            ) {
                brandOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onBrandReferenceChange(option)
                            brandMenuExpanded = false
                        },
                    )
                }
            }
        }


        Button(
            onClick = onIdentifyAndRead,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (isBusy) "Consultando..." else "Enviar /?ID! e Iniciar Lectura")
        }

        if (identification != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Marca detectada: ${if (identification.brandClassification.brand == ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.STAR34) "STAR" else identification.brandClassification.brand.label}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Respuesta: ${identification.rawLine}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Modelo: ${identification.meterModel} · Código interno: ${identification.brandClassification.brand.internalCode ?: "N/A"}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (identification.brandClassification.jnmSubtype != null) {
                        Text(
                            text = "Subtipo JNM: ${identification.brandClassification.jnmSubtype.probableModel}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        text = identification.brandClassification.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
