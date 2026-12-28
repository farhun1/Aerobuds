// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import android.text.format.DateFormat
import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.ControlLink
import io.github.omegadestroyer.pairfree.brands.GattChannel
import io.github.omegadestroyer.pairfree.brands.GattSpec
import io.github.omegadestroyer.pairfree.brands.LeTarget
import io.github.omegadestroyer.pairfree.brands.LocalTime
import io.github.omegadestroyer.pairfree.brands.PlatformInfo
import io.github.omegadestroyer.pairfree.brands.PropertyGattChannel
import io.github.omegadestroyer.pairfree.brands.QcyFound
import io.github.omegadestroyer.pairfree.brands.TozoSighting
import io.github.omegadestroyer.pairfree.brands.Transport
import io.github.omegadestroyer.pairfree.protocol.jbl.JblModel
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

/**
 * Android's Bluetooth, as the brands taken from PairFree reach it. Keep one for as long as the app runs: it remembers what
 * scans found. Needs BLUETOOTH_CONNECT; without it the calls throw a SecurityException, which [notPermitted] recognizes.
 */
@SuppressLint("MissingPermission")
class AndroidTransport(context: Context) : Transport {
    private class Target(val device: BluetoothDevice, override val addressTypeName: String? = null) : LeTarget {
        override val address: String get() = device.address
    }

    private val context = context.applicationContext
    private val adapter: BluetoothAdapter? = this.context.getSystemService(BluetoothManager::class.java)?.adapter
    private val leAudio = LeAudio(this.context, adapter)
    private val found = LeAddressCache()

    override val isOn: Boolean get() = adapter?.isEnabled == true
    override val hasLe: Boolean get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    /** Before Android 12 a scan needs the location permission, which this app never asks for. */
    override val mayScan: Boolean
        get() = Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

    /** AirPods are the app's own work, see [app.aerobuds.bt.socket]. */
    override val opensAppleChannel: Boolean get() = false
    override fun appleChannel(address: String, log: (String) -> Unit): ControlLink = throw IOException("not opened here")

    override fun notPermitted(failure: Throwable): Boolean = failure is SecurityException
    override fun hiddenBySystem(failure: Throwable): Boolean = false

    override fun deviceFacts(address: String): List<Pair<String, String>> = runCatching {
        val device = remote(address)
        val type = when (device.type) {
            BluetoothDevice.DEVICE_TYPE_CLASSIC -> "classic"
            BluetoothDevice.DEVICE_TYPE_LE -> "LE only"
            BluetoothDevice.DEVICE_TYPE_DUAL -> "classic and LE"
            else -> "unknown"
        }
        listOf(
            "Device" to "$type, ${if (bonded(device)) "paired" else "not paired"}",
            "Its services" to (serviceUuids(address)?.joinToString() ?: "none known"),
        )
    }.getOrElse { listOf("Device" to "unknown") }

    override fun isLeOnly(address: String): Boolean = remote(address).type == BluetoothDevice.DEVICE_TYPE_LE

    override fun serviceUuids(address: String): List<String>? = remote(address).uuids?.map { it.uuid.toString().lowercase() }

    override fun leAudioConnected(address: String): Boolean? = leAudio.connected(address)

    override fun hostName(): String? = adapter?.name

    override fun localTime(): LocalTime = LocalDateTime.now().let {
        LocalTime(it.year, it.monthValue, it.dayOfMonth, it.dayOfWeek.value % 7, it.hour, it.minute, it.second, DateFormat.is24HourFormat(context))
    }

    override fun at(address: String): LeTarget = Target(remote(address))

    override fun serial(address: String, uuid: String, log: (String) -> Unit): ControlLink = SppLink(remote(address), uuid, log)

    override fun gatt(target: LeTarget, spec: GattSpec, log: (String) -> Unit): GattChannel = GattLink(context, deviceOf(target), spec, log)

    override fun envelopeGatt(target: LeTarget, service: String, log: (String) -> Unit): ControlLink =
        EnvelopeGattLink(context, deviceOf(target), UUID.fromString(service), emptyMap(), log)

    override fun propertyGatt(target: LeTarget, aliases: Map<Int, String>, log: (String) -> Unit): PropertyGattChannel =
        EnvelopeGattLink(context, deviceOf(target), null, aliases.entries.associate { UUID.fromString(it.value) to it.key }, log)

    override fun rememberedLe(brand: Brand, address: String, model: String?): LeTarget? {
        if (!bonded(remote(address))) forgetLe(brand, address, model)
        return found.get(brand, address, model, SystemClock.elapsedRealtime())
    }

    override fun rememberLe(brand: Brand, address: String, model: String?, target: LeTarget) =
        found.put(brand, address, model, target, SystemClock.elapsedRealtime())

    override fun forgetLe(brand: Brand, address: String, model: String?) = found.remove(brand, address)

    override suspend fun findJbl(model: JblModel, address: String, log: (String) -> Unit): LeTarget? = finder(log)?.jbl(model, address)?.let(::scanned)

    override suspend fun findQcy(company: Int, address: String, log: (String) -> Unit): QcyFound? =
        finder(log)?.qcy(company, address)?.let { (device, advert) -> QcyFound(scanned(device), advert) }

    override suspend fun findSennheiser(names: List<String>, address: String, log: (String) -> Unit): LeTarget? =
        finder(log)?.named(names, address, SENNHEISER)?.let(::scanned)

    override suspend fun findNamedLe(names: List<String>, address: String, log: (String) -> Unit): LeTarget? = finder(log)?.named(names, address)?.let(::scanned)

    override suspend fun findTozoAdvert(address: String, log: (String) -> Unit): TozoSighting? =
        finder(log)?.tozo(address)?.let { (mark, device) -> TozoSighting(mark, scanned(device)) }

    override suspend fun findTozoCase(id: String, log: (String) -> Unit): LeTarget? = finder(log)?.tozoCase(id)?.let(::scanned)

    override suspend fun findBoatCase(address: String, log: (String) -> Unit): LeTarget? = finder(log)?.boatCase(address)?.let(::scanned)

    private fun finder(log: (String) -> Unit) = adapter?.takeIf { mayScan }?.let { AdvertFinder(it, log) }

    private fun remote(address: String): BluetoothDevice = (adapter ?: throw IOException("no Bluetooth")).getRemoteDevice(address)

    private fun deviceOf(target: LeTarget): BluetoothDevice = (target as? Target)?.device ?: remote(target.address)

    private fun bonded(device: BluetoothDevice) = device.bondState == BluetoothDevice.BOND_BONDED

    private fun scanned(device: BluetoothDevice): Target {
        if (Build.VERSION.SDK_INT < 35) return Target(device, "unknown")
        return Target(device, when (device.addressType) {
            BluetoothDevice.ADDRESS_TYPE_PUBLIC -> "public"
            BluetoothDevice.ADDRESS_TYPE_RANDOM -> "random"
            BluetoothDevice.ADDRESS_TYPE_ANONYMOUS -> "anonymous"
            else -> "unknown"
        })
    }

    private companion object {
        /** What Sennheiser's own app scans for. */
        val SENNHEISER: List<ParcelUuid> = listOf(
            "0000fdce-0000-1000-8000-00805f9b34fb", "0000fcfe-0000-1000-8000-00805f9b34fb", "63331337-23c1-11e5-b696-feff819cdc9f",
        ).map(ParcelUuid::fromString)
    }
}

/** This phone, as the brands are told about it. */
fun platformInfo(): PlatformInfo {
    val android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}"
    return PlatformInfo(
        os = "$android)",
        osAndDevice = "$android, ${Build.MANUFACTURER}, build ${Build.ID})",
        madeBySamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true),
        androidSdk = Build.VERSION.SDK_INT,
        hostLabel = "Phone",
        host = "${Build.MANUFACTURER} ${Build.MODEL}, $android), build ${Build.ID}",
    )
}
