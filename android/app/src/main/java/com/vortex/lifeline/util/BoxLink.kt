package com.vortex.lifeline.util

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.vortex.lifeline.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/** Same codes as eventCode() in firmware/main_box_receiver. */
enum class BoxEvent(val button: Int, @StringRes val labelRes: Int) {
    VENTILATOR(1, R.string.event_VENTILATOR),
    DIALYSIS(2, R.string.event_DIALYSIS),
    OXYGEN(3, R.string.event_OXYGEN),
    WHEELCHAIR(4, R.string.event_WHEELCHAIR),
    CANCEL(5, R.string.event_CANCEL),
    EVACUATE(6, R.string.event_EVACUATE),
}

data class BoxResult(val ok: Boolean, val message: String)

enum class BoxState { NO_BLUETOOTH, NEED_PERMISSION, BLUETOOTH_OFF, NOT_PAIRED, PAIRED }

data class BoxStatus(val state: BoxState, val name: String = "", val address: String = "")

/**
 * Talks to the LifeLine main box over Bluetooth Classic (SPP), acting like the remote button.
 *
 * Packet to the box: [0xA5][button][seq][0xA5 xor button xor seq]
 * ACK from the box:  [0x5A][seq][button]
 *
 * The box uploads to the backend itself (Wi-Fi), so an alert sent here reaches responders even
 * when this phone has no cellular signal or internet. The box must be paired once in Android's
 * Bluetooth settings, and its firmware must allow this phone's Bluetooth address.
 */
class BoxLink(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("box", Context.MODE_PRIVATE)

    companion object {
        const val BOX_NAME = "VortexBox" // BOX_BT_NAME in main_box_receiver.ino
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val MAGIC = 0xA5
        private const val ACK = 0x5A
        private const val ATTEMPTS = 5
    }

    fun hasPermission() = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun adapter(): BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter

    /** The paired box, or null when Bluetooth is off, permission is missing, or it was never paired. */
    @SuppressLint("MissingPermission") // guarded by hasPermission()
    fun pairedBox(): BluetoothDevice? {
        val a = adapter() ?: return null
        if (!hasPermission() || !a.isEnabled) return null
        val bonded = a.bondedDevices ?: return null
        val saved = prefs.getString("addr", null)
        val box = bonded.firstOrNull { it.address == saved } ?: bonded.firstOrNull { it.name == BOX_NAME }
        box?.let { prefs.edit().putString("addr", it.address).apply() }
        return box
    }

    /** Pairing state for the UI (the UI turns it into text, so it can be translated). */
    @SuppressLint("MissingPermission")
    fun status(): BoxStatus {
        val a = adapter() ?: return BoxStatus(BoxState.NO_BLUETOOTH)
        if (!hasPermission()) return BoxStatus(BoxState.NEED_PERMISSION)
        if (!a.isEnabled) return BoxStatus(BoxState.BLUETOOTH_OFF)
        val box = pairedBox() ?: return BoxStatus(BoxState.NOT_PAIRED)
        return BoxStatus(BoxState.PAIRED, box.name ?: BOX_NAME, box.address)
    }

    // The phone uses 128..255 so its sequence numbers rarely clash with the remote's. The box
    // ignores a packet whose seq and button equal the previous one, to absorb retries.
    private fun nextSeq(): Int {
        val n = prefs.getInt("count", 0)
        prefs.edit().putInt("count", n + 1).apply()
        return 128 + n % 128
    }

    @SuppressLint("MissingPermission")
    suspend fun send(event: BoxEvent): BoxResult = withContext(Dispatchers.IO) {
        val a = adapter() ?: return@withContext BoxResult(false, ctx.tr(R.string.box_no_bt))
        if (!hasPermission()) return@withContext BoxResult(false, ctx.tr(R.string.box_need_permission))
        if (!a.isEnabled) return@withContext BoxResult(false, ctx.tr(R.string.box_bt_off))
        val box = pairedBox()
            ?: return@withContext BoxResult(false, ctx.tr(R.string.box_not_paired, BOX_NAME))

        val seq = nextSeq()
        val packet = byteArrayOf(
            MAGIC.toByte(), event.button.toByte(), seq.toByte(), (MAGIC xor event.button xor seq).toByte(),
        )
        var failure = ctx.tr(R.string.box_fail_nobox)
        for (attempt in 1..ATTEMPTS) {
            var socket: BluetoothSocket? = null
            try {
                socket = box.createRfcommSocketToServiceRecord(SPP)
                socket.connect()
                socket.outputStream.write(packet)
                socket.outputStream.flush()
                if (waitForAck(socket, seq, event.button)) {
                    return@withContext BoxResult(true, ctx.tr(R.string.box_sent, ctx.tr(event.labelRes)))
                }
                failure = ctx.tr(R.string.box_fail_unconfirmed)
            } catch (e: IOException) {
                failure = ctx.tr(R.string.box_fail_unreachable)
            } finally {
                runCatching { socket?.close() }
            }
            // The box drops Bluetooth for a few seconds while it uploads, so wait and retry.
            if (attempt < ATTEMPTS) delay(2_500)
        }
        BoxResult(false, failure)
    }

    private suspend fun waitForAck(socket: BluetoothSocket, seq: Int, button: Int): Boolean {
        val input = socket.inputStream
        val deadline = SystemClock.elapsedRealtime() + 3_000
        val buf = IntArray(3)
        var n = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            if (input.available() == 0) { delay(50); continue }
            val b = input.read()
            if (n == 0 && b != ACK) continue // resync on the ACK marker
            buf[n++] = b
            if (n == 3) return buf[1] == seq && buf[2] == button
        }
        return false
    }
}
