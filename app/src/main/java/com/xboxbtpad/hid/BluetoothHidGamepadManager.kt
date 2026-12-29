package com.xboxbtpad.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors

/**
 * Manages the Android [BluetoothHidDevice] profile with a Composite 3-in-1 HID descriptor:
 *  - Report ID 1: Xbox-layout Gamepad
 *  - Report ID 2: Relative Mouse + Scroll Wheel
 *  - Report ID 3: Standard 6-Key Rollover Keyboard
 *
 * No companion software is needed on the host PC.
 */
@SuppressLint("MissingPermission")
class BluetoothHidGamepadManager(
    private val context: Context,
    private val listener: Listener
) {
    enum class ConnectionState {
        DISCONNECTED,
        REGISTERING,
        READY,
        CONNECTING,
        CONNECTED
    }

    interface Listener {
        fun onStateChanged(state: ConnectionState, device: BluetoothDevice?)
        fun onError(message: String)
    }

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    val adapter: BluetoothAdapter? = bluetoothManager.adapter

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hidExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var connectedHost: BluetoothDevice? = null

    @Volatile
    private var isAppRegistered: Boolean = false

    @Volatile
    private var currentState: ConnectionState = ConnectionState.DISCONNECTED

    private var lastSentGamepadReport: ByteArray = GamepadState.NEUTRAL.toHidReport()
    private var lastSentMouseReport: ByteArray = ByteArray(HidGamepadDescriptor.MOUSE_REPORT_SIZE)
    private var lastSentKeyboardReport: ByteArray = ByteArray(HidGamepadDescriptor.KEYBOARD_REPORT_SIZE)

    private var lastButtonsAndHat: Long = 0L
    private var lastSendTimeMs: Long = 0L
    private var pendingFlushRunnable: Runnable? = null

    private val sdpSettings = BluetoothHidDeviceAppSdpSettings(
        "Xbox BT Pad",
        "Android Bluetooth HID Gamepad, Mouse & Keyboard",
        "XboxBTPad",
        BluetoothHidDevice.SUBCLASS1_COMBO,
        HidGamepadDescriptor.DESCRIPTOR
    )

    private val outQos = BluetoothHidDeviceAppQosSettings(
        BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
        800,
        9,
        0,
        11250,
        BluetoothHidDeviceAppQosSettings.MAX
    )

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            Log.d(TAG, "onAppStatusChanged: registered=$registered, plugged=${pluggedDevice?.address}")
            isAppRegistered = registered
            if (registered) {
                if (pluggedDevice != null && hidDevice?.getConnectionState(pluggedDevice) == BluetoothProfile.STATE_CONNECTED) {
                    connectedHost = pluggedDevice
                    updateState(ConnectionState.CONNECTED, pluggedDevice)
                } else {
                    updateState(ConnectionState.READY, null)
                }
            } else {
                connectedHost = null
                updateState(ConnectionState.DISCONNECTED, null)
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            Log.d(TAG, "onConnectionStateChanged: device=${device?.address}, state=$state")
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedHost = device
                    updateState(ConnectionState.CONNECTED, device)
                    releaseAll()
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    updateState(ConnectionState.CONNECTING, device)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connectedHost?.address == device?.address) {
                        connectedHost = null
                    }
                    updateState(
                        if (isAppRegistered) ConnectionState.READY else ConnectionState.DISCONNECTED,
                        null
                    )
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    updateState(ConnectionState.CONNECTING, device)
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            val hid = hidDevice ?: return
            if (device == null) return
            if (type != BluetoothHidDevice.REPORT_TYPE_INPUT) {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_PARAM)
                return
            }
            when (id.toInt()) {
                HidGamepadDescriptor.REPORT_ID_GAMEPAD ->
                    hid.replyReport(device, type, id, lastSentGamepadReport)
                HidGamepadDescriptor.REPORT_ID_MOUSE ->
                    hid.replyReport(device, type, id, lastSentMouseReport)
                HidGamepadDescriptor.REPORT_ID_KEYBOARD ->
                    hid.replyReport(device, type, id, lastSentKeyboardReport)
                else ->
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
            }
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            val hid = hidDevice ?: return
            if (device != null) {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val hid = proxy as BluetoothHidDevice
            hidDevice = hid
            val ok = hid.registerApp(sdpSettings, null, outQos, hidExecutor, hidCallback)
            if (!ok) {
                notifyError("Nie udało się zarejestrować profilu Bluetooth HID na tym urządzeniu.")
                updateState(ConnectionState.DISCONNECTED, null)
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hidDevice = null
            connectedHost = null
            isAppRegistered = false
            updateState(ConnectionState.DISCONNECTED, null)
        }
    }

    fun start() {
        val bt = adapter
        if (bt == null) {
            notifyError("To urządzenie nie obsługuje Bluetooth.")
            return
        }
        if (!bt.isEnabled) {
            notifyError("Włącz Bluetooth w ustawieniach telefonu.")
            return
        }
        if (hidDevice != null && isAppRegistered) {
            return
        }
        updateState(ConnectionState.REGISTERING, null)
        val ok = bt.getProfileProxy(context.applicationContext, profileListener, BluetoothProfile.HID_DEVICE)
        if (!ok) {
            notifyError("System Android nie udostępnił profilu Bluetooth HID.")
            updateState(ConnectionState.DISCONNECTED, null)
        }
    }

    fun stop() {
        cancelPendingFlush()
        releaseAll()
        val hid = hidDevice
        if (hid != null) {
            try {
                connectedHost?.let { hid.disconnect(it) }
                if (isAppRegistered) {
                    hid.unregisterApp()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error during HID stop", e)
            }
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        }
        hidDevice = null
        connectedHost = null
        isAppRegistered = false
        updateState(ConnectionState.DISCONNECTED, null)
    }

    fun connect(device: BluetoothDevice) {
        val hid = hidDevice
        if (hid == null || !isAppRegistered) {
            notifyError("Profil Bluetooth HID nie jest jeszcze gotowy.")
            return
        }
        updateState(ConnectionState.CONNECTING, device)
        hidExecutor.execute {
            try {
                connectedHost?.let { existing ->
                    if (existing.address != device.address) {
                        hid.disconnect(existing)
                    }
                }
                val started = hid.connect(device)
                if (!started) {
                    notifyError("Nie udało się nawiązać połączenia z ${device.name ?: device.address}. Upewnij się, że Bluetooth na PC jest włączony.")
                    updateState(ConnectionState.READY, null)
                }
            } catch (e: Exception) {
                notifyError("Błąd połączenia: ${e.message}")
                updateState(ConnectionState.READY, null)
            }
        }
    }

    fun disconnect() {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        releaseAll()
        hidExecutor.execute {
            try {
                hid.disconnect(host)
            } catch (e: Exception) {
                Log.w(TAG, "Disconnect error", e)
            }
        }
    }

    fun getPairedDevices(): List<BluetoothDevice> {
        val bt = adapter ?: return emptyList()
        return bt.bondedDevices
            ?.sortedBy { it.name ?: it.address }
            ?: emptyList()
    }

    fun isConnected(): Boolean = currentState == ConnectionState.CONNECTED && connectedHost != null

    fun releaseAll() {
        sendState(GamepadState.NEUTRAL, force = true)
        sendMouseReport(0, 0, 0, 0)
        sendKeyboardReport(0, 0)
    }

    /**
     * Sends Gamepad HID report (Report ID 1).
     */
    fun sendState(state: GamepadState, force: Boolean = false) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return

        val report = state.toHidReport()
        if (!force && report.contentEquals(lastSentGamepadReport)) {
            return
        }

        val buttonsAndHat = (state.buttonsMask.toLong() shl 8) or (state.dpadHat.toLong() and 0xFFL)
        val digitalChanged = buttonsAndHat != lastButtonsAndHat
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastSendTimeMs

        if (force || digitalChanged || elapsed >= MIN_ANALOG_INTERVAL_MS) {
            cancelPendingFlush()
            dispatchGamepadReport(hid, host, report, buttonsAndHat, now)
        } else {
            cancelPendingFlush()
            val delay = MIN_ANALOG_INTERVAL_MS - elapsed
            val runnable = Runnable {
                val currentHid = hidDevice ?: return@Runnable
                val currentHost = connectedHost ?: return@Runnable
                dispatchGamepadReport(
                    currentHid,
                    currentHost,
                    report,
                    buttonsAndHat,
                    SystemClock.elapsedRealtime()
                )
            }
            pendingFlushRunnable = runnable
            mainHandler.postDelayed(runnable, delay)
        }
    }

    /**
     * Sends Relative Mouse HID report (Report ID 2).
     * @param buttons bit 0 = Left, bit 1 = Right, bit 2 = Middle
     */
    fun sendMouseReport(buttons: Int, dx: Int, dy: Int, wheel: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        val report = byteArrayOf(
            (buttons and 0x07).toByte(),
            dx.coerceIn(-127, 127).toByte(),
            dy.coerceIn(-127, 127).toByte(),
            wheel.coerceIn(-127, 127).toByte()
        )
        lastSentMouseReport = report
        hidExecutor.execute {
            try {
                hid.sendReport(host, HidGamepadDescriptor.REPORT_ID_MOUSE, report)
            } catch (e: Exception) {
                Log.w(TAG, "sendMouseReport failed", e)
            }
        }
    }

    /**
     * Sends a single-click tap for the given mouse button bit (1=Left, 2=Right, 4=Middle).
     */
    fun sendMouseClick(buttonBit: Int) {
        sendMouseReport(buttonBit, 0, 0, 0)
        mainHandler.postDelayed({
            sendMouseReport(0, 0, 0, 0)
        }, 30L)
    }

    /**
     * Sends Keyboard HID report (Report ID 3).
     */
    fun sendKeyboardReport(modifiers: Int, keycode: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        val report = byteArrayOf(
            (modifiers and 0xFF).toByte(),
            0x00,
            (keycode and 0xFF).toByte(),
            0x00,
            0x00,
            0x00,
            0x00,
            0x00
        )
        lastSentKeyboardReport = report
        hidExecutor.execute {
            try {
                hid.sendReport(host, HidGamepadDescriptor.REPORT_ID_KEYBOARD, report)
            } catch (e: Exception) {
                Log.w(TAG, "sendKeyboardReport failed", e)
            }
        }
    }

    /**
     * Presses and releases a single key combination cleanly on the HID worker queue.
     */
    fun sendKeyTap(modifiers: Int, keycode: Int) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        val downReport = byteArrayOf(
            (modifiers and 0xFF).toByte(),
            0x00,
            (keycode and 0xFF).toByte(),
            0x00, 0x00, 0x00, 0x00, 0x00
        )
        val upReport = ByteArray(HidGamepadDescriptor.KEYBOARD_REPORT_SIZE)
        lastSentKeyboardReport = upReport
        hidExecutor.execute {
            try {
                hid.sendReport(host, HidGamepadDescriptor.REPORT_ID_KEYBOARD, downReport)
                Thread.sleep(16L)
                hid.sendReport(host, HidGamepadDescriptor.REPORT_ID_KEYBOARD, upReport)
                Thread.sleep(10L)
            } catch (e: Exception) {
                Log.w(TAG, "sendKeyTap failed", e)
            }
        }
    }

    /**
     * Types a string character-by-character over Bluetooth HID Keyboard.
     */
    fun sendText(text: String) {
        for (ch in text) {
            val stroke = HidKeycodes.fromChar(ch) ?: continue
            sendKeyTap(stroke.modifiers, stroke.keycode)
        }
    }

    private fun dispatchGamepadReport(
        hid: BluetoothHidDevice,
        host: BluetoothDevice,
        report: ByteArray,
        buttonsAndHat: Long,
        timestampMs: Long
    ) {
        lastSentGamepadReport = report
        lastButtonsAndHat = buttonsAndHat
        lastSendTimeMs = timestampMs
        hidExecutor.execute {
            try {
                hid.sendReport(host, HidGamepadDescriptor.REPORT_ID_GAMEPAD, report)
            } catch (e: Exception) {
                Log.w(TAG, "sendGamepadReport failed", e)
            }
        }
    }

    private fun cancelPendingFlush() {
        pendingFlushRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFlushRunnable = null
    }

    private fun updateState(state: ConnectionState, device: BluetoothDevice?) {
        currentState = state
        mainHandler.post { listener.onStateChanged(state, device) }
    }

    private fun notifyError(message: String) {
        mainHandler.post { listener.onError(message) }
    }

    companion object {
        private const val TAG = "XboxBTPadHID"
        private const val MIN_ANALOG_INTERVAL_MS = 10L // ~100 Hz
    }
}
