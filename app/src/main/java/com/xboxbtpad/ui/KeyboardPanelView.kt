package com.xboxbtpad.ui

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatEditText
import com.xboxbtpad.R
import com.xboxbtpad.hid.HidKeycodes

/**
 * Full real-time Bluetooth HID Keyboard panel with Xbox-green press highlights
 * and haptic feedback on every key press.
 */
class KeyboardPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKeyTap(modifiers: Int, keycode: Int)
        fun onSendText(text: String)
    }

    var listener: Listener? = null
    var hapticsEnabled: Boolean = true

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var activeModifiers = 0
    private var fnActive = false
    private val modifierButtons = mutableMapOf<Int, Button>()
    private lateinit var fnButton: Button
    private lateinit var numberRowButtons: List<Button>
    private lateinit var letterButtons: List<Pair<Button, Char>>
    private lateinit var liveInput: LiveHidEditText

    private val numberRowNormal = listOf(
        "1" to 0x1E, "2" to 0x1F, "3" to 0x20, "4" to 0x21, "5" to 0x22,
        "6" to 0x23, "7" to 0x24, "8" to 0x25, "9" to 0x26, "0" to 0x27,
        "-" to 0x2D, "=" to 0x2E, "⌫" to HidKeycodes.KEY_BACKSPACE
    )

    private val numberRowShiftedLabels = listOf(
        "!", "@", "#", "$", "%", "^", "&", "*", "(", ")", "_", "+", "⌫"
    )

    private val numberRowFn = listOf(
        "F1" to HidKeycodes.KEY_F1, "F2" to HidKeycodes.KEY_F2,
        "F3" to HidKeycodes.KEY_F3, "F4" to HidKeycodes.KEY_F4,
        "F5" to HidKeycodes.KEY_F5, "F6" to HidKeycodes.KEY_F6,
        "F7" to HidKeycodes.KEY_F7, "F8" to HidKeycodes.KEY_F8,
        "F9" to HidKeycodes.KEY_F9, "F10" to HidKeycodes.KEY_F10,
        "F11" to HidKeycodes.KEY_F11, "F12" to HidKeycodes.KEY_F12,
        "Del" to HidKeycodes.KEY_DELETE
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#0F1216"))
        setPadding(dp(8), dp(6), dp(8), dp(6))

        liveInput = LiveHidEditText(context).apply {
            layoutParams = LayoutParams(1, 1)
            alpha = 0f
            isFocusable = true
            isFocusableInTouchMode = true
            onCommitText = { text ->
                listener?.onSendText(text)
            }
            onBackspace = {
                listener?.onKeyTap(activeModifiers, HidKeycodes.KEY_BACKSPACE)
            }
            onEnter = {
                listener?.onKeyTap(activeModifiers, HidKeycodes.KEY_ENTER)
            }
            onDoneAction = {
                hideSoftKeyboard()
            }
        }
        addView(liveInput)

        val lettersCollector = mutableListOf<Pair<Button, Char>>()

        addView(buildShortcutsRow())
        addView(buildNumberFnRow())
        addView(buildQwertyTopRow(lettersCollector))
        addView(buildQwertyMidRow(lettersCollector))
        addView(buildQwertyBotRow(lettersCollector))
        addView(buildBottomControlRow())

        letterButtons = lettersCollector
    }

    fun resetModifiers() {
        activeModifiers = 0
        fnActive = false
        updateModifierStyles()
        updateNumberRowLabels()
    }

    fun hideSoftKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(liveInput.windowToken, 0)
        liveInput.clearFocus()
    }

    private fun openLiveSystemKeyboard() {
        liveInput.requestFocus()
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(liveInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun buildShortcutsRow(): LinearLayout {
        val row = makeRow(weight = 0.85f)

        row.addView(makeKeyButton("Esc", weight = 0.95f) {
            tapWithModifiers(HidKeycodes.KEY_ESC)
        })

        fnButton = makeKeyButton("Fn", weight = 0.9f, isToggle = true) {
            fnActive = !fnActive
            updateNumberRowLabels()
        }
        row.addView(fnButton)

        row.addView(makeKeyButton(context.getString(R.string.kb_copy), weight = 1.1f) {
            listener?.onKeyTap(HidKeycodes.MOD_LCTRL, HidKeycodes.KEY_C)
        })
        row.addView(makeKeyButton(context.getString(R.string.kb_paste), weight = 1.1f) {
            listener?.onKeyTap(HidKeycodes.MOD_LCTRL, HidKeycodes.KEY_V)
        })
        row.addView(makeKeyButton(context.getString(R.string.kb_undo), weight = 1.1f) {
            listener?.onKeyTap(HidKeycodes.MOD_LCTRL, HidKeycodes.KEY_Z)
        })
        row.addView(makeKeyButton("Alt+Tab", weight = 1.2f) {
            listener?.onKeyTap(HidKeycodes.MOD_LALT, HidKeycodes.KEY_TAB)
        })
        row.addView(makeKeyButton(context.getString(R.string.kb_desktop), weight = 1.1f) {
            listener?.onKeyTap(HidKeycodes.MOD_LGUI, HidKeycodes.KEY_D)
        })
        row.addView(makeKeyButton("Alt+F4", weight = 1.15f) {
            listener?.onKeyTap(HidKeycodes.MOD_LALT, HidKeycodes.KEY_F4)
        })
        row.addView(makeKeyButton(context.getString(R.string.kb_system), primary = true, weight = 1.9f) {
            openLiveSystemKeyboard()
        })

        return row
    }

    private fun buildNumberFnRow(): LinearLayout {
        val row = makeRow(weight = 1f)
        val buttons = mutableListOf<Button>()
        for (i in numberRowNormal.indices) {
            val weight = if (i == numberRowNormal.lastIndex) 1.45f else 1f
            val btn = makeKeyButton(numberRowNormal[i].first, weight = weight) {
                val code = if (fnActive) numberRowFn[i].second else numberRowNormal[i].second
                tapWithModifiers(code)
            }
            buttons.add(btn)
            row.addView(btn)
        }
        numberRowButtons = buttons
        return row
    }

    private fun buildQwertyTopRow(lettersCollector: MutableList<Pair<Button, Char>>): LinearLayout {
        val row = makeRow(weight = 1f)
        row.addView(makeKeyButton("Tab", weight = 1.25f) {
            tapWithModifiers(HidKeycodes.KEY_TAB)
        })
        val keys = listOf(
            'q' to 0x14, 'w' to 0x1A, 'e' to 0x08, 'r' to 0x15, 't' to 0x17,
            'y' to 0x1C, 'u' to 0x18, 'i' to 0x0C, 'o' to 0x12, 'p' to 0x13
        )
        for ((ch, code) in keys) {
            val btn = makeKeyButton(ch.toString(), weight = 1f) { tapWithModifiers(code) }
            lettersCollector.add(btn to ch)
            row.addView(btn)
        }
        row.addView(makeKeyButton("[", weight = 0.9f) { tapWithModifiers(0x2F) })
        row.addView(makeKeyButton("]", weight = 0.9f) { tapWithModifiers(0x30) })
        return row
    }

    private fun buildQwertyMidRow(lettersCollector: MutableList<Pair<Button, Char>>): LinearLayout {
        val row = makeRow(weight = 1f)
        val shiftBtn = makeKeyButton("Shift", weight = 1.45f, isToggle = true) {
            toggleModifier(HidKeycodes.MOD_LSHIFT)
        }
        modifierButtons[HidKeycodes.MOD_LSHIFT] = shiftBtn
        row.addView(shiftBtn)

        val keys = listOf(
            'a' to 0x04, 's' to 0x16, 'd' to 0x07, 'f' to 0x09, 'g' to 0x0A,
            'h' to 0x0B, 'j' to 0x0D, 'k' to 0x0E, 'l' to 0x0F
        )
        for ((ch, code) in keys) {
            val btn = makeKeyButton(ch.toString(), weight = 1f) { tapWithModifiers(code) }
            lettersCollector.add(btn to ch)
            row.addView(btn)
        }
        row.addView(makeKeyButton(";", weight = 0.9f) { tapWithModifiers(0x33) })
        row.addView(makeKeyButton("'", weight = 0.9f) { tapWithModifiers(0x34) })
        row.addView(makeKeyButton("Enter ↵", primary = true, weight = 1.55f) {
            tapWithModifiers(HidKeycodes.KEY_ENTER)
        })
        return row
    }

    private fun buildQwertyBotRow(lettersCollector: MutableList<Pair<Button, Char>>): LinearLayout {
        val row = makeRow(weight = 1f)

        val ctrlBtn = makeKeyButton("Ctrl", weight = 1.15f, isToggle = true) { toggleModifier(HidKeycodes.MOD_LCTRL) }
        modifierButtons[HidKeycodes.MOD_LCTRL] = ctrlBtn
        row.addView(ctrlBtn)

        val winBtn = makeKeyButton("Win", weight = 1.05f, isToggle = true) { toggleModifier(HidKeycodes.MOD_LGUI) }
        modifierButtons[HidKeycodes.MOD_LGUI] = winBtn
        row.addView(winBtn)

        val altBtn = makeKeyButton("Alt", weight = 1.05f, isToggle = true) { toggleModifier(HidKeycodes.MOD_LALT) }
        modifierButtons[HidKeycodes.MOD_LALT] = altBtn
        row.addView(altBtn)

        val keys = listOf(
            'z' to 0x1D, 'x' to 0x1B, 'c' to 0x06, 'v' to 0x19,
            'b' to 0x05, 'n' to 0x11, 'm' to 0x10
        )
        for ((ch, code) in keys) {
            val btn = makeKeyButton(ch.toString(), weight = 1f) { tapWithModifiers(code) }
            lettersCollector.add(btn to ch)
            row.addView(btn)
        }
        row.addView(makeKeyButton(",", weight = 0.95f) { tapWithModifiers(0x36) })
        row.addView(makeKeyButton(".", weight = 0.95f) { tapWithModifiers(0x37) })
        row.addView(makeKeyButton("/", weight = 0.95f) { tapWithModifiers(0x38) })
        return row
    }

    private fun buildBottomControlRow(): LinearLayout {
        val row = makeRow(weight = 0.95f)

        val altGrBtn = makeKeyButton("AltGr", weight = 1.5f, isToggle = true) {
            toggleModifier(HidKeycodes.MOD_RALT)
        }
        modifierButtons[HidKeycodes.MOD_RALT] = altGrBtn
        row.addView(altGrBtn)

        row.addView(makeKeyButton(context.getString(R.string.kb_space), weight = 4.7f) {
            tapWithModifiers(HidKeycodes.KEY_SPACE)
        })
        row.addView(makeKeyButton("Del", weight = 1.0f) {
            tapWithModifiers(HidKeycodes.KEY_DELETE)
        })
        row.addView(makeKeyButton("Home", weight = 1.0f) {
            tapWithModifiers(HidKeycodes.KEY_HOME)
        })
        row.addView(makeKeyButton("End", weight = 1.0f) {
            tapWithModifiers(HidKeycodes.KEY_END)
        })
        row.addView(makeKeyButton("←", weight = 0.95f) { tapWithModifiers(HidKeycodes.KEY_LEFT) })
        row.addView(makeKeyButton("↑", weight = 0.95f) { tapWithModifiers(HidKeycodes.KEY_UP) })
        row.addView(makeKeyButton("↓", weight = 0.95f) { tapWithModifiers(HidKeycodes.KEY_DOWN) })
        row.addView(makeKeyButton("→", weight = 0.95f) { tapWithModifiers(HidKeycodes.KEY_RIGHT) })
        return row
    }

    private fun toggleModifier(bit: Int) {
        activeModifiers = activeModifiers xor bit
        updateModifierStyles()
        updateNumberRowLabels()
    }

    private fun tapWithModifiers(keycode: Int) {
        listener?.onKeyTap(activeModifiers, keycode)
        if (activeModifiers != 0) {
            activeModifiers = 0
            updateModifierStyles()
            updateNumberRowLabels()
        }
    }

    private fun updateModifierStyles() {
        val shiftOn = (activeModifiers and HidKeycodes.MOD_LSHIFT) != 0
        for ((bit, btn) in modifierButtons) {
            val active = (activeModifiers and bit) != 0
            btn.background = makeKeyDrawable(
                if (active) COLOR_KEY_PRESSED else COLOR_KEY_NORMAL,
                if (active) COLOR_KEY_BORDER_PRESSED else COLOR_KEY_BORDER_NORMAL
            )
            btn.setTextColor(if (active) Color.WHITE else Color.parseColor("#D5DCE4"))
        }
        if (::letterButtons.isInitialized) {
            for ((btn, ch) in letterButtons) {
                btn.text = if (shiftOn) ch.uppercaseChar().toString() else ch.toString()
            }
        }
    }

    private fun updateNumberRowLabels() {
        if (!::numberRowButtons.isInitialized) return
        val shiftOn = (activeModifiers and HidKeycodes.MOD_LSHIFT) != 0
        fnButton.background = makeKeyDrawable(
            if (fnActive) COLOR_KEY_PRESSED else COLOR_KEY_NORMAL,
            if (fnActive) COLOR_KEY_BORDER_PRESSED else COLOR_KEY_BORDER_NORMAL
        )
        fnButton.setTextColor(if (fnActive) Color.WHITE else Color.parseColor("#D5DCE4"))

        for (i in numberRowButtons.indices) {
            numberRowButtons[i].text = when {
                fnActive -> numberRowFn[i].first
                shiftOn -> numberRowShiftedLabels[i]
                else -> numberRowNormal[i].first
            }
        }
    }

    private fun triggerHaptic() {
        if (!hapticsEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(VibrationEffect.createOneShot(15L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }

    private fun makeRow(weight: Float): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, weight).apply {
            bottomMargin = dp(4)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeKeyButton(
        label: String,
        primary: Boolean = false,
        isToggle: Boolean = false,
        weight: Float = 1f,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setTextColor(if (primary) Color.WHITE else Color.parseColor("#E6EDF3"))
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(2), dp(2), dp(2), dp(2))

        val normalFill = if (primary) COLOR_KEY_PRESSED else COLOR_KEY_NORMAL
        val normalBorder = if (primary) COLOR_KEY_BORDER_PRESSED else COLOR_KEY_BORDER_NORMAL
        val pressedFill = if (primary) Color.parseColor("#2ECC71") else COLOR_KEY_PRESSED
        val pressedBorder = Color.parseColor("#81C784")

        background = makeKeyDrawable(normalFill, normalBorder)
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            marginEnd = dp(4)
        }

        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    triggerHaptic()
                    if (!isToggle) {
                        v.background = makeKeyDrawable(pressedFill, pressedBorder)
                        (v as Button).setTextColor(Color.WHITE)
                    }
                    onClick()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!isToggle) {
                        v.background = makeKeyDrawable(normalFill, normalBorder)
                        (v as Button).setTextColor(if (primary) Color.WHITE else Color.parseColor("#E6EDF3"))
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun makeKeyDrawable(fillColor: Int, strokeColor: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(7).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private val COLOR_KEY_NORMAL = Color.parseColor("#1E2530")
        private val COLOR_KEY_BORDER_NORMAL = Color.parseColor("#344052")
        private val COLOR_KEY_PRESSED = Color.parseColor("#107C10")
        private val COLOR_KEY_BORDER_PRESSED = Color.parseColor("#66BB6A")
    }
}

/**
 * Reusable invisible EditText that intercepts Android IME commits, clipboard paste,
 * Backspace, Enter, and landscape Extract-UI "Done" actions — streaming everything
 * immediately over Bluetooth HID.
 */
class LiveHidEditText(context: Context) : AppCompatEditText(context) {
    var onCommitText: ((String) -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onEnter: (() -> Unit)? = null
    var onDoneAction: (() -> Unit)? = null

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (clipText.isNotEmpty()) {
                onCommitText?.invoke(clipText)
            }
            setText("")
            return true
        }
        return super.onTextContextMenuItem(id)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val str = text?.toString().orEmpty()
                if (str.isNotEmpty()) {
                    onCommitText?.invoke(str)
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val count = beforeLength.coerceAtLeast(1)
                repeat(count) { onBackspace?.invoke() }
                return true
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                // Flush any text that may have been pasted into the system extract box
                val buffered = this@LiveHidEditText.text?.toString().orEmpty()
                if (buffered.isNotEmpty()) {
                    onCommitText?.invoke(buffered)
                    this@LiveHidEditText.setText("")
                }
                onDoneAction?.invoke()
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DEL -> {
                            onBackspace?.invoke()
                            return true
                        }
                        KeyEvent.KEYCODE_ENTER -> {
                            onEnter?.invoke()
                            return true
                        }
                        else -> {
                            val unicode = event.unicodeChar
                            if (unicode != 0) {
                                onCommitText?.invoke(unicode.toChar().toString())
                                return true
                            }
                        }
                    }
                }
                return super.sendKeyEvent(event)
            }
        }
    }
}
