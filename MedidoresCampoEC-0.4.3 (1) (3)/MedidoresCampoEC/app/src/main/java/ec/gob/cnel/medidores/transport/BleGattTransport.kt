package ec.gob.cnel.medidores.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

data class DiscoveredBleDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val hasFe60Service: Boolean,
    val device: BluetoothDevice,
)

/**
 * Escáner y transporte BLE GATT para servicio fe60 y características fe61/fe62 (Sección 2.1).
 * Utiliza android.bluetooth nativo para evitar incompatibilidades de versión en campo.
 */
class BleGattTransport(
    private val context: Context,
    private val device: BluetoothDevice,
) : Transport {

    companion object {
        val SERVICE_FE60: UUID = UUID.fromString("0000fe60-0000-1000-8000-00805f9b34fb")
        val CHAR_FE61: UUID = UUID.fromString("0000fe61-0000-1000-8000-00805f9b34fb")
        val CHAR_FE62: UUID = UUID.fromString("0000fe62-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        @SuppressLint("MissingPermission")
        suspend fun scanNearbyDevices(
            context: Context,
            durationMs: Long = 4500L,
        ): List<DiscoveredBleDevice> = withContext(Dispatchers.IO) {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter: BluetoothAdapter = manager?.adapter ?: return@withContext emptyList()
            if (!adapter.isEnabled) return@withContext emptyList()
            val scanner = adapter.bluetoothLeScanner ?: return@withContext emptyList()

            val found = linkedMapOf<String, DiscoveredBleDevice>()
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val dev = result.device ?: return
                    val hasFe60 = result.scanRecord?.serviceUuids?.any {
                        it.uuid == SERVICE_FE60
                    } == true
                    val name = dev.name ?: result.scanRecord?.deviceName ?: "BLE sin nombre"
                    found[dev.address] = DiscoveredBleDevice(
                        name = name,
                        address = dev.address,
                        rssi = result.rssi,
                        hasFe60Service = hasFe60,
                        device = dev,
                    )
                }
            }

            scanner.startScan(callback)
            try {
                delay(durationMs)
            } finally {
                runCatching { scanner.stopScan(callback) }
            }
            found.values.sortedByDescending { if (it.hasFe60Service) 1000 + it.rssi else it.rssi }
        }
    }

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val rxQueue = ConcurrentLinkedQueue<Byte>()
    private var connected = false

    override val isOpen: Boolean
        get() = connected && gatt != null && writeChar != null

    @SuppressLint("MissingPermission")
    override suspend fun open(config: SerialConfig) = withContext(Dispatchers.IO) {
        val ready = CompletableDeferred<Unit>()
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connected = true
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connected = false
                    if (!ready.isCompleted) {
                        ready.completeExceptionally(IOException("BLE desconectado (status=$status)"))
                    }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    ready.completeExceptionally(IOException("Error descubriendo servicios BLE ($status)"))
                    return
                }
                val service = g.getService(SERVICE_FE60)
                if (service == null) {
                    ready.completeExceptionally(IOException("El dispositivo no expone el servicio 0xfe60."))
                    return
                }
                val chars = service.characteristics
                val wChar = chars.firstOrNull {
                    (it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
                } ?: service.getCharacteristic(CHAR_FE61) ?: service.getCharacteristic(CHAR_FE62)

                val nChar = chars.firstOrNull {
                    (it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
                } ?: service.getCharacteristic(CHAR_FE62) ?: service.getCharacteristic(CHAR_FE61)

                writeChar = wChar
                if (nChar != null) {
                    g.setCharacteristicNotification(nChar, true)
                    val desc = nChar.getDescriptor(CCCD_UUID)
                    if (desc != null) {
                        @Suppress("DEPRECATION")
                        desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        g.writeDescriptor(desc)
                    }
                }
                if (!ready.isCompleted) ready.complete(Unit)
            }

            @Deprecated("Deprecated in Android 13")
            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                @Suppress("DEPRECATION")
                val data = characteristic.value ?: return
                for (b in data) rxQueue.add(b)
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                for (b in value) rxQueue.add(b)
            }
        }

        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        withTimeout(config.timeoutMs + 4000L) {
            ready.await()
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val g = gatt ?: throw IOException("GATT no conectado.")
        val ch = writeChar ?: throw IOException("Característica de escritura BLE no disponible.")
        rxQueue.clear()
        for (offset in bytes.indices step 20) {
            val end = minOf(offset + 20, bytes.size)
            val slice = bytes.copyOfRange(offset, end)
            @Suppress("DEPRECATION")
            ch.value = slice
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
            delay(25)
        }
    }

    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        withContext(Dispatchers.IO) {
            val deadline = System.currentTimeMillis() + timeoutMs
            val out = mutableListOf<Byte>()
            while (System.currentTimeMillis() < deadline && out.size < maxBytes) {
                val b = rxQueue.poll()
                if (b != null) {
                    out.add(b)
                    if (b == 0x0A.toByte() || b == 0x03.toByte()) {
                        delay(40)
                        while (rxQueue.isNotEmpty() && out.size < maxBytes) {
                            rxQueue.poll()?.let { out.add(it) }
                        }
                        break
                    }
                } else {
                    delay(20)
                }
            }
            out.toByteArray()
        }

    @SuppressLint("MissingPermission")
    override suspend fun close() = withContext(Dispatchers.IO) {
        connected = false
        runCatching { gatt?.close() }
        gatt = null
        writeChar = null
    }
}
