package com.xboxbtpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.xboxbtpad.R
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Laptop-style Bluetooth HID Touchpad view:
 *  - 1-finger drag: move cursor (with smooth acceleration)
 *  - 1-finger tap: Left Click
 *  - 2-finger tap: Right Click
 *  - 2-finger vertical drag: Scroll Wheel
 *  - Optional bottom LPM / ŚPM / PPM buttons (hidden when [touchpadOnly] is true)
 */
class MouseTouchpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onMouseMove(buttons: Int, dx: Int, dy: Int, wheel: Int)
        fun onMouseClick(buttonBit: Int)
    }

    var listener: Listener? = null

    var touchpadOnly: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                recomputeRects(width, height)
                invalidate()
            }
        }

    private val padRect = RectF()
    private val leftBtnRect = RectF()
    private val midBtnRect = RectF()
    private val rightBtnRect = RectF()

    private val buttonPointers = mutableMapOf<Int, Int>()
    private val padPointers = mutableMapOf<Int, Pair<Float, Float>>()

    private var activeButtonsMask = 0
    private var padDownTimeMs = 0L
    private var padMaxPointers = 0
    private var padTotalDistance = 0f
    private var accumX = 0f
    private var accumY = 0f
    private var accumScroll = 0f
    private var lastTouchX = -1f
    private var lastTouchY = -1f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F1216")
        style = Paint.Style.FILL
    }
    private val padFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#171C24")
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.parseColor("#2B3442")
    }
    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val touchGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44107C10")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.parseColor("#D5DCE4")
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#5C6B7E")
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeRects(w, h)
    }

    private fun recomputeRects(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val margin = 14f
        if (touchpadOnly) {
            padRect.set(margin, margin, w - margin, h - margin)
            leftBtnRect.setEmpty()
            midBtnRect.setEmpty()
            rightBtnRect.setEmpty()
            return
        }

        val gap = 12f
        val btnHeight = (h * 0.21f).coerceIn(72f, 120f)
        padRect.set(margin, margin, w - margin, h - btnHeight - margin - gap)

        val btnTop = padRect.bottom + gap
        val btnBottom = h - margin
        val totalW = w - margin * 2 - gap * 2
        val leftW = totalW * 0.41f
        val midW = totalW * 0.18f

        leftBtnRect.set(margin, btnTop, margin + leftW, btnBottom)
        midBtnRect.set(leftBtnRect.right + gap, btnTop, leftBtnRect.right + gap + midW, btnBottom)
        rightBtnRect.set(midBtnRect.right + gap, btnTop, w - margin, btnBottom)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        canvas.drawRoundRect(padRect, 26f, 26f, padFillPaint)
        strokePaint.color = if (padPointers.isNotEmpty()) Color.parseColor("#107C10") else Color.parseColor("#2B3442")
        canvas.drawRoundRect(padRect, 26f, 26f, strokePaint)

        hintPaint.textSize = if (touchpadOnly) 28f else 30f
        val hintText = context.getString(
            if (touchpadOnly) R.string.mouse_hint_compact else R.string.mouse_hint
        )
        val lines = hintText.split("\n")
        val lineHeight = hintPaint.textSize * 1.4f
        val startY = padRect.centerY() - ((lines.size - 1) * lineHeight) / 2f
        for (i in lines.indices) {
            canvas.drawText(lines[i], padRect.centerX(), startY + i * lineHeight, hintPaint)
        }

        if (padPointers.isNotEmpty() && lastTouchX >= 0f && lastTouchY >= 0f) {
            canvas.drawCircle(lastTouchX, lastTouchY, 44f, touchGlowPaint)
        }

        if (!touchpadOnly) {
            drawMouseButton(canvas, leftBtnRect, context.getString(R.string.mouse_lmb), (activeButtonsMask and BTN_LEFT) != 0)
            drawMouseButton(canvas, midBtnRect, context.getString(R.string.mouse_mmb), (activeButtonsMask and BTN_MIDDLE) != 0)
            drawMouseButton(canvas, rightBtnRect, context.getString(R.string.mouse_rmb), (activeButtonsMask and BTN_RIGHT) != 0)
        }
    }

    private fun drawMouseButton(canvas: Canvas, rect: RectF, label: String, pressed: Boolean) {
        btnFillPaint.color = if (pressed) Color.parseColor("#107C10") else Color.parseColor("#1E242E")
        canvas.drawRoundRect(rect, 20f, 20f, btnFillPaint)

        strokePaint.color = if (pressed) Color.parseColor("#66BB6A") else Color.parseColor("#344052")
        canvas.drawRoundRect(rect, 20f, 20f, strokePaint)

        textPaint.textSize = (rect.height() * 0.32f).coerceIn(24f, 38f)
        textPaint.color = if (pressed) Color.WHITE else Color.parseColor("#D5DCE4")
        val y = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, rect.centerX(), y, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)

                val btnBit = if (touchpadOnly) 0 else hitTestButton(x, y)
                if (btnBit != 0) {
                    buttonPointers[pid] = btnBit
                    updateButtonsMaskAndSend()
                } else {
                    if (padPointers.isEmpty()) {
                        padDownTimeMs = SystemClock.elapsedRealtime()
                        padTotalDistance = 0f
                        padMaxPointers = 0
                        accumX = 0f
                        accumY = 0f
                        accumScroll = 0f
                    }
                    padPointers[pid] = x to y
                    if (padPointers.size > padMaxPointers) {
                        padMaxPointers = padPointers.size
                    }
                    lastTouchX = x
                    lastTouchY = y
                }
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                var sumDx = 0f
                var sumDy = 0f
                var movedPadCount = 0

                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val prev = padPointers[pid] ?: continue
                    val nx = event.getX(i)
                    val ny = event.getY(i)
                    sumDx += nx - prev.first
                    sumDy += ny - prev.second
                    movedPadCount++
                    padPointers[pid] = nx to ny
                    lastTouchX = nx
                    lastTouchY = ny
                }

                if (movedPadCount > 0) {
                    val avgDx = sumDx / movedPadCount
                    val avgDy = sumDy / movedPadCount
                    padTotalDistance += hypot(avgDx.toDouble(), avgDy.toDouble()).toFloat()

                    if (padPointers.size >= 2) {
                        accumScroll += avgDy * SCROLL_SENSITIVITY
                        val wheelSteps = accumScroll.toInt()
                        if (wheelSteps != 0) {
                            accumScroll -= wheelSteps
                            listener?.onMouseMove(activeButtonsMask, 0, 0, -wheelSteps)
                        }
                    } else {
                        val speed = hypot(avgDx.toDouble(), avgDy.toDouble()).toFloat()
                        val gain = BASE_SENSITIVITY * (1f + (speed / 28f).coerceAtMost(1.8f))
                        accumX += avgDx * gain
                        accumY += avgDy * gain
                        val sendDx = accumX.roundToInt()
                        val sendDy = accumY.roundToInt()
                        if (sendDx != 0 || sendDy != 0) {
                            accumX -= sendDx
                            accumY -= sendDy
                            listener?.onMouseMove(activeButtonsMask, sendDx, sendDy, 0)
                        }
                    }
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)

                if (buttonPointers.remove(pid) != null) {
                    updateButtonsMaskAndSend()
                } else if (padPointers.remove(pid) != null) {
                    if (padPointers.isEmpty()) {
                        val duration = SystemClock.elapsedRealtime() - padDownTimeMs
                        if (duration <= TAP_MAX_MS && padTotalDistance <= TAP_MAX_MOVE_PX) {
                            if (padMaxPointers >= 2) {
                                listener?.onMouseClick(BTN_RIGHT)
                            } else {
                                listener?.onMouseClick(BTN_LEFT)
                            }
                        }
                        lastTouchX = -1f
                        lastTouchY = -1f
                    }
                }
                invalidate()
            }

            MotionEvent.ACTION_CANCEL -> {
                resetAllInputs()
            }
        }
        return true
    }

    fun resetAllInputs() {
        buttonPointers.clear()
        padPointers.clear()
        if (activeButtonsMask != 0) {
            activeButtonsMask = 0
            listener?.onMouseMove(0, 0, 0, 0)
        }
        lastTouchX = -1f
        lastTouchY = -1f
        invalidate()
    }

    private fun hitTestButton(x: Float, y: Float): Int = when {
        leftBtnRect.contains(x, y) -> BTN_LEFT
        midBtnRect.contains(x, y) -> BTN_MIDDLE
        rightBtnRect.contains(x, y) -> BTN_RIGHT
        else -> 0
    }

    private fun updateButtonsMaskAndSend() {
        var mask = 0
        for (bit in buttonPointers.values) {
            mask = mask or bit
        }
        if (mask != activeButtonsMask) {
            activeButtonsMask = mask
            listener?.onMouseMove(activeButtonsMask, 0, 0, 0)
        }
    }

    companion object {
        const val BTN_LEFT = 1 shl 0
        const val BTN_RIGHT = 1 shl 1
        const val BTN_MIDDLE = 1 shl 2

        private const val BASE_SENSITIVITY = 1.25f
        private const val SCROLL_SENSITIVITY = 0.06f
        private const val TAP_MAX_MS = 230L
        private const val TAP_MAX_MOVE_PX = 24f
    }
}
