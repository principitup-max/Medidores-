package ec.gob.cnel.medidores.domain

import android.content.Context
import android.net.Uri
import android.database.sqlite.SQLiteDatabase
import ec.gob.cnel.medidores.data.PrologaUserEntity
import ec.gob.cnel.medidores.security.PrologaSecretVault
import java.io.File

/** Lee únicamente la tabla usuarios de servidor_credenciales.db; no copia la base al repositorio. */
object PrologaCredentialImporter {
    fun readUsers(context: Context, uri: Uri): List<PrologaUserEntity> {
        val temp = File.createTempFile("prologa_users_import_", ".db", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
            val db = SQLiteDatabase.openDatabase(temp.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                val table = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='usuarios'",
                    null,
                ).use { cursor -> cursor.moveToFirst() }
                require(table) { "El archivo no contiene la tabla usuarios del visor Prologa." }
                val users = mutableListOf<PrologaUserEntity>()
                db.rawQuery("SELECT alias, cedula, nombre, password, activo FROM usuarios", null).use { cursor ->
                    val codeCol = cursor.getColumnIndexOrThrow("alias")
                    val idCol = cursor.getColumnIndexOrThrow("cedula")
                    val nameCol = cursor.getColumnIndexOrThrow("nombre")
                    val passwordCol = cursor.getColumnIndexOrThrow("password")
                    val activeCol = cursor.getColumnIndexOrThrow("activo")
                    while (cursor.moveToNext()) {
                        val code = cursor.getString(codeCol)?.trim()?.uppercase().orEmpty()
                        val cedula = cursor.getString(idCol)?.trim().orEmpty()
                        val name = cursor.getString(nameCol)?.trim().orEmpty()
                        val password = cursor.getString(passwordCol).orEmpty()
                        if (code.isBlank() || cedula.isBlank() || name.isBlank() || password.isBlank()) continue
                        users += PrologaUserEntity(
                            code = code,
                            name = name,
                            cedula = cedula,
                            encryptedPassword = PrologaSecretVault.encrypt(password),
                            enabled = cursor.getInt(activeCol) == 1,
                            updatedAt = System.currentTimeMillis(),
                        )
                    }
                }
                require(users.isNotEmpty()) { "No se encontraron usuarios con código y credenciales válidas." }
                return users.distinctBy { it.code }
            } finally {
                db.close()
            }
        } finally {
            temp.delete()
        }
    }
}
