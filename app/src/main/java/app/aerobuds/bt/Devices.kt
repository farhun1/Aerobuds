package app.aerobuds.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import app.aerobuds.headset.Support

data class AudioDevice(val address: String, val name: String, val connected: Boolean, val battery: Int?, val uuids: Set<String> = emptySet()) {
    val support: Support = Support.of(name, uuids)
}

enum class Bluetooth { ON, OFF, MISSING }

/** What any brand exposes through Android itself. Needs BLUETOOTH_CONNECT. */
@SuppressLint("MissingPermission")
object Devices {
    /** A change in any of these can change the list. All are protected: only the system can send them. */
    val CHANGES = listOf(
        BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
        BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_UUID,
    )

    fun bluetooth(context: Context): Bluetooth {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return Bluetooth.MISSING
        return if (adapter.isEnabled) Bluetooth.ON else Bluetooth.OFF
    }

    fun device(context: Context, address: String): BluetoothDevice? =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)

    fun bondedAudio(context: Context): List<AudioDevice> =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            .filter { it.bluetoothClass?.majorDeviceClass.let { c -> c == null || c == BluetoothClass.Device.Major.AUDIO_VIDEO || c == BluetoothClass.Device.Major.UNCATEGORIZED } }
            .map { AudioDevice(it.address, it.name ?: it.address, hidden(it, "isConnected") == true, (hidden(it, "getBatteryLevel") as? Int)?.takeIf { b -> b in 0..100 }, it.uuids.orEmpty().map { u -> u.uuid.toString().lowercase() }.toSet()) }
            .sortedWith(compareByDescending<AudioDevice> { it.connected }.thenBy { it.name })

    // Not in the public SDK; when the platform blocks them the value is simply unknown.
    private fun hidden(d: BluetoothDevice, method: String): Any? =
        runCatching { BluetoothDevice::class.java.getMethod(method).invoke(d) }.getOrNull()
}
