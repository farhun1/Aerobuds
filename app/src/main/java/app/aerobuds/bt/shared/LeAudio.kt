// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build

/**
 * Whether the phone has earbuds connected over LE Audio; some then answer on another channel. Android hands out the profile
 * some time after it is asked for, so that happens at the start.
 */
@SuppressLint("MissingPermission")
internal class LeAudio(private val context: Context, private val adapter: BluetoothAdapter?) {
    @Volatile private var profile: BluetoothProfile? = null
    @Volatile private var asked = false

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(number: Int, proxy: BluetoothProfile) {
            profile = proxy
        }

        // Android may not give it back by itself, so the next question asks for it again.
        override fun onServiceDisconnected(number: Int) {
            profile?.let { adapter?.closeProfileProxy(number, it) }
            profile = null
            asked = false
        }
    }

    init {
        ask()
    }

    /** False when the phone has no LE Audio. */
    private fun ask(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        if (!asked) asked = adapter?.getProfileProxy(context, listener, BluetoothProfile.LE_AUDIO) == true
        return asked
    }

    /** Null while it is not known yet. */
    fun connected(address: String): Boolean? {
        if (!ask()) return false
        return profile?.connectedDevices?.any { it.address == address }
    }
}
