package com.xboxbtpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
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
import com.xboxbtpad.R
import com.xboxbtpad.hid.GamepadState
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Full-screen landscape multi-touch Xbox controller canvas with a built-in
 * Layout Edit Mode (drag any button/stick/D-pad anywhere + resize + save/reset).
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
    var onEditSelectionChanged: ((label: String?) -> Unit)? = null
    var hapticsEnabled: Boolean = true

    var isConnected: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var isEditMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value) {
                    resetAllInputs()
                } else {
                    selectedEditKey = null
                    draggingEditKey = null
                    onEditSelectionChanged?.invoke(null)
                }
                invalidate()
            }
        }

    data class ControlTransform(
        var normX: Float,
        var normY: Float,
        var scale: Float = 1f
    )

    private val defaultTransforms = mutableMapOf<String, ControlTransform>()
    private val customTransforms = mutableMapOf<String, ControlTransform>()

    private var selectedEditKey: String? = null
    private var draggingEditKey: String? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var viewW = 0f
    private var viewH = 0f

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private data class CircleButton(
        val key: String,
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
        val key: String,
        val id: ControlId,
        val label: String,
        val rect: RectF,
        val accentColor: Int
    ) {
        fun hitTest(x: Float, y: Float): Boolean = rect.contains(x, y)
    }

    private data class StickArea(
        val key: String,
        val label: String,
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

    private var leftStick = StickArea(KEY_LS, "LS", 0f, 0f, 1f, 1f)
    private var rightStick = StickArea(KEY_RS, "RS", 0f, 0f, 1f, 1f)
    private var dpadCenterX = 0f
    private var dpadCenterY = 0f
    private var dpadRadius = 1f

    private val circleButtons = mutableListOf<CircleButton>()
    private val pillButtons = mutableListOf<PillButton>()

    // Active pointer tracking (play mode)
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
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#223042")
        strokeWidth = 1.5f
    }
    private val editOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#66BB6A")
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val editSelectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#FFCA28")
    }
    private val editBannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.parseColor("#FFCA28")
        textSize = 30f
    }

    init {
        initDefaultTransforms()
    }

    private fun initDefaultTransforms() {
        defaultTransforms.clear()
        defaultTransforms[KEY_LT] = ControlTransform(0.145f, 0.095f, 1f)
        defaultTransforms[KEY_LB] = ControlTransform(0.145f, 0.235f, 1f)
        defaultTransforms[KEY_RT] = ControlTransform(0.855f, 0.095f, 1f)
        defaultTransforms[KEY_RB] = ControlTransform(0.855f, 0.235f, 1f)

        defaultTransforms[KEY_LS] = ControlTransform(0.165f, 0.56f, 1f)
        defaultTransforms[KEY_DPAD] = ControlTransform(0.355f, 0.73f, 1f)
        // Right stick shifted noticeably left for comfortable spacing from A/X
        defaultTransforms[KEY_RS] = ControlTransform(0.595f, 0.73f, 1f)

        // Y & A closer to vertical center so Y has generous clearance below RB
        defaultTransforms[KEY_A] = ControlTransform(0.835f, 0.715f, 1f)
        defaultTransforms[KEY_B] = ControlTransform(0.912f, 0.575f, 1f)
        defaultTransforms[KEY_X] = ControlTransform(0.758f, 0.575f, 1f)
        defaultTransforms[KEY_Y] = ControlTransform(0.835f, 0.435f, 1f)

        defaultTransforms[KEY_VIEW] = ControlTransform(0.415f, 0.34f, 1f)
        defaultTransforms[KEY_GUIDE] = ControlTransform(0.50f, 0.305f, 1f)
        defaultTransforms[KEY_MENU] = ControlTransform(0.585f, 0.34f, 1f)

        defaultTransforms[KEY_L3] = ControlTransform(0.165f, 0.90f, 1f)
        defaultTransforms[KEY_R3] = ControlTransform(0.835f, 0.90f, 1f)
    }

    private fun getTransform(key: String): ControlTransform {
        return customTransforms[key]
            ?: defaultTransforms[key]
            ?: ControlTransform(0.5f, 0.5f, 1f)
    }

    fun adjustSelectedScale(delta: Float) {
        val key = selectedEditKey ?: return
        val base = getTransform(key)
        val nextScale = (base.scale + delta).coerceIn(MIN_SCALE, MAX_SCALE)
        customTransforms[key] = ControlTransform(base.normX, base.normY, nextScale)
        rebuildGeometry()
        invalidate()
    }

    fun resetCustomLayout() {
        customTransforms.clear()
        selectedEditKey = null
        draggingEditKey = null
        onEditSelectionChanged?.invoke(null)
        rebuildGeometry()
        invalidate()
    }

    fun exportLayoutJson(): String {
        val root = JSONObject()
        for ((key, tf) in customTransforms) {
            val obj = JSONObject()
            obj.put("x", tf.normX.toDouble())
            obj.put("y", tf.normY.toDouble())
            obj.put("s", tf.scale.toDouble())
            root.put(key, obj)
        }
        return root.toString()
    }

    fun importLayoutJson(json: String?) {
        customTransforms.clear()
        if (!json.isNullOrBlank()) {
            try {
                val root = JSONObject(json)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = root.optJSONObject(key) ?: continue
                    val x = obj.optDouble("x", 0.5).toFloat().coerceIn(0.03f, 0.97f)
                    val y = obj.optDouble("y", 0.5).toFloat().coerceIn(0.04f, 0.96f)
                    val s = obj.optDouble("s", 1.0).toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
                    customTransforms[key] = ControlTransform(x, y, s)
                }
            } catch (_: Exception) {
                customTransforms.clear()
            }
        }
        rebuildGeometry()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        viewW = w.toFloat()
        viewH = h.toFloat()

        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, viewH,
            Color.parseColor("#11151B"),
            Color.parseColor("#0B0E12"),
            Shader.TileMode.CLAMP
        )
        rebuildGeometry()
    }

    private fun rebuildGeometry() {
        val w = viewW
        val h = viewH
        if (w <= 0f || h <= 0f) return

        val unit = min(w / 22f, h / 10.5f)
        val baseShoulderW = w * 0.20f
        val baseTriggerH = unit * 1.45f
        val baseBumperH = unit * 1.15f

        pillButtons.clear()
        addPill(KEY_LT, ControlId.LeftTrigger, "LT", baseShoulderW, baseTriggerH, Color.parseColor("#107C10"))
        addPill(KEY_LB, ControlId.DigitalButton(GamepadState.BTN_LB), "LB", baseShoulderW, baseBumperH, Color.parseColor("#2E86DE"))
        addPill(KEY_RT, ControlId.RightTrigger, "RT", baseShoulderW, baseTriggerH, Color.parseColor("#107C10"))
        addPill(KEY_RB, ControlId.DigitalButton(GamepadState.BTN_RB), "RB", baseShoulderW, baseBumperH, Color.parseColor("#2E86DE"))

        val baseStickOuterR = unit * 2.35f
        val baseStickKnobR = unit * 1.05f

        val lsTf = getTransform(KEY_LS)
        leftStick = StickArea(
            key = KEY_LS,
            label = "LS",
            cx = lsTf.normX * w,
            cy = lsTf.normY * h,
            outerRadius = baseStickOuterR * lsTf.scale,
            knobRadius = baseStickKnobR * lsTf.scale
        )

        val rsTf = getTransform(KEY_RS)
        rightStick = StickArea(
            key = KEY_RS,
            label = "RS",
            cx = rsTf.normX * w,
            cy = rsTf.normY * h,
            outerRadius = baseStickOuterR * 0.92f * rsTf.scale,
            knobRadius = baseStickKnobR * 0.92f * rsTf.scale
        )

        val dpadTf = getTransform(KEY_DPAD)
        dpadCenterX = dpadTf.normX * w
        dpadCenterY = dpadTf.normY * h
        dpadRadius = unit * 1.95f * dpadTf.scale

        val faceBtnR = unit * 0.98f
        val smallBtnR = unit * 0.78f
        val guideBtnR = unit * 1.05f
        val l3r3R = unit * 0.66f

        circleButtons.clear()
        addCircle(KEY_A, GamepadState.BTN_A, "A", faceBtnR, Color.parseColor("#43B047"))
        addCircle(KEY_B, GamepadState.BTN_B, "B", faceBtnR, Color.parseColor("#E53935"))
        addCircle(KEY_X, GamepadState.BTN_X, "X", faceBtnR, Color.parseColor("#1E88E5"))
        addCircle(KEY_Y, GamepadState.BTN_Y, "Y", faceBtnR, Color.parseColor("#FBC02D"))

        addCircle(KEY_VIEW, GamepadState.BTN_VIEW, "VIEW", smallBtnR, Color.parseColor("#546E7A"))
        addCircle(KEY_GUIDE, GamepadState.BTN_GUIDE, "X", guideBtnR, Color.parseColor("#107C10"), isGuide = true)
        addCircle(KEY_MENU, GamepadState.BTN_MENU, "MENU", smallBtnR, Color.parseColor("#546E7A"))

        addCircle(KEY_L3, GamepadState.BTN_L3, "L3", l3r3R, Color.parseColor("#607D8B"))
        addCircle(KEY_R3, GamepadState.BTN_R3, "R3", l3r3R, Color.parseColor("#607D8B"))
    }

    private fun addPill(
        key: String,
        id: ControlId,
        label: String,
        baseW: Float,
        baseH: Float,
        accentColor: Int
    ) {
        val tf = getTransform(key)
        val cx = tf.normX * viewW
        val cy = tf.normY * viewH
        val halfW = (baseW * tf.scale) / 2f
        val halfH = (baseH * tf.scale) / 2f
        pillButtons.add(
            PillButton(
                key = key,
                id = id,
                label = label,
                rect = RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH),
                accentColor = accentColor
            )
        )
    }

    private fun addCircle(
        key: String,
        bit: Int,
        label: String,
        baseR: Float,
        accentColor: Int,
        isGuide: Boolean = false
    ) {
        val tf = getTransform(key)
        circleButtons.add(
            CircleButton(
                key = key,
                bit = bit,
                label = label,
                cx = tf.normX * viewW,
                cy = tf.normY * viewH,
                radius = baseR * tf.scale,
                accentColor = accentColor,
                isGuide = isGuide
            )
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val panelRect = RectF(w * 0.02f, h * 0.015f, w * 0.98f, h * 0.985f)
        canvas.drawRoundRect(panelRect, 48f, 48f, bodyGlowPaint)
        strokePaint.color = if (isEditMode) Color.parseColor("#2D4F34") else Color.parseColor("#232A34")
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(panelRect, 48f, 48f, strokePaint)

        if (isEditMode) {
            drawEditGrid(canvas, w, h)
        }

        for (pill in pillButtons) {
            drawPillButton(canvas, pill)
            if (isEditMode) {
                val pad = 8f
                val outline = RectF(pill.rect.left - pad, pill.rect.top - pad, pill.rect.right + pad, pill.rect.bottom + pad)
                val p = if (pill.key == selectedEditKey) editSelectedPaint else editOutlinePaint
                canvas.drawRoundRect(outline, 18f, 18f, p)
            }
        }

        drawStick(canvas, leftStick, leftX, leftY, "LS")
        drawStick(canvas, rightStick, rightX, rightY, "RS")
        if (isEditMode) {
            canvas.drawCircle(
                leftStick.cx, leftStick.cy, leftStick.outerRadius + 10f,
                if (KEY_LS == selectedEditKey) editSelectedPaint else editOutlinePaint
            )
            canvas.drawCircle(
                rightStick.cx, rightStick.cy, rightStick.outerRadius + 10f,
                if (KEY_RS == selectedEditKey) editSelectedPaint else editOutlinePaint
            )
        }

        drawDPad(canvas)
        if (isEditMode) {
            canvas.drawCircle(
                dpadCenterX, dpadCenterY, dpadRadius * 1.12f,
                if (KEY_DPAD == selectedEditKey) editSelectedPaint else editOutlinePaint
            )
        }

        for (btn in circleButtons) {
            drawCircleButton(canvas, btn)
            if (isEditMode) {
                canvas.drawCircle(
                    btn.cx, btn.cy, btn.radius + 9f,
                    if (btn.key == selectedEditKey) editSelectedPaint else editOutlinePaint
                )
            }
        }

        if (isEditMode) {
            canvas.drawText(
                context.getString(R.string.edit_banner),
                w / 2f,
                h - 18f,
                editBannerPaint
            )
        }
    }

    private fun drawEditGrid(canvas: Canvas, w: Float, h: Float) {
        val cols = 12
        val rows = 6
        for (i in 1 until cols) {
            val x = w * i / cols
            canvas.drawLine(x, 0f, x, h, gridPaint)
        }
        for (j in 1 until rows) {
            val y = h * j / rows
            canvas.drawLine(0f, y, w, y, gridPaint)
        }
    }

    private fun drawPillButton(canvas: Canvas, pill: PillButton) {
        val pressed = !isEditMode && when (val id = pill.id) {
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
        val active = !isEditMode && (xVal != 0f || yVal != 0f)

        fillPaint.color = Color.parseColor("#141920")
        canvas.drawCircle(stick.cx, stick.cy, stick.outerRadius, fillPaint)

        strokePaint.color = if (active) Color.parseColor("#107C10") else Color.parseColor("#313A47")
        strokePaint.strokeWidth = if (active) 5f else 3f
        canvas.drawCircle(stick.cx, stick.cy, stick.outerRadius, strokePaint)

        strokePaint.color = Color.parseColor("#1F2630")
        strokePaint.strokeWidth = 2f
        canvas.drawLine(stick.cx - stick.outerRadius * 0.65f, stick.cy, stick.cx + stick.outerRadius * 0.65f, stick.cy, strokePaint)
        canvas.drawLine(stick.cx, stick.cy - stick.outerRadius * 0.65f, stick.cx, stick.cy + stick.outerRadius * 0.65f, strokePaint)

        val maxTravel = stick.outerRadius - stick.knobRadius * 0.65f
        val knobX = stick.cx + xVal * maxTravel
        val knobY = stick.cy + yVal * maxTravel

        fillPaint.color = if (active) Color.parseColor("#2E3845") else Color.parseColor("#252D38")
        canvas.drawCircle(knobX, knobY, stick.knobRadius, fillPaint)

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

        fillPaint.color = Color.parseColor("#141920")
        canvas.drawCircle(dpadCenterX, dpadCenterY, r * 1.06f, fillPaint)
        strokePaint.color = Color.parseColor("#2C3542")
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(dpadCenterX, dpadCenterY, r * 1.06f, strokePaint)

        val upPressed = !isEditMode && (dpadHat == GamepadState.HAT_UP || dpadHat == GamepadState.HAT_UP_LEFT || dpadHat == GamepadState.HAT_UP_RIGHT)
        val downPressed = !isEditMode && (dpadHat == GamepadState.HAT_DOWN || dpadHat == GamepadState.HAT_DOWN_LEFT || dpadHat == GamepadState.HAT_DOWN_RIGHT)
        val leftPressed = !isEditMode && (dpadHat == GamepadState.HAT_LEFT || dpadHat == GamepadState.HAT_UP_LEFT || dpadHat == GamepadState.HAT_DOWN_LEFT)
        val rightPressed = !isEditMode && (dpadHat == GamepadState.HAT_RIGHT || dpadHat == GamepadState.HAT_UP_RIGHT || dpadHat == GamepadState.HAT_DOWN_RIGHT)

        drawDPadArm(canvas, RectF(dpadCenterX - arm, dpadCenterY - r, dpadCenterX + arm, dpadCenterY - arm * 0.6f), upPressed)
        drawDPadArm(canvas, RectF(dpadCenterX - arm, dpadCenterY + arm * 0.6f, dpadCenterX + arm, dpadCenterY + r), downPressed)
        drawDPadArm(canvas, RectF(dpadCenterX - r, dpadCenterY - arm, dpadCenterX - arm * 0.6f, dpadCenterY + arm), leftPressed)
        drawDPadArm(canvas, RectF(dpadCenterX + arm * 0.6f, dpadCenterY - arm, dpadCenterX + r, dpadCenterY + arm), rightPressed)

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
        val pressed = !isEditMode && currentState.isPressed(btn.bit)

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
        if (isEditMode) {
            return handleEditTouch(event)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                handlePointerDown(pointerId, event.getX(idx), event.getY(idx))
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    handlePointerMove(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                handlePointerUp(event.getPointerId(idx))
            }

            MotionEvent.ACTION_CANCEL -> {
                resetAllInputs()
            }
        }
        return true
    }

    private fun handleEditTouch(event: MotionEvent): Boolean {
        if (viewW <= 0f || viewH <= 0f) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findEditableControlAt(event.x, event.y)
                if (hit != null) {
                    val (key, label, cx, cy) = hit
                    selectedEditKey = key
                    draggingEditKey = key
                    dragOffsetX = event.x - cx
                    dragOffsetY = event.y - cy
                    onEditSelectionChanged?.invoke(label)
                    invalidate()
                } else {
                    selectedEditKey = null
                    draggingEditKey = null
                    onEditSelectionChanged?.invoke(null)
                    invalidate()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val key = draggingEditKey ?: return true
                val newCx = (event.x - dragOffsetX).coerceIn(viewW * 0.03f, viewW * 0.97f)
                val newCy = (event.y - dragOffsetY).coerceIn(viewH * 0.025f, viewH * 0.975f)
                val cur = getTransform(key)
                customTransforms[key] = ControlTransform(newCx / viewW, newCy / viewH, cur.scale)
                rebuildGeometry()
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingEditKey = null
            }
        }
        return true
    }

    private data class EditableHit(val key: String, val label: String, val cx: Float, val cy: Float)

    private fun findEditableControlAt(x: Float, y: Float): EditableHit? {
        for (btn in circleButtons) {
            if (btn.hitTest(x, y, slop = 1.2f)) {
                val label = if (btn.isGuide) "Xbox" else btn.label
                return EditableHit(btn.key, label, btn.cx, btn.cy)
            }
        }
        for (pill in pillButtons) {
            if (pill.hitTest(x, y)) {
                return EditableHit(pill.key, pill.label, pill.rect.centerX(), pill.rect.centerY())
            }
        }
        if (leftStick.hitTest(x, y)) {
            return EditableHit(KEY_LS, "Lewa gałka", leftStick.cx, leftStick.cy)
        }
        if (rightStick.hitTest(x, y)) {
            return EditableHit(KEY_RS, "Prawa gałka", rightStick.cx, rightStick.cy)
        }
        if (hypot((x - dpadCenterX).toDouble(), (y - dpadCenterY).toDouble()) <= dpadRadius * 1.25f) {
            return EditableHit(KEY_DPAD, "D-Pad", dpadCenterX, dpadCenterY)
        }
        return null
    }

    private fun handlePointerDown(pointerId: Int, x: Float, y: Float) {
        for (pill in pillButtons) {
            if (pill.hitTest(x, y)) {
                pointerToControl[pointerId] = pill.id
                triggerHaptic()
                recomputeAndDispatch()
                return
            }
        }

        for (btn in circleButtons) {
            if (btn.hitTest(x, y)) {
                pointerToControl[pointerId] = ControlId.DigitalButton(btn.bit)
                triggerHaptic()
                recomputeAndDispatch()
                return
            }
        }

        if (leftStickPointerId == MotionEvent.INVALID_POINTER_ID && leftStick.hitTest(x, y)) {
            leftStickPointerId = pointerId
            pointerToControl[pointerId] = ControlId.LeftStick
            updateStickFromTouch(leftStick, x, y, isLeft = true)
            recomputeAndDispatch()
            return
        }

        if (rightStickPointerId == MotionEvent.INVALID_POINTER_ID && rightStick.hitTest(x, y)) {
            rightStickPointerId = pointerId
            pointerToControl[pointerId] = ControlId.RightStick
            updateStickFromTouch(rightStick, x, y, isLeft = false)
            recomputeAndDispatch()
            return
        }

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
        private const val MIN_SCALE = 0.65f
        private const val MAX_SCALE = 1.65f

        const val KEY_LT = "LT"
        const val KEY_LB = "LB"
        const val KEY_RT = "RT"
        const val KEY_RB = "RB"
        const val KEY_LS = "LS"
        const val KEY_RS = "RS"
        const val KEY_DPAD = "DPAD"
        const val KEY_A = "A"
        const val KEY_B = "B"
        const val KEY_X = "X"
        const val KEY_Y = "Y"
        const val KEY_VIEW = "VIEW"
        const val KEY_GUIDE = "GUIDE"
        const val KEY_MENU = "MENU"
        const val KEY_L3 = "L3"
        const val KEY_R3 = "R3"
    }
}
