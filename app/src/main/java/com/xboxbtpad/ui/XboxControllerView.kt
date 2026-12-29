package com.xboxbtpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.xboxbtpad.hid.GamepadState
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Full-screen landscape multi-touch Xbox controller canvas.
 * Supports simultaneous thumbsticks, triggers, bumpers, D-Pad, and face buttons
 * with minimal input latency and optional haptic feedback.
 */
class XboxControllerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface OnStateChangeListener {
        fun onGamepadStateChanged(state: GamepadState)
    }

    var onStateChangeListener: OnStateChangeListener? = null
    var hapticsEnabled: Boolean = true
    var isConnected: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    // Geometry definitions recomputed in onSizeChanged
    private data class CircleButton(
        val bit: Int,
        val label: String,
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val accentColor: Int,
        val isGuide: Boolean = false
    ) {
        fun hitTest(x: Float, y: Float, slop: Float = 1.15f): Boolean =
            hypot((x - cx).toDouble(), (y - cy).toDouble()) <= radius * slop
    }

    private data class PillButton(
        val id: ControlId,
        val label: String,
        val rect: RectF,
        val accentColor: Int
    ) {
        fun hitTest(x: Float, y: Float): Boolean = rect.contains(x, y)
    }

    private data class StickArea(
        val cx: Float,
        val cy: Float,
        val outerRadius: Float,
        val knobRadius: Float
    ) {
        fun hitTest(x: Float, y: Float): Boolean =
            hypot((x - cx).toDouble(), (y - cy).toDouble()) <= outerRadius * 1.18f
    }

    private sealed class ControlId {
        data object LeftStick : ControlId()
        data object RightStick : ControlId()
        data object DPad : ControlId()
        data object LeftTrigger : ControlId()
        data object RightTrigger : ControlId()
        data class DigitalButton(val bit: Int) : ControlId()
    }

    private var leftStick = StickArea(0f, 0f, 1f, 1f)
    private var rightStick = StickArea(0f, 0f, 1f, 1f)
    private var dpadCenterX = 0f
    private var dpadCenterY = 0f
    private var dpadRadius = 1f

    private val circleButtons = mutableListOf<CircleButton>()
    private val pillButtons = mutableListOf<PillButton>()

    // Active pointer tracking
    private val pointerToControl = mutableMapOf<Int, ControlId>()
    private var leftStickPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var rightStickPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var dpadPointerId: Int = MotionEvent.INVALID_POINTER_ID

    // Live analog values
    private var leftX = 0f
    private var leftY = 0f
    private var rightX = 0f
    private var rightY = 0f
    private var dpadHat = GamepadState.HAT_CENTER

    private var currentState: GamepadState = GamepadState.NEUTRAL

    // Paints
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#181D24")
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#2A323D")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.WHITE
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.parseColor("#B8C2CC")
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.parseColor("#11151B"),
            Color.parseColor("#0B0E12"),
            Shader.TileMode.CLAMP
        )

        val unit = min(w / 22f, h / 10.5f)
        val marginX = w * 0.045f
        val topY = h * 0.04f

        // Shoulder pills: LT / RT on top, LB / RB right underneath
        val shoulderW = w * 0.20f
        val triggerH = unit * 1.45f
        val bumperH = unit * 1.15f
        val shoulderGap = unit * 0.35f

        pillButtons.clear()
        pillButtons.add(
            PillButton(
                id = ControlId.LeftTrigger,
                label = "LT",
                rect = RectF(marginX, topY, marginX + shoulderW, topY + triggerH),
                accentColor = Color.parseColor("#107C10")
            )
        )
        pillButtons.add(
            PillButton(
                id = ControlId.DigitalButton(GamepadState.BTN_LB),
                label = "LB",
                rect = RectF(
                    marginX,
                    topY + triggerH + shoulderGap,
                    marginX + shoulderW,
                    topY + triggerH + shoulderGap + bumperH
                ),
                accentColor = Color.parseColor("#2E86DE")
            )
        )
        pillButtons.add(
            PillButton(
                id = ControlId.RightTrigger,
                label = "RT",
                rect = RectF(w - marginX - shoulderW, topY, w - marginX, topY + triggerH),
                accentColor = Color.parseColor("#107C10")
            )
        )
        pillButtons.add(
            PillButton(
                id = ControlId.DigitalButton(GamepadState.BTN_RB),
                label = "RB",
                rect = RectF(
                    w - marginX - shoulderW,
                    topY + triggerH + shoulderGap,
                    w - marginX,
                    topY + triggerH + shoulderGap + bumperH
                ),
                accentColor = Color.parseColor("#2E86DE")
            )
        )

        // Left Stick (upper-left, classic Xbox ergonomic placement)
        val stickOuterR = unit * 2.35f
        val stickKnobR = unit * 1.05f
        leftStick = StickArea(
            cx = w * 0.165f,
            cy = h * 0.56f,
            outerRadius = stickOuterR,
            knobRadius = stickKnobR
        )

        // D-Pad (lower-left-center)
        dpadCenterX = w * 0.355f
        dpadCenterY = h * 0.72f
        dpadRadius = unit * 1.95f

        // Right Stick (lower-right-center)
        rightStick = StickArea(
            cx = w * 0.645f,
            cy = h * 0.72f,
            outerRadius = stickOuterR * 0.92f,
            knobRadius = stickKnobR * 0.92f
        )

        // ABXY Face Buttons (upper-right diamond)
        val abxyCenterX = w * 0.835f
        val abxyCenterY = h * 0.56f
        val abxySpread = unit * 1.75f
        val faceBtnR = unit * 0.98f

        circleButtons.clear()
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_A,
                label = "A",
                cx = abxyCenterX,
                cy = abxyCenterY + abxySpread,
                radius = faceBtnR,
                accentColor = Color.parseColor("#43B047")
            )
        )
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_B,
                label = "B",
                cx = abxyCenterX + abxySpread,
                cy = abxyCenterY,
                radius = faceBtnR,
                accentColor = Color.parseColor("#E53935")
            )
        )
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_X,
                label = "X",
                cx = abxyCenterX - abxySpread,
                cy = abxyCenterY,
                radius = faceBtnR,
                accentColor = Color.parseColor("#1E88E5")
            )
        )
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_Y,
                label = "Y",
                cx = abxyCenterX,
                cy = abxyCenterY - abxySpread,
                radius = faceBtnR,
                accentColor = Color.parseColor("#FBC02D")
            )
        )

        // Center cluster: View (Back), Xbox Guide, Menu (Start)
        val centerBtnY = h * 0.34f
        val smallBtnR = unit * 0.78f
        val guideBtnR = unit * 1.05f
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_VIEW,
                label = "VIEW",
                cx = w * 0.415f,
                cy = centerBtnY,
                radius = smallBtnR,
                accentColor = Color.parseColor("#546E7A")
            )
        )
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_GUIDE,
                label = "X",
                cx = w * 0.50f,
                cy = centerBtnY - unit * 0.35f,
                radius = guideBtnR,
                accentColor = Color.parseColor("#107C10"),
                isGuide = true
            )
        )
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_MENU,
                label = "MENU",
                cx = w * 0.585f,
                cy = centerBtnY,
                radius = smallBtnR,
                accentColor = Color.parseColor("#546E7A")
            )
        )

        // Dedicated L3 and R3 click buttons tucked cleanly near sticks
        val l3r3R = unit * 0.66f
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_L3,
                label = "L3",
                cx = w * 0.165f,
                cy = h * 0.89f,
                radius = l3r3R,
                accentColor = Color.parseColor("#607D8B")
            )
        )
        circleButtons.add(
            CircleButton(
                bit = GamepadState.BTN_R3,
                label = "R3",
                cx = w * 0.835f,
                cy = h * 0.89f,
                radius = l3r3R,
                accentColor = Color.parseColor("#607D8B")
            )
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Background
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle controller silhouette panel
        val panelRect = RectF(w * 0.02f, h * 0.015f, w * 0.98f, h * 0.985f)
        canvas.drawRoundRect(panelRect, 48f, 48f, bodyGlowPaint)
        strokePaint.color = Color.parseColor("#232A34")
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(panelRect, 48f, 48f, strokePaint)

        // Draw shoulder triggers & bumpers
        for (pill in pillButtons) {
            drawPillButton(canvas, pill)
        }

        // Draw analog sticks
        drawStick(canvas, leftStick, leftX, leftY, "LS")
        drawStick(canvas, rightStick, rightX, rightY, "RS")

        // Draw 8-way D-Pad
        drawDPad(canvas)

        // Draw circular buttons (ABXY, View, Guide, Menu, L3, R3)
        for (btn in circleButtons) {
            drawCircleButton(canvas, btn)
        }
    }

    private fun drawPillButton(canvas: Canvas, pill: PillButton) {
        val pressed = when (val id = pill.id) {
            ControlId.LeftTrigger -> currentState.leftTrigger > 0.05f
            ControlId.RightTrigger -> currentState.rightTrigger > 0.05f
            is ControlId.DigitalButton -> currentState.isPressed(id.bit)
            else -> false
        }
        val corner = pill.rect.height() * 0.45f
        fillPaint.color = if (pressed) pill.accentColor else Color.parseColor("#202630")
        canvas.drawRoundRect(pill.rect, corner, corner, fillPaint)

        strokePaint.color = if (pressed) Color.WHITE else Color.parseColor("#353F4D")
        strokePaint.strokeWidth = if (pressed) 4f else 2.5f
        canvas.drawRoundRect(pill.rect, corner, corner, strokePaint)

        textPaint.textSize = pill.rect.height() * 0.44f
        textPaint.color = if (pressed) Color.WHITE else Color.parseColor("#D5DCE4")
        val textY = pill.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(pill.label, pill.rect.centerX(), textY, textPaint)
    }

    private fun drawStick(canvas: Canvas, stick: StickArea, xVal: Float, yVal: Float, label: String) {
        val active = xVal != 0f || yVal != 0f

        // Outer socket
        fillPaint.color = Color.parseColor("#141920")
        canvas.drawCircle(stick.cx, stick.cy, stick.outerRadius, fillPaint)

        strokePaint.color = if (active) Color.parseColor("#107C10") else Color.parseColor("#313A47")
        strokePaint.strokeWidth = if (active) 5f else 3f
        canvas.drawCircle(stick.cx, stick.cy, stick.outerRadius, strokePaint)

        // Subtle crosshair guide
        strokePaint.color = Color.parseColor("#1F2630")
        strokePaint.strokeWidth = 2f
        canvas.drawLine(stick.cx - stick.outerRadius * 0.65f, stick.cy, stick.cx + stick.outerRadius * 0.65f, stick.cy, strokePaint)
        canvas.drawLine(stick.cx, stick.cy - stick.outerRadius * 0.65f, stick.cx, stick.cy + stick.outerRadius * 0.65f, strokePaint)

        // Thumbstick cap
        val maxTravel = stick.outerRadius - stick.knobRadius * 0.65f
        val knobX = stick.cx + xVal * maxTravel
        val knobY = stick.cy + yVal * maxTravel

        fillPaint.color = if (active) Color.parseColor("#2E3845") else Color.parseColor("#252D38")
        canvas.drawCircle(knobX, knobY, stick.knobRadius, fillPaint)

        // Concave inner ring
        fillPaint.color = Color.parseColor("#1B212A")
        canvas.drawCircle(knobX, knobY, stick.knobRadius * 0.72f, fillPaint)

        strokePaint.color = if (active) Color.parseColor("#4CAF50") else Color.parseColor("#495566")
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(knobX, knobY, stick.knobRadius, strokePaint)

        subTextPaint.textSize = stick.knobRadius * 0.52f
        val textY = knobY - (subTextPaint.descent() + subTextPaint.ascent()) / 2f
        canvas.drawText(label, knobX, textY, subTextPaint)
    }

    private fun drawDPad(canvas: Canvas) {
        val r = dpadRadius
        val arm = r * 0.34f

        // Dish background circle
        fillPaint.color = Color.parseColor("#141920")
        canvas.drawCircle(dpadCenterX, dpadCenterY, r * 1.06f, fillPaint)
        strokePaint.color = Color.parseColor("#2C3542")
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(dpadCenterX, dpadCenterY, r * 1.06f, strokePaint)

        val upPressed = dpadHat == GamepadState.HAT_UP || dpadHat == GamepadState.HAT_UP_LEFT || dpadHat == GamepadState.HAT_UP_RIGHT
        val downPressed = dpadHat == GamepadState.HAT_DOWN || dpadHat == GamepadState.HAT_DOWN_LEFT || dpadHat == GamepadState.HAT_DOWN_RIGHT
        val leftPressed = dpadHat == GamepadState.HAT_LEFT || dpadHat == GamepadState.HAT_UP_LEFT || dpadHat == GamepadState.HAT_DOWN_LEFT
        val rightPressed = dpadHat == GamepadState.HAT_RIGHT || dpadHat == GamepadState.HAT_UP_RIGHT || dpadHat == GamepadState.HAT_DOWN_RIGHT

        // Cross arms
        drawDPadArm(canvas, RectF(dpadCenterX - arm, dpadCenterY - r, dpadCenterX + arm, dpadCenterY - arm * 0.6f), upPressed)
        drawDPadArm(canvas, RectF(dpadCenterX - arm, dpadCenterY + arm * 0.6f, dpadCenterX + arm, dpadCenterY + r), downPressed)
        drawDPadArm(canvas, RectF(dpadCenterX - r, dpadCenterY - arm, dpadCenterX - arm * 0.6f, dpadCenterY + arm), leftPressed)
        drawDPadArm(canvas, RectF(dpadCenterX + arm * 0.6f, dpadCenterY - arm, dpadCenterX + r, dpadCenterY + arm), rightPressed)

        // Center hub
        fillPaint.color = Color.parseColor("#222933")
        canvas.drawCircle(dpadCenterX, dpadCenterY, arm * 0.95f, fillPaint)
    }

    private fun drawDPadArm(canvas: Canvas, rect: RectF, pressed: Boolean) {
        fillPaint.color = if (pressed) Color.parseColor("#107C10") else Color.parseColor("#262E3A")
        canvas.drawRoundRect(rect, 12f, 12f, fillPaint)
        strokePaint.color = if (pressed) Color.parseColor("#66BB6A") else Color.parseColor("#394454")
        strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(rect, 12f, 12f, strokePaint)
    }

    private fun drawCircleButton(canvas: Canvas, btn: CircleButton) {
        val pressed = currentState.isPressed(btn.bit)

        if (btn.isGuide) {
            fillPaint.color = when {
                pressed -> Color.parseColor("#2ECC71")
                isConnected -> Color.parseColor("#107C10")
                else -> Color.parseColor("#1E242D")
            }
            canvas.drawCircle(btn.cx, btn.cy, btn.radius, fillPaint)

            strokePaint.color = when {
                pressed -> Color.WHITE
                isConnected -> Color.parseColor("#66BB6A")
                else -> Color.parseColor("#3A4452")
            }
            strokePaint.strokeWidth = 4f
            canvas.drawCircle(btn.cx, btn.cy, btn.radius, strokePaint)

            textPaint.textSize = btn.radius * 0.95f
            textPaint.color = if (isConnected || pressed) Color.WHITE else Color.parseColor("#7D8A99")
            val textY = btn.cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText("X", btn.cx, textY, textPaint)
            return
        }

        // Standard face / small buttons
        fillPaint.color = if (pressed) btn.accentColor else Color.parseColor("#202630")
        canvas.drawCircle(btn.cx, btn.cy, btn.radius, fillPaint)

        strokePaint.color = if (pressed) Color.WHITE else btn.accentColor
        strokePaint.strokeWidth = if (pressed) 4.5f else 3.5f
        canvas.drawCircle(btn.cx, btn.cy, btn.radius, strokePaint)

        val isLongLabel = btn.label.length > 2
        textPaint.textSize = if (isLongLabel) btn.radius * 0.44f else btn.radius * 0.85f
        textPaint.color = if (pressed) Color.WHITE else btn.accentColor
        val textY = btn.cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(btn.label, btn.cx, textY, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                handlePointerDown(pointerId, x, y)
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    handlePointerMove(pointerId, x, y)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                handlePointerUp(pointerId)
            }

            MotionEvent.ACTION_CANCEL -> {
                resetAllInputs()
            }
        }
        return true
    }

    private fun handlePointerDown(pointerId: Int, x: Float, y: Float) {
        // 1. Check shoulder pills
        for (pill in pillButtons) {
            if (pill.hitTest(x, y)) {
                pointerToControl[pointerId] = pill.id
                triggerHaptic()
                recomputeAndDispatch()
                return
            }
        }

        // 2. Check circular buttons
        for (btn in circleButtons) {
            if (btn.hitTest(x, y)) {
                pointerToControl[pointerId] = ControlId.DigitalButton(btn.bit)
                triggerHaptic()
                recomputeAndDispatch()
                return
            }
        }

        // 3. Check Left Stick
        if (leftStickPointerId == MotionEvent.INVALID_POINTER_ID && leftStick.hitTest(x, y)) {
            leftStickPointerId = pointerId
            pointerToControl[pointerId] = ControlId.LeftStick
            updateStickFromTouch(leftStick, x, y, isLeft = true)
            recomputeAndDispatch()
            return
        }

        // 4. Check Right Stick
        if (rightStickPointerId == MotionEvent.INVALID_POINTER_ID && rightStick.hitTest(x, y)) {
            rightStickPointerId = pointerId
            pointerToControl[pointerId] = ControlId.RightStick
            updateStickFromTouch(rightStick, x, y, isLeft = false)
            recomputeAndDispatch()
            return
        }

        // 5. Check D-Pad
        if (dpadPointerId == MotionEvent.INVALID_POINTER_ID &&
            hypot((x - dpadCenterX).toDouble(), (y - dpadCenterY).toDouble()) <= dpadRadius * 1.25f
        ) {
            dpadPointerId = pointerId
            pointerToControl[pointerId] = ControlId.DPad
            updateDPadFromTouch(x, y)
            triggerHaptic()
            recomputeAndDispatch()
        }
    }

    private fun handlePointerMove(pointerId: Int, x: Float, y: Float) {
        when (pointerToControl[pointerId]) {
            ControlId.LeftStick -> {
                updateStickFromTouch(leftStick, x, y, isLeft = true)
                recomputeAndDispatch()
            }
            ControlId.RightStick -> {
                updateStickFromTouch(rightStick, x, y, isLeft = false)
                recomputeAndDispatch()
            }
            ControlId.DPad -> {
                val oldHat = dpadHat
                updateDPadFromTouch(x, y)
                if (dpadHat != oldHat && dpadHat != GamepadState.HAT_CENTER) {
                    triggerHaptic()
                }
                recomputeAndDispatch()
            }
            else -> Unit
        }
    }

    private fun handlePointerUp(pointerId: Int) {
        val control = pointerToControl.remove(pointerId) ?: return
        when (control) {
            ControlId.LeftStick -> {
                if (leftStickPointerId == pointerId) {
                    leftStickPointerId = MotionEvent.INVALID_POINTER_ID
                    leftX = 0f
                    leftY = 0f
                }
            }
            ControlId.RightStick -> {
                if (rightStickPointerId == pointerId) {
                    rightStickPointerId = MotionEvent.INVALID_POINTER_ID
                    rightX = 0f
                    rightY = 0f
                }
            }
            ControlId.DPad -> {
                if (dpadPointerId == pointerId) {
                    dpadPointerId = MotionEvent.INVALID_POINTER_ID
                    dpadHat = GamepadState.HAT_CENTER
                }
            }
            else -> Unit
        }
        recomputeAndDispatch()
    }

    fun resetAllInputs() {
        pointerToControl.clear()
        leftStickPointerId = MotionEvent.INVALID_POINTER_ID
        rightStickPointerId = MotionEvent.INVALID_POINTER_ID
        dpadPointerId = MotionEvent.INVALID_POINTER_ID
        leftX = 0f
        leftY = 0f
        rightX = 0f
        rightY = 0f
        dpadHat = GamepadState.HAT_CENTER
        recomputeAndDispatch()
    }

    private fun updateStickFromTouch(stick: StickArea, x: Float, y: Float, isLeft: Boolean) {
        val maxTravel = (stick.outerRadius - stick.knobRadius * 0.65f).coerceAtLeast(1f)
        val dx = x - stick.cx
        val dy = y - stick.cy
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

        val normDist = (dist / maxTravel).coerceIn(0f, 1f)
        val outX: Float
        val outY: Float
        if (normDist < STICK_DEADZONE) {
            outX = 0f
            outY = 0f
        } else {
            val scaled = (normDist - STICK_DEADZONE) / (1f - STICK_DEADZONE)
            outX = (dx / dist) * scaled
            outY = (dy / dist) * scaled
        }

        if (isLeft) {
            leftX = outX.coerceIn(-1f, 1f)
            leftY = outY.coerceIn(-1f, 1f)
        } else {
            rightX = outX.coerceIn(-1f, 1f)
            rightY = outY.coerceIn(-1f, 1f)
        }
    }

    private fun updateDPadFromTouch(x: Float, y: Float) {
        val dx = x - dpadCenterX
        val dy = y - dpadCenterY
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (dist < dpadRadius * 0.18f) {
            dpadHat = GamepadState.HAT_CENTER
            return
        }
        // Angle in degrees where 0 = Up, 90 = Right, 180 = Down, 270 = Left
        var angleDeg = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble()))
        if (angleDeg < 0) angleDeg += 360.0

        dpadHat = when {
            angleDeg < 22.5 || angleDeg >= 337.5 -> GamepadState.HAT_UP
            angleDeg < 67.5 -> GamepadState.HAT_UP_RIGHT
            angleDeg < 112.5 -> GamepadState.HAT_RIGHT
            angleDeg < 157.5 -> GamepadState.HAT_DOWN_RIGHT
            angleDeg < 202.5 -> GamepadState.HAT_DOWN
            angleDeg < 247.5 -> GamepadState.HAT_DOWN_LEFT
            angleDeg < 292.5 -> GamepadState.HAT_LEFT
            else -> GamepadState.HAT_UP_LEFT
        }
    }

    private fun recomputeAndDispatch() {
        var mask = 0
        var lt = 0f
        var rt = 0f

        for (control in pointerToControl.values) {
            when (control) {
                ControlId.LeftTrigger -> lt = 1f
                ControlId.RightTrigger -> rt = 1f
                is ControlId.DigitalButton -> mask = mask or control.bit
                else -> Unit
            }
        }

        val nextState = GamepadState(
            leftX = leftX,
            leftY = leftY,
            rightX = rightX,
            rightY = rightY,
            leftTrigger = lt,
            rightTrigger = rt,
            dpadHat = dpadHat,
            buttonsMask = mask
        )

        if (nextState != currentState) {
            currentState = nextState
            invalidate()
            onStateChangeListener?.onGamepadStateChanged(nextState)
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
                v.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
            // Ignore vibration permission/hardware errors
        }
    }

    companion object {
        private const val STICK_DEADZONE = 0.06f
    }
}
