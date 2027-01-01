package com.xboxbtpad.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import com.xboxbtpad.R
import com.xboxbtpad.hid.HidKeycodes

/**
 * Minimal Portrait Mouse + Keyboard combo mode:
 *  - Top bar with ONLY a Back button (and compact ⌨ reopen button)
 *  - Upper half: pure Touchpad [MouseTouchpadView]
 *  - Lower half: Android system keyboard streaming keystrokes live over Bluetooth HID
 */
class PortraitMouseKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onBackClicked()
        fun onMouseMove(buttons: Int, dx: Int, dy: Int, wheel: Int)
        fun onMouseClick(buttonBit: Int)
        fun onKeyTap(modifiers: Int, keycode: Int)
        fun onSendText(text: String)
    }

    var listener: Listener? = null

    private val touchpadView: MouseTouchpadView
    private val liveInput: LiveHidEditText

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#0F1216"))

        liveInput = LiveHidEditText(context).apply {
            layoutParams = LayoutParams(1, 1)
            alpha = 0f
            isFocusable = true
            isFocusableInTouchMode = true
            onCommitText = { text -> listener?.onSendText(text) }
            onBackspace = { listener?.onKeyTap(HidKeycodes.MOD_NONE, HidKeycodes.KEY_BACKSPACE) }
            onEnter = { listener?.onKeyTap(HidKeycodes.MOD_NONE, HidKeycodes.KEY_ENTER) }
            onDoneAction = { hideSystemKeyboard() }
        }
        addView(liveInput)

        // Minimal header: Back button on left, ⌨ button on right
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#151A22"))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(44))
        }

        val btnBack = makeSmallButton(context.getString(R.string.btn_back), primary = true) {
            hideSystemKeyboard()
            listener?.onBackClicked()
        }
        header.addView(btnBack, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)))

        // Spacer
        header.addView(View(context), LayoutParams(0, 1, 1f))

        val btnShowKb = makeSmallButton("⌨", primary = false) {
            showSystemKeyboard()
        }
        header.addView(btnShowKb, LayoutParams(dp(38), dp(32)))
        addView(header)

        // Upper area: pure touchpad filling all space above the system keyboard
        touchpadView = MouseTouchpadView(context).apply {
            touchpadOnly = true
            listener = object : MouseTouchpadView.Listener {
                override fun onMouseMove(buttons: Int, dx: Int, dy: Int, wheel: Int) {
                    this@PortraitMouseKeyboardView.listener?.onMouseMove(buttons, dx, dy, wheel)
                }

                override fun onMouseClick(buttonBit: Int) {
                    this@PortraitMouseKeyboardView.listener?.onMouseClick(buttonBit)
                }
            }
        }
        addView(touchpadView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun showSystemKeyboard() {
        postDelayed({
            liveInput.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(liveInput, InputMethodManager.SHOW_IMPLICIT)
        }, 180L)
    }

    fun hideSystemKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(liveInput.windowToken, 0)
        liveInput.clearFocus()
    }

    fun resetAllInputs() {
        touchpadView.resetAllInputs()
    }

    private fun makeSmallButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            setTextColor(if (primary) Color.WHITE else Color.parseColor("#E6EDF3"))
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), dp(2), dp(10), dp(2))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7).toFloat()
                setColor(if (primary) Color.parseColor("#107C10") else Color.parseColor("#1E2530"))
                setStroke(dp(1), if (primary) Color.parseColor("#66BB6A") else Color.parseColor("#344052"))
            }
            setOnClickListener { onClick() }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
