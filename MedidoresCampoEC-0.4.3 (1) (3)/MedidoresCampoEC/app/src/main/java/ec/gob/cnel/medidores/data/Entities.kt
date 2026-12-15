package ec.gob.cnel.medidores.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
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
    val marcaDetectada: String = "",
    val prefijoIdentificacion: String = "",
    val subtipoJnm: String? = null,
    val cuenta: String = "",
    val nombreCliente: String = "",
    val direccionServicio: String = "",
    val mru: String = "",
    val porcion: String = "",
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
    val jornadaFecha: String = "",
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

data class JornadaResumen(val fecha: String, val cantidad: Int)

data class MruResumen(
    val mru: String,
    val latitud: Double?,
    val longitud: Double?,
    val cantidad: Long,
    val sinCoordenadas: Long,
)

data class JornadaExportRow(
    val fecha: String,
    val cuenta: String,
    val mru: String,
    val medidorSerie: String,
    val marca: String,
    val valor: String,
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

    @Query("DELETE FROM medidores")
    suspend fun deleteAllMedidores()

    @androidx.room.Transaction
    suspend fun replaceCatastro(batch: List<MedidorEntity>) {
        deleteAllMedidores()
        upsertMedidores(batch)
    }

    @Query("SELECT DISTINCT TRIM(porcion) FROM medidores WHERE TRIM(porcion) <> '' ORDER BY TRIM(porcion)")
    fun observePorciones(): Flow<List<String>>

    @Query("SELECT mru, AVG(latitud) AS latitud, AVG(longitud) AS longitud, COUNT(*) AS cantidad, SUM(CASE WHEN latitud IS NULL OR longitud IS NULL THEN 1 ELSE 0 END) AS sinCoordenadas FROM medidores WHERE TRIM(mru) <> '' GROUP BY mru ORDER BY mru ASC")
    fun observeMruResumenes(): Flow<List<MruResumen>>

    @Query("SELECT * FROM medidores WHERE mru = :mru ORDER BY numeroSerie ASC")
    fun observeMedidoresPorMru(mru: String): Flow<List<MedidorEntity>>

    @Insert
    suspend fun insertLectura(lectura: LecturaEntity)

    @Query("SELECT * FROM lecturas ORDER BY timestampMs DESC")
    fun observeLecturas(): Flow<List<LecturaEntity>>

    @Query("SELECT jornadaFecha AS fecha, COUNT(*) AS cantidad FROM lecturas WHERE jornadaFecha <> '' GROUP BY jornadaFecha ORDER BY jornadaFecha DESC")
    fun observeJornadas(): Flow<List<JornadaResumen>>

    @Query("SELECT l.jornadaFecha AS fecha, COALESCE(m.cuenta, '') AS cuenta, COALESCE(m.mru, '') AS mru, l.medidorSerie AS medidorSerie, COALESCE(m.marcaDetectada, m.marcaReferencia, '') AS marca, l.valor AS valor, l.timestampMs AS timestampMs FROM lecturas l LEFT JOIN medidores m ON m.numeroSerie = l.medidorSerie WHERE l.jornadaFecha = :fecha AND l.obis = '1.8.0' ORDER BY l.timestampMs ASC")
    suspend fun lecturasParaExportar(fecha: String): List<JornadaExportRow>

    @Query("UPDATE medidores SET estadoLectura = 'PENDIENTE', ultimoValorPrincipal = '', ultimaLecturaMs = 0 WHERE numeroSerie IN (SELECT medidorSerie FROM lecturas WHERE jornadaFecha = :fecha) AND strftime('%Y-%m-%d', ultimaLecturaMs / 1000, 'unixepoch', 'localtime') = :fecha")
    suspend fun resetEstadoMedidoresJornada(fecha: String)

    @Query("DELETE FROM lecturas WHERE jornadaFecha = :fecha")
    suspend fun borrarJornada(fecha: String)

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
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medidorDao(): MedidorDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** Migraciones explícitas. Cada cambio de esquema agrega una aquí. Nunca se borra la base en silencio. */
        private val MIGRATIONS: Array<Migration> = arrayOf(
            object : Migration(5, 6) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE medidores ADD COLUMN porcion TEXT NOT NULL DEFAULT ''")
                }
            },
            object : Migration(4, 5) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE medidores ADD COLUMN nombreCliente TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN direccionServicio TEXT NOT NULL DEFAULT ''")
                }
            },
            object : Migration(3, 4) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE lecturas ADD COLUMN jornadaFecha TEXT NOT NULL DEFAULT ''")
                }
            },
            object : Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE medidores ADD COLUMN cuenta TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN mru TEXT NOT NULL DEFAULT ''")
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
