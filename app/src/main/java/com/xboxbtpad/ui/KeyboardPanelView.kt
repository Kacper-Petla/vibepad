package com.xboxbtpad.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import com.xboxbtpad.hid.HidKeycodes

/**
 * Full real-time Bluetooth HID Keyboard panel:
 *  1. Built-in 6-row landscape QWERTY keyboard — every key tap is sent immediately over Bluetooth HID
 *     (supports Ctrl, Alt, Shift, Win, AltGr for Polish letters, and Fn toggle for F1–F12).
 *  2. Live System Keyboard mode ("⌨ Systemowa") — opens the phone's native keyboard (Gboard/Samsung)
 *     and streams every typed character, Backspace, and Enter to the PC immediately in real time.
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

    private var activeModifiers = 0
    private var fnActive = false
    private val modifierButtons = mutableMapOf<Int, Button>()
    private lateinit var fnButton: Button
    private lateinit var numberRowButtons: List<Button>
    private lateinit var letterButtons: List<Pair<Button, Char>>
    private lateinit var liveInput: LiveHidEditText
    private lateinit var livePreviewText: TextView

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

        // Hidden 1px live EditText for streaming Android system keyboard keystrokes immediately
        liveInput = LiveHidEditText(context).apply {
            layoutParams = LayoutParams(1, 1)
            alpha = 0f
            isFocusable = true
            isFocusableInTouchMode = true
            onCommitText = { text ->
                listener?.onSendText(text)
                updateLivePreview(text)
            }
            onBackspace = {
                listener?.onKeyTap(activeModifiers, HidKeycodes.KEY_BACKSPACE)
                updateLivePreview("⌫")
            }
            onEnter = {
                listener?.onKeyTap(activeModifiers, HidKeycodes.KEY_ENTER)
                updateLivePreview("↵")
            }
        }
        addView(liveInput)

        val lettersCollector = mutableListOf<Pair<Button, Char>>()

        // Row 1: Esc, Fn (F1-F12), Quick Shortcuts, Live System Keyboard trigger
        addView(buildShortcutsRow())

        // Row 2: 1..0 - = Backspace (switches to F1..F12 Del when Fn is ON)
        addView(buildNumberFnRow())

        // Row 3: Tab + Q..P + [ ]
        addView(buildQwertyTopRow(lettersCollector))

        // Row 4: Shift + A..L + ; ' + Enter
        addView(buildQwertyMidRow(lettersCollector))

        // Row 5: Ctrl Win Alt + Z..M + , . /
        addView(buildQwertyBotRow(lettersCollector))

        // Row 6: AltGr (PL) + Space + Del + Arrows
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
        livePreviewText.text = "Na żywo: pisz na klawiaturze telefonu…"
    }

    private fun updateLivePreview(chunk: String) {
        val current = livePreviewText.tag as? String ?: ""
        val updated = (current + chunk).takeLast(18)
        livePreviewText.tag = updated
        livePreviewText.text = "Wysłano: $updated"
    }

    private fun buildShortcutsRow(): LinearLayout {
        val row = makeRow(weight = 0.85f)

        row.addView(makeKeyButton("Esc", weight = 0.9f) {
            tapWithModifiers(HidKeycodes.KEY_ESC)
        })

        fnButton = makeKeyButton("Fn", weight = 0.85f) {
            fnActive = !fnActive
            updateNumberRowLabels()
        }
        row.addView(fnButton)

        row.addView(makeKeyButton("Kopiuj", weight = 1.05f) {
            listener?.onKeyTap(HidKeycodes.MOD_LCTRL, HidKeycodes.KEY_C)
        })
        row.addView(makeKeyButton("Wklej", weight = 1.0f) {
            listener?.onKeyTap(HidKeycodes.MOD_LCTRL, HidKeycodes.KEY_V)
        })
        row.addView(makeKeyButton("Cofnij", weight = 1.0f) {
            listener?.onKeyTap(HidKeycodes.MOD_LCTRL, HidKeycodes.KEY_Z)
        })
        row.addView(makeKeyButton("Alt+Tab", weight = 1.15f) {
            listener?.onKeyTap(HidKeycodes.MOD_LALT, HidKeycodes.KEY_TAB)
        })
        row.addView(makeKeyButton("Pulpit", weight = 1.0f) {
            listener?.onKeyTap(HidKeycodes.MOD_LGUI, HidKeycodes.KEY_D)
        })
        row.addView(makeKeyButton("Alt+F4", weight = 1.05f) {
            listener?.onKeyTap(HidKeycodes.MOD_LALT, HidKeycodes.KEY_F4)
        })

        livePreviewText = TextView(context).apply {
            text = "Tryb natychmiastowy"
            textSize = 10f
            setTextColor(Color.parseColor("#8B98A9"))
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.8f).apply {
                marginEnd = dp(4)
            }
        }
        row.addView(livePreviewText)

        row.addView(makeKeyButton("⌨ Systemowa", primary = true, weight = 1.7f) {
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
        val shiftBtn = makeKeyButton("Shift", weight = 1.45f) {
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

        val ctrlBtn = makeKeyButton("Ctrl", weight = 1.15f) { toggleModifier(HidKeycodes.MOD_LCTRL) }
        modifierButtons[HidKeycodes.MOD_LCTRL] = ctrlBtn
        row.addView(ctrlBtn)

        val winBtn = makeKeyButton("Win", weight = 1.05f) { toggleModifier(HidKeycodes.MOD_LGUI) }
        modifierButtons[HidKeycodes.MOD_LGUI] = winBtn
        row.addView(winBtn)

        val altBtn = makeKeyButton("Alt", weight = 1.05f) { toggleModifier(HidKeycodes.MOD_LALT) }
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

        val altGrBtn = makeKeyButton("AltGr (PL)", weight = 1.6f) {
            toggleModifier(HidKeycodes.MOD_RALT)
        }
        modifierButtons[HidKeycodes.MOD_RALT] = altGrBtn
        row.addView(altGrBtn)

        row.addView(makeKeyButton("Spacja", weight = 4.6f) {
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
                if (active) Color.parseColor("#107C10") else Color.parseColor("#1E2530"),
                if (active) Color.parseColor("#66BB6A") else Color.parseColor("#344052")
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
            if (fnActive) Color.parseColor("#107C10") else Color.parseColor("#1E2530"),
            if (fnActive) Color.parseColor("#66BB6A") else Color.parseColor("#344052")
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

    private fun makeRow(weight: Float): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, weight).apply {
            bottomMargin = dp(4)
        }
    }

    private fun makeKeyButton(
        label: String,
        primary: Boolean = false,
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
        background = makeKeyDrawable(
            if (primary) Color.parseColor("#107C10") else Color.parseColor("#1E2530"),
            if (primary) Color.parseColor("#66BB6A") else Color.parseColor("#344052")
        )
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            marginEnd = dp(4)
        }
        setOnClickListener { onClick() }
    }

    private fun makeKeyDrawable(fillColor: Int, strokeColor: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(7).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /**
     * Custom invisible EditText that intercepts Android IME commits, Backspace, and Enter
     * immediately without buffering text, streaming every keystroke live over Bluetooth HID.
     */
    private class LiveHidEditText(context: Context) : AppCompatEditText(context) {
        var onCommitText: ((String) -> Unit)? = null
        var onBackspace: (() -> Unit)? = null
        var onEnter: (() -> Unit)? = null

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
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
}
