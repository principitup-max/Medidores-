package ec.gob.cnel.medidores.transport

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProlificSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class DetectedUsbAdapter(
    val device: UsbDevice,
    val deviceName: String,
    val vendorIdHex: String,
    val productIdHex: String,
    val chipsetLabel: String,
    val manufacturerName: String,
    val productName: String,
    val serialNumber: String?,
    val deviceClassLabel: String,
    val interfacesSummary: String,
    val driverName: String,
    val portCount: Int,
    val hasPermission: Boolean,
    val driver: UsbSerialDriver?,
)

object UsbChipsetRegistry {
    const val ACTION_USB_PERMISSION = "ec.gob.cnel.medidores.USB_PERMISSION"

    private val knownVendors = mapOf(
        0x1A86 to "CH34x (WCH)",
        0x0403 to "FTDI",
        0x10C4 to "CP21xx (Silicon Labs)",
        0x067B to "PL2303 (Prolific)",
        0x1659 to "Prolific (alt 1659)",
    )

    private fun buildExtendedProber(): UsbSerialProber {
        // getDefaultProbeTable() devuelve una tabla nueva y mutable: se agregan los VID/PID extra.
        val table = UsbSerialProber.getDefaultProbeTable()
        table.addProduct(0x1A86, 0x7523, Ch34xSerialDriver::class.java)
        table.addProduct(0x1A86, 0x5523, Ch34xSerialDriver::class.java)
        table.addProduct(0x1A86, 0x55D3, Ch34xSerialDriver::class.java)
        table.addProduct(0x0403, 0x6001, FtdiSerialDriver::class.java)
        table.addProduct(0x0403, 0x6015, FtdiSerialDriver::class.java)
        table.addProduct(0x10C4, 0xEA60, Cp21xxSerialDriver::class.java)
        table.addProduct(0x10C4, 0xEA70, Cp21xxSerialDriver::class.java)
        table.addProduct(0x067B, 0x2303, ProlificSerialDriver::class.java)
        table.addProduct(0x067B, 0x23A3, ProlificSerialDriver::class.java)
        return UsbSerialProber(table)
    }

    /**
     * Lista TODOS los dispositivos USB conectados por OTG para que ninguna antena quede oculta,
     * mostrando su VID/PID exacto y si cuenta con driver serial y permiso.
     */
    fun scanAdapters(context: Context): List<DetectedUsbAdapter> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val prober = buildExtendedProber()
        val drivers = prober.findAllDrivers(usbManager)
        val driverByDeviceId = drivers.associateBy { it.device.deviceId }

        return usbManager.deviceList.values.map { device ->
            val driver = driverByDeviceId[device.deviceId] ?: prober.probeDevice(device)
                ?: runCatching { CdcAcmSerialDriver(device) }.getOrNull()
            val vidHex = "%04x".format(device.vendorId)
            val pidHex = "%04x".format(device.productId)
            val chipset = knownVendors[device.vendorId]
                ?: (driver?.javaClass?.simpleName ?: "Dispositivo USB")
            val permitted = usbManager.hasPermission(device)
            val interfaceSummary = (0 until device.interfaceCount).map { index ->
                val usbInterface = device.getInterface(index)
                "Interfaz ${usbInterface.id}: clase ${usbInterface.interfaceClass}, subclase ${usbInterface.interfaceSubclass}, protocolo ${usbInterface.interfaceProtocol}"
            }.joinToString(" · ").ifBlank { "Sin interfaces USB declaradas" }
            DetectedUsbAdapter(
                device = device,
                deviceName = device.productName ?: device.deviceName,
                vendorIdHex = vidHex,
                productIdHex = pidHex,
                chipsetLabel = chipset,
                manufacturerName = device.manufacturerName ?: "No informado por USB",
                productName = device.productName ?: "No informado por USB",
                serialNumber = if (permitted) runCatching { device.serialNumber }.getOrNull() else null,
                deviceClassLabel = "Clase ${device.deviceClass} · subclase ${device.deviceSubclass} · protocolo ${device.deviceProtocol}",
                interfacesSummary = interfaceSummary,
                driverName = driver?.javaClass?.simpleName ?: "Sin controlador serial compatible",
                portCount = driver?.ports?.size ?: 0,
                hasPermission = permitted,
                driver = driver,
            )
        }
    }

    fun requestUsbPermission(context: Context, device: UsbDevice) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val intent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }
}

/**
 * Implementación Transport sobre usb-serial-for-android.
 * Toda E/S corre en Dispatchers.IO.
 */
class UsbSerialTransport(
    private val context: Context,
    private val driver: UsbSerialDriver,
    private val portIndex: Int = 0,
    private val onFrame: ((direction: String, bytes: ByteArray) -> Unit)? = null,
) : Transport {

    private var port: UsbSerialPort? = null

    override val isOpen: Boolean
        get() = port?.isOpen == true

    override suspend fun open(config: SerialConfig) = withContext(Dispatchers.IO) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val connection = usbManager.openDevice(driver.device)
            ?: throw IOException("No hay permiso USB o no se pudo abrir el dispositivo.")

        val serialPort = driver.ports.getOrNull(portIndex)
            ?: throw IOException("El adaptador no expone el puerto índice $portIndex.")

        serialPort.open(connection)
        serialPort.setParameters(
            config.baudRate,
            config.dataBits,
            config.stopBits,
            config.parity,
        )
        serialPort.dtr = config.dtr
        serialPort.rts = config.rts
        port = serialPort
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val activePort = port ?: throw IOException("Puerto USB-serial cerrado.")
        activePort.write(bytes, 3000)
        onFrame?.invoke("TX", bytes.copyOf())
        Unit
    }

    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        withContext(Dispatchers.IO) {
            val activePort = port ?: throw IOException("Puerto USB-serial cerrado.")
            val buffer = ByteArray(maxBytes)
            val count = activePort.read(buffer, timeoutMs.toInt())
            if (count <= 0) ByteArray(0) else buffer.copyOf(count).also { onFrame?.invoke("RX", it.copyOf()) }
        }

    override suspend fun close() {
    withContext(Dispatchers.IO) {
        try {
            port?.close()
        } finally {
            port = null
        }
    }
}
}
