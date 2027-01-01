package com.xboxbtpad

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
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
import com.xboxbtpad.ui.PortraitMouseKeyboardView
import com.xboxbtpad.ui.XboxControllerView
import java.util.Locale

class MainActivity : AppCompatActivity(), BluetoothHidGamepadManager.Listener {

    private enum class InputMode { PAD, MOUSE, KEYBOARD, PORTRAIT_COMBO }

    private lateinit var hidManager: BluetoothHidGamepadManager
    private lateinit var controllerView: XboxControllerView
    private lateinit var mouseView: MouseTouchpadView
    private lateinit var keyboardView: KeyboardPanelView
    private lateinit var portraitComboView: PortraitMouseKeyboardView

    private lateinit var topBar: LinearLayout
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var btnModePad: ImageButton
    private lateinit var btnModeMouse: ImageButton
    private lateinit var btnModeKeyboard: ImageButton
    private lateinit var btnEditLayout: Button
    private lateinit var btnHideBar: Button
    private lateinit var btnShowBar: Button
    private lateinit var btnPortraitCombo: ImageButton
    private lateinit var btnConnect: Button
    private lateinit var btnDiscoverable: Button
    private lateinit var btnHaptics: Button
    private lateinit var btnHelp: Button
    private lateinit var btnSettings: Button

    private lateinit var editBar: LinearLayout
    private lateinit var editSelectionText: TextView
    private lateinit var btnScaleDown: Button
    private lateinit var btnScaleUp: Button
    private lateinit var btnResetLayout: Button
    private lateinit var btnDoneEdit: Button

    private var currentMode = InputMode.PAD
    private var previousNonComboMode = InputMode.MOUSE
    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            ensureBluetoothEnabledAndStart()
        } else {
            Toast.makeText(this, R.string.err_bt_permissions, Toast.LENGTH_LONG).show()
        }
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (hidManager.adapter?.isEnabled == true) {
            hidManager.start()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val sp = newBase.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lang = sp.getString(KEY_LANGUAGE, LANG_EN) ?: LANG_EN
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        enableImmersiveMode()

        controllerView = findViewById(R.id.controllerView)
        mouseView = findViewById(R.id.mouseView)
        keyboardView = findViewById(R.id.keyboardView)
        portraitComboView = findViewById(R.id.portraitComboView)

        topBar = findViewById(R.id.topBar)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        btnModePad = findViewById(R.id.btnModePad)
        btnModeMouse = findViewById(R.id.btnModeMouse)
        btnModeKeyboard = findViewById(R.id.btnModeKeyboard)
        btnEditLayout = findViewById(R.id.btnEditLayout)
        btnHideBar = findViewById(R.id.btnHideBar)
        btnShowBar = findViewById(R.id.btnShowBar)
        btnPortraitCombo = findViewById(R.id.btnPortraitCombo)
        btnConnect = findViewById(R.id.btnConnect)
        btnDiscoverable = findViewById(R.id.btnDiscoverable)
        btnHaptics = findViewById(R.id.btnHaptics)
        btnHelp = findViewById(R.id.btnHelp)
        btnSettings = findViewById(R.id.btnSettings)

        editBar = findViewById(R.id.editBar)
        editSelectionText = findViewById(R.id.editSelectionText)
        btnScaleDown = findViewById(R.id.btnScaleDown)
        btnScaleUp = findViewById(R.id.btnScaleUp)
        btnResetLayout = findViewById(R.id.btnResetLayout)
        btnDoneEdit = findViewById(R.id.btnDoneEdit)

        hidManager = BluetoothHidGamepadManager(this, this)

        val hapticsOn = prefs.getBoolean(KEY_HAPTICS, true)
        controllerView.hapticsEnabled = hapticsOn
        keyboardView.hapticsEnabled = hapticsOn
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
                getString(R.string.edit_selected, label)
            } else {
                getString(R.string.edit_hint)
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

        // Wire Portrait Mouse+Keyboard combo mode
        portraitComboView.listener = object : PortraitMouseKeyboardView.Listener {
            override fun onBackClicked() {
                switchMode(previousNonComboMode)
            }

            override fun onMouseMove(buttons: Int, dx: Int, dy: Int, wheel: Int) {
                hidManager.sendMouseReport(buttons, dx, dy, wheel)
            }

            override fun onMouseClick(buttonBit: Int) {
                hidManager.sendMouseClick(buttonBit)
            }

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
        btnPortraitCombo.setOnClickListener {
            if (currentMode == InputMode.MOUSE || currentMode == InputMode.KEYBOARD) {
                previousNonComboMode = currentMode
                switchMode(InputMode.PORTRAIT_COMBO)
            }
        }

        // Pad layout edit controls
        btnEditLayout.setOnClickListener { setEditMode(!controllerView.isEditMode) }
        btnScaleDown.setOnClickListener { controllerView.adjustSelectedScale(-0.1f) }
        btnScaleUp.setOnClickListener { controllerView.adjustSelectedScale(0.1f) }
        btnResetLayout.setOnClickListener {
            controllerView.resetCustomLayout()
            prefs.edit().remove(KEY_CUSTOM_LAYOUT).apply()
            Toast.makeText(this, R.string.toast_layout_reset, Toast.LENGTH_SHORT).show()
        }
        btnDoneEdit.setOnClickListener {
            setEditMode(false)
            Toast.makeText(this, R.string.toast_layout_saved, Toast.LENGTH_SHORT).show()
        }

        btnHideBar.setOnClickListener {
            if (currentMode == InputMode.PAD) {
                setTopBarHidden(true)
            }
        }
        btnShowBar.setOnClickListener {
            setTopBarHidden(false)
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
            keyboardView.hapticsEnabled = next
            prefs.edit().putBoolean(KEY_HAPTICS, next).apply()
            updateHapticsButton()
        }

        btnHelp.setOnClickListener { showIllustratedGuideDialog() }
        btnSettings.setOnClickListener { showSettingsDialog() }

        switchMode(InputMode.PAD)

        if (hasBluetoothPermissions()) {
            ensureBluetoothEnabledAndStart()
        } else {
            requestBluetoothPermissions()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentMode == InputMode.PORTRAIT_COMBO) {
            switchMode(previousNonComboMode)
            return
        }
        if (controllerView.isEditMode) {
            setEditMode(false)
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun setTopBarHidden(hidden: Boolean) {
        if (currentMode == InputMode.PORTRAIT_COMBO) {
            topBar.visibility = View.GONE
            btnShowBar.visibility = View.GONE
            return
        }
        topBar.visibility = if (hidden) View.GONE else View.VISIBLE
        btnShowBar.visibility = if (hidden && !controllerView.isEditMode && currentMode == InputMode.PAD) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun setEditMode(enabled: Boolean) {
        if (!enabled && controllerView.isEditMode) {
            saveCustomLayout()
        }
        controllerView.isEditMode = enabled
        if (enabled) {
            hidManager.releaseAll()
            setTopBarHidden(true)
        } else {
            setTopBarHidden(false)
        }
        editBar.visibility = if (enabled && currentMode == InputMode.PAD) View.VISIBLE else View.GONE
        btnEditLayout.text = getString(if (enabled) R.string.btn_done else R.string.btn_edit)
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
        portraitComboView.resetAllInputs()

        if (mode != InputMode.KEYBOARD) {
            keyboardView.hideSoftKeyboard()
        }
        if (mode != InputMode.PORTRAIT_COMBO) {
            portraitComboView.hideSystemKeyboard()
        }
        hidManager.releaseAll()

        // Orientation management: Portrait for Mouse+KB combo, Landscape for Pad / Mouse / KB
        if (mode == InputMode.PORTRAIT_COMBO) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            topBar.visibility = View.GONE
            btnShowBar.visibility = View.GONE
            editBar.visibility = View.GONE
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            topBar.visibility = View.VISIBLE
            btnShowBar.visibility = View.GONE
        }

        controllerView.visibility = if (mode == InputMode.PAD) View.VISIBLE else View.GONE
        mouseView.visibility = if (mode == InputMode.MOUSE) View.VISIBLE else View.GONE
        keyboardView.visibility = if (mode == InputMode.KEYBOARD) View.VISIBLE else View.GONE
        portraitComboView.visibility = if (mode == InputMode.PORTRAIT_COMBO) View.VISIBLE else View.GONE

        // Contextual menu bar buttons
        val isPad = mode == InputMode.PAD
        val isMouseOrKb = mode == InputMode.MOUSE || mode == InputMode.KEYBOARD
        btnEditLayout.visibility = if (isPad) View.VISIBLE else View.GONE
        btnHideBar.visibility = if (isPad) View.VISIBLE else View.GONE
        btnPortraitCombo.visibility = if (isMouseOrKb) View.VISIBLE else View.GONE

        hidManager.setGamepadStreamingEnabled(isPad)

        styleModeButton(btnModePad, mode == InputMode.PAD)
        styleModeButton(btnModeMouse, mode == InputMode.MOUSE)
        styleModeButton(btnModeKeyboard, mode == InputMode.KEYBOARD)

        if (mode == InputMode.PORTRAIT_COMBO) {
            portraitComboView.showSystemKeyboard()
        }
    }

    private fun styleModeButton(button: ImageButton, selected: Boolean) {
        button.setBackgroundResource(
            if (selected) R.drawable.bg_top_button_primary else R.drawable.bg_top_button
        )
        button.alpha = if (selected) 1.0f else 0.78f
    }

    private fun showSettingsDialog() {
        val currentLang = prefs.getString(KEY_LANGUAGE, LANG_EN) ?: LANG_EN
        val languages = arrayOf(
            getString(R.string.settings_lang_en),
            getString(R.string.settings_lang_pl)
        )
        val checkedIndex = if (currentLang == LANG_PL) 1 else 0

        AlertDialog.Builder(this)
            .setTitle(R.string.settings_title)
            .setSingleChoiceItems(languages, checkedIndex) { dialog, which ->
                val newLang = if (which == 1) LANG_PL else LANG_EN
                if (newLang != currentLang) {
                    prefs.edit().putString(KEY_LANGUAGE, newLang).apply()
                    dialog.dismiss()
                    recreate()
                }
            }
            .setNeutralButton(R.string.settings_open_guide) { _, _ ->
                showIllustratedGuideDialog()
            }
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
    }

    private fun showIllustratedGuideDialog() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#141920"))
        }

        // Centered gray title header bar
        val header = TextView(this).apply {
            text = getString(R.string.guide_title)
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#242C37"))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(header)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
        }

        fun addStep(titleRes: Int, descRes: Int) {
            val title = TextView(this).apply {
                text = getString(titleRes)
                setTextColor(Color.parseColor("#66BB6A"))
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(4) }
            }
            container.addView(title)

            val desc = TextView(this).apply {
                text = getString(descRes)
                setTextColor(Color.parseColor("#D5DCE4"))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(14) }
            }
            container.addView(desc)
        }

        addStep(R.string.guide_step1_title, R.string.guide_step1_desc)
        addStep(R.string.guide_step2_title, R.string.guide_step2_desc)
        addStep(R.string.guide_step3_title, R.string.guide_step3_desc)
        addStep(R.string.guide_tips_title, R.string.guide_tips_desc)

        val scroll = ScrollView(this).apply { addView(container) }
        root.addView(scroll)

        AlertDialog.Builder(this)
            .setView(root)
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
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
        portraitComboView.resetAllInputs()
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
                .setNegativeButton(R.string.dialog_cancel, null)
                .show()
            return
        }

        val labels = devices.map { dev ->
            val name = dev.name ?: getString(R.string.unknown_device)
            val star = if (dev.address == lastAddr) "★ " else ""
            "$star$name\n${dev.address}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_select_pc)
            .setItems(labels) { _, which ->
                hidManager.connect(devices[which])
            }
            .setNeutralButton(R.string.btn_discoverable) { _, _ -> makeDeviceDiscoverable() }
            .setNegativeButton(R.string.dialog_cancel, null)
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
            onError(getString(R.string.err_no_bt))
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
        btnHaptics.text = getString(
            if (controllerView.hapticsEnabled) R.string.btn_vib_on else R.string.btn_vib_off
        )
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
        private const val KEY_LANGUAGE = "app_language"

        private const val LANG_EN = "en"
        private const val LANG_PL = "pl"
    }
}
