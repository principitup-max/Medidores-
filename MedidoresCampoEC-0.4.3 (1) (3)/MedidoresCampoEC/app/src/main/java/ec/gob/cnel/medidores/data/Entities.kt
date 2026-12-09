package ec.gob.cnel.medidores.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "antenas")
data class AntenaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    val tipoTransporte: String, // USB_SERIAL | BLE_FE60 | BT_SPP | TCP_SIMULADOR
    val vidHex: String?,
    val pidHex: String?,
    val direccionMac: String?,
    val baudRate: Int = 19200,
    val ultimaConexionMs: Long,
)

@Entity(tableName = "medidores")
data class MedidorEntity(
    @PrimaryKey val numeroSerie: String,
    val marcaReferencia: String = "AUTO",
    @ColumnInfo(defaultValue = "''") val cuenta: String = "",
    @ColumnInfo(defaultValue = "''") val mru: String = "",
    val marcaDetectada: String = "",
    val prefijoIdentificacion: String = "",
    val subtipoJnm: String? = null,
    val latitud: Double? = null,
    val longitud: Double? = null,
    val estadoLectura: String = "PENDIENTE", // PENDIENTE | LEYENDO | LEIDO | ERROR
    val ultimoValorPrincipal: String = "",
    val ultimaLecturaMs: Long = 0L,
)

@Entity(tableName = "lecturas")
data class LecturaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medidorSerie: String,
    val obis: String,
    val descripcion: String,
    val valor: String,
    val bccValido: Boolean,
    val timestampMs: Long,
)

/**
 * Entidad reservada para Fase 3 (escritura controlada con respaldo, relectura y comparación).
 * En Fase 1 y 2 no se realizan operaciones de escritura.
 */
@Entity(tableName = "escrituras")
data class EscrituraEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medidorSerie: String,
    val obis: String,
    val valorRespaldo: String,
    val valorNuevo: String,
    val valorRelectura: String,
    val verificada: Boolean,
    val timestampMs: Long,
)

@Entity(tableName = "bitacora")
data class BitacoraEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val direccion: String, // TX | RX | INFO | ERROR
    val hex: String,
    val ascii: String,
    val detalle: String,
    val timestampMs: Long,
)

@Dao
interface MedidorDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedidor(medidor: MedidorEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedidores(medidores: List<MedidorEntity>)

    @Query("SELECT * FROM medidores ORDER BY numeroSerie ASC")
    fun observeMedidores(): Flow<List<MedidorEntity>>

    @Insert
    suspend fun insertLectura(lectura: LecturaEntity)

    @Query("SELECT * FROM lecturas ORDER BY timestampMs DESC")
    fun observeLecturas(): Flow<List<LecturaEntity>>

    @Insert
    suspend fun insertEscritura(escritura: EscrituraEntity)

    @Query("SELECT * FROM escrituras ORDER BY timestampMs DESC LIMIT 50")
    fun observeEscrituras(): Flow<List<EscrituraEntity>>

    @Insert
    suspend fun insertBitacora(entry: BitacoraEntity)

    @Query("SELECT * FROM bitacora ORDER BY timestampMs DESC LIMIT 200")
    fun observeBitacora(): Flow<List<BitacoraEntity>>

    @Query("SELECT * FROM lecturas WHERE obis = '1.8.0' ORDER BY timestampMs DESC")
    suspend fun kwhTotalesRecientes(): List<LecturaEntity>

    @Query("DELETE FROM bitacora WHERE id NOT IN (SELECT id FROM bitacora ORDER BY timestampMs DESC LIMIT 2000)")
    suspend fun pruneBitacora()

    @Query("DELETE FROM bitacora")
    suspend fun clearBitacora()
}

@Database(
    entities = [
        AntenaEntity::class,
        MedidorEntity::class,
        LecturaEntity::class,
        EscrituraEntity::class,
        BitacoraEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medidorDao(): MedidorDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** Migraciones explícitas. Cada cambio de esquema agrega una aquí. Nunca se borra la base en silencio. */
        private val MIGRATIONS: Array<Migration> = arrayOf(
            object : Migration(2, 3) {
                override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                    database.execSQL("ALTER TABLE medidores ADD COLUMN cuenta TEXT NOT NULL DEFAULT ''")
                    database.execSQL("ALTER TABLE medidores ADD COLUMN mru TEXT NOT NULL DEFAULT ''")
                }
            },
        )

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "medidores_ec.db",
                ).addMigrations(*MIGRATIONS).build().also { INSTANCE = it }
            }
    }
}
