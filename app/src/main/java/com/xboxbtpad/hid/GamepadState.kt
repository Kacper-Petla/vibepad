package com.xboxbtpad.hid

import kotlin.math.roundToInt

/**
 * Immutable snapshot of the Xbox-style controller state, serializable into a 15-byte
 * Bluetooth HID Input Report matching [HidGamepadDescriptor].
 */
data class GamepadState(
    val leftX: Float = 0f,        // -1f (left) .. +1f (right)
    val leftY: Float = 0f,        // -1f (up)   .. +1f (down)
    val rightX: Float = 0f,       // -1f (left) .. +1f (right)
    val rightY: Float = 0f,       // -1f (up)   .. +1f (down)
    val leftTrigger: Float = 0f,  //  0f .. 1f
    val rightTrigger: Float = 0f, //  0f .. 1f
    val dpadHat: Int = HAT_CENTER,
    val buttonsMask: Int = 0
) {
    fun isPressed(buttonBit: Int): Boolean = (buttonsMask and buttonBit) != 0

    fun toHidReport(): ByteArray {
        val report = ByteArray(REPORT_SIZE)
        writeU16LE(report, 0, axisToU16(leftX))
        writeU16LE(report, 2, axisToU16(leftY))
        writeU16LE(report, 4, axisToU16(rightX))
        writeU16LE(report, 6, axisToU16(rightY))
        writeU16LE(report, 8, triggerToU16(leftTrigger))
        writeU16LE(report, 10, triggerToU16(rightTrigger))
        report[12] = (dpadHat and 0x0F).toByte()
        report[13] = (buttonsMask and 0xFF).toByte()
        report[14] = ((buttonsMask ushr 8) and 0x07).toByte()
        return report
    }

    companion object {
        const val REPORT_SIZE = 15

        // D-Pad Hat Switch values (1..8, 0 = centered/null)
        const val HAT_CENTER = 0
        const val HAT_UP = 1
        const val HAT_UP_RIGHT = 2
        const val HAT_RIGHT = 3
        const val HAT_DOWN_RIGHT = 4
        const val HAT_DOWN = 5
        const val HAT_DOWN_LEFT = 6
        const val HAT_LEFT = 7
        const val HAT_UP_LEFT = 8

        // Standard HID Gamepad button bitmask (Buttons 1..11)
        const val BTN_A = 1 shl 0
        const val BTN_B = 1 shl 1
        const val BTN_X = 1 shl 2
        const val BTN_Y = 1 shl 3
        const val BTN_LB = 1 shl 4
        const val BTN_RB = 1 shl 5
        const val BTN_VIEW = 1 shl 6   // Back / View
        const val BTN_MENU = 1 shl 7   // Start / Menu
        const val BTN_L3 = 1 shl 8     // Left Stick Click
        const val BTN_R3 = 1 shl 9     // Right Stick Click
        const val BTN_GUIDE = 1 shl 10 // Xbox Guide Button

        val NEUTRAL = GamepadState()

        private fun axisToU16(value: Float): Int {
            val clamped = value.coerceIn(-1f, 1f)
            return ((clamped + 1f) * 32767.5f).roundToInt().coerceIn(0, 65535)
        }

        private fun triggerToU16(value: Float): Int {
            val clamped = value.coerceIn(0f, 1f)
            return (clamped * 65535f).roundToInt().coerceIn(0, 65535)
        }

        private fun writeU16LE(buffer: ByteArray, offset: Int, value: Int) {
            buffer[offset] = (value and 0xFF).toByte()
            buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }
    }
}
