package com.xboxbtpad

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.xboxbtpad.hid.BluetoothHidGamepadManager
import com.xboxbtpad.hid.GamepadState
import com.xboxbtpad.ui.KeyboardPanelView
import com.xboxbtpad.ui.MouseTouchpadView
import com.xboxbtpad.ui.XboxControllerView

class MainActivity : AppCompatActivity(), BluetoothHidGamepadManager.Listener {

    private enum class InputMode { PAD, MOUSE, KEYBOARD }

    private lateinit var hidManager: BluetoothHidGamepadManager
    private lateinit var controllerView: XboxControllerView
    private lateinit var mouseView: MouseTouchpadView
    private lateinit var keyboardView: KeyboardPanelView

    private lateinit var topBar: LinearLayout
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var btnModePad: Button
    private lateinit var btnModeMouse: Button
    private lateinit var btnModeKeyboard: Button
    private lateinit var btnEditLayout: Button
    private lateinit var btnConnect: Button
    private lateinit var btnDiscoverable: Button
    private lateinit var btnHaptics: Button
    private lateinit var btnHelp: Button
    private lateinit var btnHideBar: Button
    private lateinit var btnShowBar: Button

    private lateinit var editBar: LinearLayout
    private lateinit var editSelectionText: TextView
    private lateinit var btnScaleDown: Button
    private lateinit var btnScaleUp: Button
    private lateinit var btnResetLayout: Button
    private lateinit var btnDoneEdit: Button

    private var currentMode = InputMode.PAD
    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            ensureBluetoothEnabledAndStart()
        } else {
            Toast.makeText(
                this,
                "Wymagane są uprawnienia Bluetooth, aby połączyć telefon z komputerem.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (hidManager.adapter?.isEnabled == true) {
            hidManager.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        enableImmersiveMode()

        controllerView = findViewById(R.id.controllerView)
        mouseView = findViewById(R.id.mouseView)
        keyboardView = findViewById(R.id.keyboardView)
        topBar = findViewById(R.id.topBar)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        btnModePad = findViewById(R.id.btnModePad)
        btnModeMouse = findViewById(R.id.btnModeMouse)
        btnModeKeyboard = findViewById(R.id.btnModeKeyboard)
        btnEditLayout = findViewById(R.id.btnEditLayout)
        btnConnect = findViewById(R.id.btnConnect)
        btnDiscoverable = findViewById(R.id.btnDiscoverable)
        btnHaptics = findViewById(R.id.btnHaptics)
        btnHelp = findViewById(R.id.btnHelp)
        btnHideBar = findViewById(R.id.btnHideBar)
        btnShowBar = findViewById(R.id.btnShowBar)

        editBar = findViewById(R.id.editBar)
        editSelectionText = findViewById(R.id.editSelectionText)
        btnScaleDown = findViewById(R.id.btnScaleDown)
        btnScaleUp = findViewById(R.id.btnScaleUp)
        btnResetLayout = findViewById(R.id.btnResetLayout)
        btnDoneEdit = findViewById(R.id.btnDoneEdit)

        hidManager = BluetoothHidGamepadManager(this, this)

        controllerView.hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true)
        controllerView.importLayoutJson(prefs.getString(KEY_CUSTOM_LAYOUT, null))
        updateHapticsButton()

        // Wire Gamepad mode
        controllerView.onStateChangeListener = object : XboxControllerView.OnStateChangeListener {
            override fun onGamepadStateChanged(state: GamepadState) {
                hidManager.sendState(state)
            }
        }

        controllerView.onEditSelectionChanged = { label ->
            editSelectionText.text = if (label != null) {
                "Wybrany: $label — przeciągnij lub zmień rozmiar"
            } else {
                "Dotknij przycisk, aby go przesunąć lub zmienić rozmiar"
            }
        }

        // Wire Mouse mode
        mouseView.listener = object : MouseTouchpadView.Listener {
            override fun onMouseMove(buttons: Int, dx: Int, dy: Int, wheel: Int) {
                hidManager.sendMouseReport(buttons, dx, dy, wheel)
            }

            override fun onMouseClick(buttonBit: Int) {
                hidManager.sendMouseClick(buttonBit)
            }
        }

        // Wire Keyboard mode
        keyboardView.listener = object : KeyboardPanelView.Listener {
            override fun onKeyTap(modifiers: Int, keycode: Int) {
                hidManager.sendKeyTap(modifiers, keycode)
            }

            override fun onSendText(text: String) {
                hidManager.sendText(text)
            }
        }

        // Mode switcher buttons
        btnModePad.setOnClickListener { switchMode(InputMode.PAD) }
        btnModeMouse.setOnClickListener { switchMode(InputMode.MOUSE) }
        btnModeKeyboard.setOnClickListener { switchMode(InputMode.KEYBOARD) }

        // Layout edit controls
        btnEditLayout.setOnClickListener {
            setEditMode(!controllerView.isEditMode)
        }
        btnScaleDown.setOnClickListener {
            controllerView.adjustSelectedScale(-0.1f)
        }
        btnScaleUp.setOnClickListener {
            controllerView.adjustSelectedScale(0.1f)
        }
        btnResetLayout.setOnClickListener {
            controllerView.resetCustomLayout()
            prefs.edit().remove(KEY_CUSTOM_LAYOUT).apply()
            Toast.makeText(this, "Przywrócono domyślny układ pada.", Toast.LENGTH_SHORT).show()
        }
        btnDoneEdit.setOnClickListener {
            setEditMode(false)
            Toast.makeText(this, "Zapisano układ pada.", Toast.LENGTH_SHORT).show()
        }

        btnConnect.setOnClickListener {
            if (!hasBluetoothPermissions()) {
                requestBluetoothPermissions()
                return@setOnClickListener
            }
            if (hidManager.isConnected()) {
                hidManager.disconnect()
            } else {
                showPairedDevicesDialog()
            }
        }

        btnDiscoverable.setOnClickListener {
            if (!hasBluetoothPermissions()) {
                requestBluetoothPermissions()
                return@setOnClickListener
            }
            makeDeviceDiscoverable()
        }

        btnHaptics.setOnClickListener {
            val next = !controllerView.hapticsEnabled
            controllerView.hapticsEnabled = next
            prefs.edit().putBoolean(KEY_HAPTICS, next).apply()
            updateHapticsButton()
        }

        btnHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_help_title)
                .setMessage(R.string.dialog_help_message)
                .setPositiveButton("OK", null)
                .show()
        }

        btnHideBar.setOnClickListener {
            setTopBarHidden(true)
        }
        btnShowBar.setOnClickListener {
            setTopBarHidden(false)
        }

        switchMode(InputMode.PAD)

        if (hasBluetoothPermissions()) {
            ensureBluetoothEnabledAndStart()
        } else {
            requestBluetoothPermissions()
        }
    }

    private fun setTopBarHidden(hidden: Boolean) {
        topBar.visibility = if (hidden) View.GONE else View.VISIBLE
        btnShowBar.visibility = if (hidden && !controllerView.isEditMode) View.VISIBLE else View.GONE
    }

    private fun setEditMode(enabled: Boolean) {
        if (!enabled && controllerView.isEditMode) {
            saveCustomLayout()
        }
        controllerView.isEditMode = enabled
        if (enabled) {
            hidManager.releaseAll()
            // Automatically hide top bar in edit mode so clip-on triggers on the top edge can be aligned cleanly
            setTopBarHidden(true)
        } else {
            setTopBarHidden(false)
        }
        editBar.visibility = if (enabled && currentMode == InputMode.PAD) View.VISIBLE else View.GONE
        btnEditLayout.text = if (enabled) "Gotowe" else "Edytuj"
    }

    private fun saveCustomLayout() {
        prefs.edit().putString(KEY_CUSTOM_LAYOUT, controllerView.exportLayoutJson()).apply()
    }

    private fun switchMode(mode: InputMode) {
        if (controllerView.isEditMode) {
            setEditMode(false)
        }
        currentMode = mode
        controllerView.resetAllInputs()
        mouseView.resetAllInputs()
        keyboardView.resetModifiers()
        if (mode != InputMode.KEYBOARD) {
            keyboardView.hideSoftKeyboard()
        }
        hidManager.releaseAll()

        controllerView.visibility = if (mode == InputMode.PAD) View.VISIBLE else View.GONE
        mouseView.visibility = if (mode == InputMode.MOUSE) View.VISIBLE else View.GONE
        keyboardView.visibility = if (mode == InputMode.KEYBOARD) View.VISIBLE else View.GONE
        btnEditLayout.visibility = if (mode == InputMode.PAD) View.VISIBLE else View.GONE
        hidManager.setGamepadStreamingEnabled(mode == InputMode.PAD)

        styleModeButton(btnModePad, mode == InputMode.PAD)
        styleModeButton(btnModeMouse, mode == InputMode.MOUSE)
        styleModeButton(btnModeKeyboard, mode == InputMode.KEYBOARD)
    }

    private fun styleModeButton(button: Button, selected: Boolean) {
        button.setBackgroundResource(
            if (selected) R.drawable.bg_top_button_primary else R.drawable.bg_top_button
        )
        button.setTextColor(if (selected) Color.WHITE else Color.parseColor("#D5DCE4"))
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        hidManager.setGamepadStreamingEnabled(currentMode == InputMode.PAD)
        if (hasBluetoothPermissions() && hidManager.adapter?.isEnabled == true) {
            hidManager.start()
        }
    }

    override fun onPause() {
        super.onPause()
        hidManager.setGamepadStreamingEnabled(false)
        if (controllerView.isEditMode) {
            saveCustomLayout()
        }
        controllerView.resetAllInputs()
        mouseView.resetAllInputs()
        keyboardView.resetModifiers()
        hidManager.releaseAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        hidManager.stop()
    }

    @SuppressLint("MissingPermission")
    override fun onStateChanged(
        state: BluetoothHidGamepadManager.ConnectionState,
        device: BluetoothDevice?
    ) {
        val deviceName = device?.name ?: device?.address ?: "PC"
        when (state) {
            BluetoothHidGamepadManager.ConnectionState.DISCONNECTED -> {
                setStatusDotColor(Color.parseColor("#E53935"))
                statusText.text = getString(R.string.status_disconnected)
                btnConnect.text = getString(R.string.btn_connect)
                controllerView.isConnected = false
            }
            BluetoothHidGamepadManager.ConnectionState.REGISTERING -> {
                setStatusDotColor(Color.parseColor("#FBC02D"))
                statusText.text = getString(R.string.status_registering)
                btnConnect.text = getString(R.string.btn_connect)
                controllerView.isConnected = false
            }
            BluetoothHidGamepadManager.ConnectionState.READY -> {
                setStatusDotColor(Color.parseColor("#42A5F5"))
                statusText.text = getString(R.string.status_ready)
                btnConnect.text = getString(R.string.btn_connect)
                controllerView.isConnected = false
            }
            BluetoothHidGamepadManager.ConnectionState.CONNECTING -> {
                setStatusDotColor(Color.parseColor("#FBC02D"))
                statusText.text = getString(R.string.status_connecting, deviceName)
                btnConnect.text = getString(R.string.btn_connect)
                controllerView.isConnected = false
            }
            BluetoothHidGamepadManager.ConnectionState.CONNECTED -> {
                setStatusDotColor(Color.parseColor("#43B047"))
                statusText.text = getString(R.string.status_connected, deviceName)
                btnConnect.text = getString(R.string.btn_disconnect)
                controllerView.isConnected = true
                if (device != null) {
                    prefs.edit().putString(KEY_LAST_DEVICE, device.address).apply()
                }
            }
        }
    }

    override fun onError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    @SuppressLint("MissingPermission")
    private fun showPairedDevicesDialog() {
        val lastAddr = prefs.getString(KEY_LAST_DEVICE, null)
        val devices = hidManager.getPairedDevices()
            .sortedByDescending { it.address == lastAddr }

        if (devices.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_select_pc)
                .setMessage(R.string.dialog_no_paired)
                .setPositiveButton(R.string.btn_discoverable) { _, _ -> makeDeviceDiscoverable() }
                .setNegativeButton("Anuluj", null)
                .show()
            return
        }

        val labels = devices.map { dev ->
            val name = dev.name ?: "Nieznane urządzenie"
            val star = if (dev.address == lastAddr) "★ " else ""
            "$star$name\n${dev.address}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_select_pc)
            .setItems(labels) { _, which ->
                hidManager.connect(devices[which])
            }
            .setNeutralButton(R.string.btn_discoverable) { _, _ -> makeDeviceDiscoverable() }
            .setNegativeButton("Anuluj", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun makeDeviceDiscoverable() {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        }
        startActivity(intent)
    }

    @SuppressLint("MissingPermission")
    private fun ensureBluetoothEnabledAndStart() {
        val adapter = hidManager.adapter
        if (adapter == null) {
            onError("Brak modułu Bluetooth na tym telefonie.")
            return
        }
        if (!adapter.isEnabled) {
            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else {
            hidManager.start()
        }
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            emptyArray()
        }

    private fun hasBluetoothPermissions(): Boolean {
        return requiredPermissions().all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestBluetoothPermissions() {
        val perms = requiredPermissions()
        if (perms.isNotEmpty()) {
            permissionLauncher.launch(perms)
        }
    }

    private fun updateHapticsButton() {
        btnHaptics.text = if (controllerView.hapticsEnabled) "Wib: ON" else "Wib: OFF"
    }

    private fun setStatusDotColor(color: Int) {
        val drawable = statusDot.background?.mutate() as? GradientDrawable
        drawable?.setColor(color)
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    companion object {
        private const val PREFS_NAME = "xbox_bt_pad_prefs"
        private const val KEY_LAST_DEVICE = "last_device_address"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_CUSTOM_LAYOUT = "custom_pad_layout_v1"
    }
}
