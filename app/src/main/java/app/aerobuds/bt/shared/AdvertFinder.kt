// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.ParcelUuid
import android.os.SystemClock
import io.github.omegadestroyer.pairfree.protocol.boat.BoatCaseAdvert
import io.github.omegadestroyer.pairfree.protocol.jbl.JblAdvert
import io.github.omegadestroyer.pairfree.protocol.jbl.JblModel
import io.github.omegadestroyer.pairfree.protocol.jbl.JblScan
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyAdvert
import io.github.omegadestroyer.pairfree.protocol.tozo.TozoAdvert
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the Bluetooth LE side of paired earbuds by what they advertise, for the ones that do not answer on their paired address.
 * Every scan ends at the first certain match or after its time, and nothing of what it heard is kept. Needs BLUETOOTH_SCAN.
 */
@SuppressLint("MissingPermission")
internal class AdvertFinder(private val adapter: BluetoothAdapter, private val log: (String) -> Unit) {
    /** Some phones find nothing with a filter, so a silent scan is done again without one. */
    suspend fun jbl(model: JblModel, address: String): BluetoothDevice? {
        val match = JblScan(model, address, adapter.name)
        fun offer(result: ScanResult): BluetoothDevice? {
            val record = result.scanRecord ?: return null
            val data = record.getManufacturerSpecificData(JblAdvert.COMPANY) ?: record.getServiceData(HARMAN) ?: return null
            return result.device.takeIf { synchronized(match) { match.offer(data, it.address) } }
        }
        val filters = listOf(maker(JblAdvert.COMPANY), ScanFilter.Builder().setServiceData(HARMAN, ByteArray(0), ByteArray(0)).build())
        return scan(4_000, filters, ::offer)
            ?: scan(6_000, if (synchronized(match) { match.seen } == 0) emptyList() else filters, ::offer)
    }

    suspend fun qcy(company: Int, address: String): Pair<BluetoothDevice, QcyAdvert>? {
        val match = QcyMatch<BluetoothDevice>(address)
        return scan(20_000, listOf(maker(company))) { result ->
            result.scanRecord?.getManufacturerSpecificData(company)?.let { match.offer(it, result.device) }
        } ?: match.closed()
    }

    /** [services]: any one of these is in the adverts, or empty when that is not known. */
    suspend fun named(names: List<String>, address: String, services: List<ParcelUuid> = emptyList()): BluetoothDevice? {
        val match = NameMatch<BluetoothDevice>(names, address)
        return scan(10_000, services.map { ScanFilter.Builder().setServiceUuid(it).build() }) { result ->
            match.offer(result.device.address, result.scanRecord?.deviceName, result.device)
        } ?: match.only()
    }

    /** The product's mark and the device that advertised it. */
    suspend fun tozo(address: String): Pair<String, BluetoothDevice>? = scan(8_000) { result ->
        result.scanRecord?.bytes?.let(TozoAdvert::parse)?.takeIf { it.address.equals(address, ignoreCase = true) }?.let { it.mark to result.device }
    }

    suspend fun tozoCase(id: String): BluetoothDevice? {
        val match = TozoCaseMatch<BluetoothDevice>(id)
        return scan(8_000) { result ->
            result.scanRecord?.bytes?.let { match.offer(it, result.device.address, result.rssi, result.device, SystemClock.elapsedRealtime()) }
        } ?: match.loudest()
    }

    suspend fun boatCase(address: String): BluetoothDevice? = scan(10_000) { result ->
        val data = result.scanRecord?.getManufacturerSpecificData(BoatCaseAdvert.COMPANY)
        result.device.takeIf { data != null && BoatCaseAdvert.earbuds(BoatCaseAdvert.COMPANY, data).equals(address, ignoreCase = true) }
    }

    private fun maker(company: Int) = ScanFilter.Builder().setManufacturerData(company, ByteArray(0), ByteArray(0)).build()

    /** The first thing [match] returns, or null when there is none within [limitMs]. */
    private suspend fun <T : Any> scan(limitMs: Long, filters: List<ScanFilter> = emptyList(), match: (ScanResult) -> T?): T? = withContext(Dispatchers.IO) {
        val scanner = adapter.bluetoothLeScanner ?: return@withContext null
        val found = CompletableDeferred<T?>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                match(result)?.let(found::complete)
            }

            override fun onScanFailed(errorCode: Int) {
                log("scan failed: $errorCode")
                found.complete(null)
            }
        }
        try {
            scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        } catch (_: IllegalStateException) {
            return@withContext null // Bluetooth has just been switched off.
        }
        try {
            withTimeoutOrNull(limitMs) { found.await() }.also { log(if (it == null) "scan found nothing" else "scan found the earbuds") }
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
    }

    private companion object {
        /** Some Harman devices advertise under this service instead of the maker's number. */
        val HARMAN: ParcelUuid = ParcelUuid.fromString("0000fddf-0000-1000-8000-00805f9b34fb")
    }
}
