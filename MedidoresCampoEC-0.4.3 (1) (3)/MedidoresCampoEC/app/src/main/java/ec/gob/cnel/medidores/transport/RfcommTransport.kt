package ec.gob.cnel.medidores.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

data class PairedBluetoothDevice(
    val name: String,
    val address: String,
    val device: BluetoothDevice,
)

/**
 * Transporte Bluetooth Clásico SPP (RFCOMM) para antenas RF/ópticas emparejadas.
 * Muchos módulos RF en campo usan SPP (UUID 00001101-...) en lugar de BLE fe60.
 */
class RfcommTransport(
    private val device: BluetoothDevice,
) : Transport {

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        @SuppressLint("MissingPermission")
        fun getPairedDevices(context: Context): List<PairedBluetoothDevice> {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter: BluetoothAdapter = manager?.adapter ?: return emptyList()
            if (!adapter.isEnabled) return emptyList()
            return adapter.bondedDevices.map { dev ->
                PairedBluetoothDevice(
                    name = dev.name ?: "Bluetooth sin nombre",
                    address = dev.address,
                    device = dev,
                )
            }.sortedBy { it.name }
        }
    }

    private var socket: BluetoothSocket? = null

    override val isOpen: Boolean
        get() = socket?.isConnected == true

    @SuppressLint("MissingPermission")
    override suspend fun open(config: SerialConfig) = withContext(Dispatchers.IO) {
        val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
        s.connect()
        socket = s
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val s = socket ?: throw IOException("Socket Bluetooth SPP no conectado.")
        s.outputStream.write(bytes)
        s.outputStream.flush()
    }

    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        withContext(Dispatchers.IO) {
            val s = socket ?: throw IOException("Socket Bluetooth SPP no conectado.")
            val input = s.inputStream
            val deadline = System.currentTimeMillis() + timeoutMs
            while (input.available() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            if (input.available() == 0) return@withContext ByteArray(0)
            val buffer = ByteArray(maxBytes)
            val count = input.read(buffer)
            if (count <= 0) ByteArray(0) else buffer.copyOf(count)
        }

    override suspend fun close() = withContext(Dispatchers.IO) {
        runCatching { socket?.close() }
        socket = null
    }
}
