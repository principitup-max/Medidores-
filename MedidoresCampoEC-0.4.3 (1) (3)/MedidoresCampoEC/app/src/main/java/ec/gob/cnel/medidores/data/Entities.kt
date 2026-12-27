package ec.gob.cnel.medidores.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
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
    val tipoTransporte: String,
    val vidHex: String?,
    val pidHex: String?,
    val direccionMac: String?,
    val baudRate: Int = 19200,
    val ultimaConexionMs: Long,
)

@Entity(tableName = "prologa_users")
data class PrologaUserEntity(
    @androidx.room.PrimaryKey val code: String,
    val name: String,
    val cedula: String,
    val encryptedPassword: String,
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "medidores",
    primaryKeys = ["numeroSerie", "origen"],
    indices = [
        Index(value = ["mru"]),
        Index(value = ["mru", "porcion"]),
        Index(value = ["estadoLectura"]),
        Index(value = ["latitud", "longitud"]),
        Index(value = ["origen", "mru"]),
    ],
)
data class MedidorEntity(
    val numeroSerie: String,
    val marcaReferencia: String = "AUTO",
    val marcaDetectada: String = "",
    val prefijoIdentificacion: String = "",
    val subtipoJnm: String? = null,
    val cuenta: String = "",
    @ColumnInfo(defaultValue = "''") val instalacion: String = "",
    @ColumnInfo(defaultValue = "''") val marcaProloga: String = "",
    @ColumnInfo(defaultValue = "''") val estadoCruce: String = "",
    @ColumnInfo(defaultValue = "''") val prologaFecha: String = "",
    val nombreCliente: String = "",
    val direccionServicio: String = "",
    val mru: String = "",
    val porcion: String = "",
    @ColumnInfo(defaultValue = "'EXCEL'") val origen: String = "EXCEL",
    val latitud: Double? = null,
    val longitud: Double? = null,
    val estadoLectura: String = "PENDIENTE",
    val ultimoValorPrincipal: String = "",
    val ultimaLecturaMs: Long = 0L,
    @ColumnInfo(defaultValue = "''") val isuEmpresa: String = "",
    @ColumnInfo(defaultValue = "''") val isuDia: String = "",
    @ColumnInfo(defaultValue = "''") val isuRuta: String = "",
    @ColumnInfo(defaultValue = "''") val isuTipoCliente: String = "",
    @ColumnInfo(defaultValue = "''") val isuIdDocumento: String = "",
    @ColumnInfo(defaultValue = "''") val isuCifra: String = "",
    @ColumnInfo(defaultValue = "''") val isuLecturaMaxima: String = "",
    @ColumnInfo(defaultValue = "''") val isuLecturaAnterior: String = "",
    @ColumnInfo(defaultValue = "0") val isuEnviado: Boolean = false,
)

@Entity(
    tableName = "lecturas",
    indices = [
        Index(value = ["medidorSerie"]),
        Index(value = ["jornadaFecha", "obis"]),
        Index(value = ["timestampMs"]),
    ],
)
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

@Entity(
    tableName = "bitacora",
    indices = [Index(value = ["timestampMs"])],
)
data class BitacoraEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val direccion: String,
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrologaUser(user: PrologaUserEntity)

    @Query("SELECT * FROM prologa_users ORDER BY code ASC")
    fun observePrologaUsers(): Flow<List<PrologaUserEntity>>

    @Query("SELECT * FROM prologa_users WHERE code = :code LIMIT 1")
    suspend fun getPrologaUserByCode(code: String): PrologaUserEntity?

    @Query("DELETE FROM prologa_users WHERE code = :code")
    suspend fun deletePrologaUser(code: String)

    @Query("SELECT * FROM medidores WHERE origen = 'EXCEL' AND instalacion = :instalacion")
    suspend fun findCatastroByInstallation(instalacion: String): List<MedidorEntity>

    @Query("SELECT * FROM medidores WHERE origen = 'EXCEL' AND instalacion IN (:instalaciones) AND (mru = :porcion OR porcion = :porcion OR mru LIKE :porcion || '%')")
    suspend fun findCatastroByInstallationsInPortion(instalaciones: List<String>, porcion: String): List<MedidorEntity>

    @Query("SELECT * FROM medidores WHERE origen = :origen OR origen = 'MANUAL' ORDER BY numeroSerie ASC")
    fun observeMedidoresPorOrigen(origen: String): Flow<List<MedidorEntity>>

    @Query("DELETE FROM medidores WHERE origen = :origen")
    suspend fun deleteMedidoresPorOrigen(origen: String)

    @Query("SELECT DISTINCT porcion FROM medidores WHERE origen = :origen OR origen = 'MANUAL' ORDER BY porcion")
    fun observePorcionesPorOrigen(origen: String): Flow<List<String>>

    @Query("SELECT mru, AVG(latitud) AS latitud, AVG(longitud) AS longitud, COUNT(*) AS cantidad, SUM(CASE WHEN latitud IS NULL OR longitud IS NULL THEN 1 ELSE 0 END) AS sinCoordenadas FROM medidores WHERE origen = :origen OR origen = 'MANUAL' GROUP BY mru ORDER BY mru ASC")
    fun observeMruResumenesPorOrigen(origen: String): Flow<List<MruResumen>>

    @Query("SELECT * FROM medidores WHERE mru = :mru AND (origen = :origen OR origen = 'MANUAL') ORDER BY numeroSerie ASC")
    fun observeMedidoresPorMruYOrigen(mru: String, origen: String): Flow<List<MedidorEntity>>

    @Query("DELETE FROM medidores")
    suspend fun deleteAllMedidores()

    @androidx.room.Transaction
    suspend fun replaceCatastro(batch: List<MedidorEntity>) {
        // Actualizar el maestro Excel sin borrar rutas Prologa ni medidores manuales.
        deleteMedidoresPorOrigen("EXCEL")
        upsertMedidores(batch)
    }

    @Query("SELECT DISTINCT TRIM(porcion) FROM medidores WHERE TRIM(porcion) <> '' ORDER BY TRIM(porcion)")
    fun observePorciones(): Flow<List<String>>

    @Query("SELECT mru, AVG(latitud) AS latitud, AVG(longitud) AS longitud, COUNT(*) AS cantidad, SUM(CASE WHEN latitud IS NULL OR longitud IS NULL THEN 1 ELSE 0 END) AS sinCoordenadas FROM medidores WHERE TRIM(mru) <> '' GROUP BY mru ORDER BY mru ASC")
    fun observeMruResumenes(): Flow<List<MruResumen>>

    @Query("SELECT * FROM medidores WHERE mru = :mru ORDER BY numeroSerie ASC")
    fun observeMedidoresPorMru(mru: String): Flow<List<MedidorEntity>>

    @Query("SELECT * FROM medidores WHERE mru = :mru AND porcion = :porcion ORDER BY numeroSerie ASC")
    fun observeMedidoresPorMruYPorcion(mru: String, porcion: String): Flow<List<MedidorEntity>>

    @Query("SELECT * FROM medidores WHERE estadoLectura IN ('PENDIENTE', 'ERROR', 'LEYENDO') ORDER BY numeroSerie ASC")
    fun observeMedidoresPendientesYError(): Flow<List<MedidorEntity>>

    @Query("SELECT * FROM medidores WHERE mru = :mru AND estadoLectura IN ('PENDIENTE', 'ERROR', 'LEYENDO') ORDER BY numeroSerie ASC")
    fun observePendientesYErrorPorMru(mru: String): Flow<List<MedidorEntity>>

    @Query("SELECT COUNT(*) FROM medidores WHERE mru = :mru AND estadoLectura = 'PENDIENTE'")
    fun observePendientesPorMru(mru: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM medidores WHERE mru = :mru AND estadoLectura = 'ERROR'")
    fun observeErroresPorMru(mru: String): Flow<Int>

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
        PrologaUserEntity::class,
        MedidorEntity::class,
        LecturaEntity::class,
        EscrituraEntity::class,
        BitacoraEntity::class,
    ],
    version = 12,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medidorDao(): MedidorDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATIONS: Array<Migration> = arrayOf(
            object : Migration(11, 12) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE medidores ADD COLUMN prologaFecha TEXT NOT NULL DEFAULT ''")
                }
            },
            object : Migration(10, 11) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE medidores ADD COLUMN instalacion TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN marcaProloga TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN estadoCruce TEXT NOT NULL DEFAULT ''")
                }
            },
            object : Migration(9, 10) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS prologa_users (code TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, cedula TEXT NOT NULL, encryptedPassword TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1, updatedAt INTEGER NOT NULL)")
                }
            },
            object : Migration(8, 9) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuEmpresa TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuDia TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuRuta TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuTipoCliente TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuIdDocumento TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuCifra TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuLecturaMaxima TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuLecturaAnterior TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE medidores ADD COLUMN isuEnviado INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(7, 8) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE medidores_new (numeroSerie TEXT NOT NULL, marcaReferencia TEXT NOT NULL, marcaDetectada TEXT NOT NULL, prefijoIdentificacion TEXT NOT NULL, subtipoJnm TEXT, cuenta TEXT NOT NULL, nombreCliente TEXT NOT NULL, direccionServicio TEXT NOT NULL, mru TEXT NOT NULL, porcion TEXT NOT NULL, origen TEXT NOT NULL DEFAULT 'EXCEL', latitud REAL, longitud REAL, estadoLectura TEXT NOT NULL, ultimoValorPrincipal TEXT NOT NULL, ultimaLecturaMs INTEGER NOT NULL, PRIMARY KEY(numeroSerie, origen))")
                    db.execSQL("INSERT INTO medidores_new (numeroSerie, marcaReferencia, marcaDetectada, prefijoIdentificacion, subtipoJnm, cuenta, nombreCliente, direccionServicio, mru, porcion, origen, latitud, longitud, estadoLectura, ultimoValorPrincipal, ultimaLecturaMs) SELECT numeroSerie, marcaReferencia, marcaDetectada, prefijoIdentificacion, subtipoJnm, cuenta, nombreCliente, direccionServicio, mru, porcion, 'EXCEL', latitud, longitud, estadoLectura, ultimoValorPrincipal, ultimaLecturaMs FROM medidores")
                    db.execSQL("DROP TABLE medidores")
                    db.execSQL("ALTER TABLE medidores_new RENAME TO medidores")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_mru ON medidores(mru)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_mru_porcion ON medidores(mru, porcion)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_estadoLectura ON medidores(estadoLectura)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_latitud_longitud ON medidores(latitud, longitud)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_origen_mru ON medidores(origen, mru)")
                }
            },
            object : Migration(6, 7) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_mru ON medidores(mru)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_mru_porcion ON medidores(mru, porcion)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_estadoLectura ON medidores(estadoLectura)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_medidores_latitud_longitud ON medidores(latitud, longitud)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_lecturas_medidorSerie ON lecturas(medidorSerie)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_lecturas_jornadaFecha_obis ON lecturas(jornadaFecha, obis)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_lecturas_timestampMs ON lecturas(timestampMs)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_bitacora_timestampMs ON bitacora(timestampMs)")
                }
            },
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