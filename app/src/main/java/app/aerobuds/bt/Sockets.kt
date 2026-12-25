package app.aerobuds.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import app.aerobuds.headset.Channel
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.util.UUID

/** A socket to [channel], not connected yet. */
@SuppressLint("MissingPermission")
fun BluetoothDevice.socket(channel: Channel): BluetoothSocket = when (channel) {
    is Channel.Rfcomm -> createRfcommSocketToServiceRecord(UUID.fromString(channel.uuid))
    is Channel.L2cap -> l2capSocket(this, channel.number)
}

/**
 * A classic L2CAP socket, which AirPods need. Android can open one but has no public call for it, so this uses a hidden
 * one. It is the only place in the app that gets around Android's hidden-API block, and it runs only for AirPods.
 *
 * "Insecure" means that the socket itself does not ask for pairing: the AirPods are paired and their link is encrypted already.
 */
@SuppressLint("MissingPermission")
private fun l2capSocket(device: BluetoothDevice, channel: Int): BluetoothSocket {
    val name = "createInsecureL2capSocket"
    val socket = try {
        if (Build.VERSION.SDK_INT >= 28) HiddenApiBypass.invoke(BluetoothDevice::class.java, device, name, channel)
        else BluetoothDevice::class.java.getMethod(name, Int::class.javaPrimitiveType).invoke(device, channel)
    } catch (e: InvocationTargetException) {
        throw IOException("This phone could not open a channel to AirPods", e.cause)
    } catch (e: ReflectiveOperationException) {
        throw IOException("This Android version has no way to reach AirPods", e)
    }
    return socket as BluetoothSocket
}
