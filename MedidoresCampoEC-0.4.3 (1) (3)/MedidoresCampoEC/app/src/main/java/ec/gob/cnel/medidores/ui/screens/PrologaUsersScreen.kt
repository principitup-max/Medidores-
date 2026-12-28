package ec.gob.cnel.medidores.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ec.gob.cnel.medidores.data.PrologaUserEntity
import ec.gob.cnel.medidores.security.PrologaSecretVault

@Composable
fun PrologaUsersScreen(
    users: List<PrologaUserEntity>,
    onSave: (String, String, String, String, Boolean, PrologaUserEntity?) -> Unit,
    onToggle: (PrologaUserEntity, Boolean) -> Unit,
    onDelete: (PrologaUserEntity) -> Unit,
    onImportDatabase: () -> Unit,
) {
    var editing by remember { mutableStateOf<PrologaUserEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<PrologaUserEntity?>(null) }
    if (showEditor) {
        PrologaUserEditor(editing, { showEditor = false; editing = null }) { code, name, cedula, password, enabled ->
            onSave(code, name, cedula, password, enabled, editing)
            showEditor = false
            editing = null
        }
    }
    deleteCandidate?.let { user ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Eliminar ${user.code}") },
            text = { Text("Se eliminarán del teléfono las credenciales locales de ${user.name}. No se elimina su cuenta en SAP.") },
            confirmButton = { TextButton(onClick = { onDelete(user); deleteCandidate = null }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancelar") } },
        )
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Usuarios Prologa", style = MaterialTheme.typography.headlineSmall)
            Text("Las contraseñas se cifran en este teléfono con Android Keystore. No se publican en GitHub.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(search, { search = it }, label = { Text("Buscar por código, nombre o cédula") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(onClick = { editing = null; showEditor = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text("  Añadir usuario Prologa")
            }
            OutlinedButton(onClick = onImportDatabase, modifier = Modifier.fillMaxWidth()) {
                Text("Importar usuarios del visor (.db)")
            }
            Text("Selecciona el archivo servidor_credenciales.db extraído del ZIP del visor. Las contraseñas se cifran al importarlas.", style = MaterialTheme.typography.bodySmall)
        }
        items(users.filter {
            val q = search.trim()
            q.isBlank() || it.code.contains(q, true) || it.name.contains(q, true) || it.cedula.contains(q, true)
        }, key = { it.code }) { user ->
            var reveal by remember(user.code) { mutableStateOf(false) }
            val passwordText = if (reveal) runCatching { PrologaSecretVault.decrypt(user.encryptedPassword) }.getOrDefault("No disponible") else "••••••••"
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(user.code, style = MaterialTheme.typography.titleMedium)
                            Text(user.name)
                            Text("Cédula: ${user.cedula}", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = user.enabled, onCheckedChange = { onToggle(user, it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Contraseña: $passwordText", style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = { reveal = !reveal }) {
                            Icon(if (reveal) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Mostrar u ocultar contraseña")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editing = user; showEditor = true }) { Text("Editar") }
                        TextButton(onClick = { deleteCandidate = user }) { Text("Eliminar") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrologaUserEditor(
    user: PrologaUserEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean) -> Unit,
) {
    var code by remember(user?.code) { mutableStateOf(user?.code.orEmpty()) }
    var name by remember(user?.code) { mutableStateOf(user?.name.orEmpty()) }
    var cedula by remember(user?.code) { mutableStateOf(user?.cedula.orEmpty()) }
    var password by remember(user?.code) { mutableStateOf("") }
    var enabled by remember(user?.code) { mutableStateOf(user?.enabled ?: true) }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (user == null) "Nuevo usuario Prologa" else "Editar ${user.code}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(code, { code = it.uppercase().filter(Char::isLetterOrDigit).take(12) }, label = { Text("Código (ej. H28)") }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text("Nombre") }, singleLine = true)
                OutlinedTextField(cedula, { cedula = it.filter(Char::isDigit).take(13) }, label = { Text("Cédula SAP") }, singleLine = true)
                OutlinedTextField(
                    password, { password = it },
                    label = { Text(if (user == null) "Contraseña SAP" else "Nueva contraseña (vacío = conservar)") },
                    visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } },
                    singleLine = true,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Usuario activo")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    code.isBlank() || name.isBlank() || cedula.isBlank() -> "Completa código, nombre y cédula."
                    user == null && password.isBlank() -> "Ingresa la contraseña SAP."
                    else -> ""
                }
                if (error.isBlank()) onSave(code.trim(), name.trim(), cedula.trim(), password, enabled)
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
