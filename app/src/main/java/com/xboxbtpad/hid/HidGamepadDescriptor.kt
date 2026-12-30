package com.xboxbtpad.hid

/**
 * Composite Bluetooth HID Report Descriptor exposing three virtual HID devices
 * over a single Bluetooth pairing:
 *
 *  - Report ID 1: Xbox-layout Gamepad (15 bytes: 6x16-bit axes, 8-way D-pad, 11 buttons)
 *  - Report ID 2: Standard Relative Mouse + Wheel (4 bytes: buttons, dx, dy, wheel)
 *  - Report ID 3: Standard 6-Key Rollover Keyboard (8 bytes: modifiers, reserved, 6 keycodes)
 */
object HidGamepadDescriptor {
    const val REPORT_ID_GAMEPAD: Int = 1
    const val REPORT_ID_MOUSE: Int = 2
    const val REPORT_ID_KEYBOARD: Int = 3

    // Keep legacy alias for clarity
    const val REPORT_ID: Int = REPORT_ID_GAMEPAD

    const val MOUSE_REPORT_SIZE: Int = 4
    const val KEYBOARD_REPORT_SIZE: Int = 8

    val DESCRIPTOR: ByteArray = byteArrayOf(
        // ============================================================
        // 1. GAMEPAD (Report ID = 1, 15 bytes)
        // ============================================================
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x05.toByte(),       // Usage (Game Pad)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)
        0x85.toByte(), REPORT_ID_GAMEPAD.toByte(), // Report ID (1)

        // 6 x 16-bit Analog Axes: X, Y (LS), Z, Rz (LT, RT), Rx, Ry (RS)
        0x05.toByte(), 0x01.toByte(),       //   Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x30.toByte(),       //   Usage (X)  - Left Stick X
        0x09.toByte(), 0x31.toByte(),       //   Usage (Y)  - Left Stick Y
        0x09.toByte(), 0x32.toByte(),       //   Usage (Z)  - Left Trigger (LT)
        0x09.toByte(), 0x35.toByte(),       //   Usage (Rz) - Right Trigger (RT)
        0x09.toByte(), 0x33.toByte(),       //   Usage (Rx) - Right Stick X
        0x09.toByte(), 0x34.toByte(),       //   Usage (Ry) - Right Stick Y
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x27.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x00.toByte(), 0x00.toByte(), // Logical Max (65535)
        0x75.toByte(), 0x10.toByte(),       //   Report Size (16)
        0x95.toByte(), 0x06.toByte(),       //   Report Count (6)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data,Var,Abs)

        // D-Pad (8-way Hat Switch) + 4-bit padding
        0x09.toByte(), 0x39.toByte(),       //   Usage (Hat switch)
        0x15.toByte(), 0x01.toByte(),       //   Logical Minimum (1)
        0x25.toByte(), 0x08.toByte(),       //   Logical Maximum (8)
        0x35.toByte(), 0x00.toByte(),       //   Physical Minimum (0)
        0x46.toByte(), 0x3B.toByte(), 0x01.toByte(), // Physical Maximum (315)
        0x65.toByte(), 0x14.toByte(),       //   Unit (Eng Rot: Degrees)
        0x75.toByte(), 0x04.toByte(),       //   Report Size (4)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x81.toByte(), 0x42.toByte(),       //   Input (Data,Var,Abs,Null State)

        // Reset Physical Min/Max and Unit, add 4-bit padding
        0x35.toByte(), 0x00.toByte(),       //   Physical Minimum (0)
        0x45.toByte(), 0x00.toByte(),       //   Physical Maximum (0)
        0x65.toByte(), 0x00.toByte(),       //   Unit (None)
        0x75.toByte(), 0x04.toByte(),       //   Report Size (4)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x81.toByte(), 0x03.toByte(),       //   Input (Const,Var,Abs)

        // 15 Buttons (Xbox Bluetooth HID standard layout) + 1-bit padding
        0x05.toByte(), 0x09.toByte(),       //   Usage Page (Button)
        0x19.toByte(), 0x01.toByte(),       //   Usage Minimum (1)
        0x29.toByte(), 0x0F.toByte(),       //   Usage Maximum (15)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x95.toByte(), 0x0F.toByte(),       //   Report Count (15)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data,Var,Abs)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x81.toByte(), 0x03.toByte(),       //   Input (Const,Var,Abs)
        0xC0.toByte(),                      // End Collection (Gamepad)

        // ============================================================
        // 2. MOUSE (Report ID = 2, 4 bytes: buttons, dx, dy, wheel)
        // ============================================================
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x02.toByte(),       // Usage (Mouse)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)
        0x85.toByte(), REPORT_ID_MOUSE.toByte(), // Report ID (2)
        0x09.toByte(), 0x01.toByte(),       //   Usage (Pointer)
        0xA1.toByte(), 0x00.toByte(),       //   Collection (Physical)
        0x05.toByte(), 0x09.toByte(),       //     Usage Page (Button)
        0x19.toByte(), 0x01.toByte(),       //     Usage Minimum (1 - Left)
        0x29.toByte(), 0x03.toByte(),       //     Usage Maximum (3 - Middle)
        0x15.toByte(), 0x00.toByte(),       //     Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //     Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),       //     Report Size (1)
        0x95.toByte(), 0x03.toByte(),       //     Report Count (3)
        0x81.toByte(), 0x02.toByte(),       //     Input (Data,Var,Abs)
        0x75.toByte(), 0x05.toByte(),       //     Report Size (5)
        0x95.toByte(), 0x01.toByte(),       //     Report Count (1)
        0x81.toByte(), 0x03.toByte(),       //     Input (Const,Var,Abs)
        0x05.toByte(), 0x01.toByte(),       //     Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x30.toByte(),       //     Usage (X)
        0x09.toByte(), 0x31.toByte(),       //     Usage (Y)
        0x09.toByte(), 0x38.toByte(),       //     Usage (Wheel)
        0x15.toByte(), 0x81.toByte(),       //     Logical Minimum (-127)
        0x25.toByte(), 0x7F.toByte(),       //     Logical Maximum (127)
        0x75.toByte(), 0x08.toByte(),       //     Report Size (8)
        0x95.toByte(), 0x03.toByte(),       //     Report Count (3)
        0x81.toByte(), 0x06.toByte(),       //     Input (Data,Var,Rel)
        0xC0.toByte(),                      //   End Collection (Physical)
        0xC0.toByte(),                      // End Collection (Mouse)

        // ============================================================
        // 3. KEYBOARD (Report ID = 3, 8 bytes: mod, 0, 6x keycode)
        // ============================================================
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x06.toByte(),       // Usage (Keyboard)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)
        0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (3)
        0x05.toByte(), 0x07.toByte(),       //   Usage Page (Keyboard/Keypad)
        0x19.toByte(), 0xE0.toByte(),       //   Usage Minimum (Left Control)
        0x29.toByte(), 0xE7.toByte(),       //   Usage Maximum (Right GUI)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x95.toByte(), 0x08.toByte(),       //   Report Count (8)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data,Var,Abs) - Modifiers
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x81.toByte(), 0x03.toByte(),       //   Input (Const,Var,Abs) - Reserved
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x26.toByte(), 0xFF.toByte(), 0x00.toByte(), // Logical Maximum (255)
        0x05.toByte(), 0x07.toByte(),       //   Usage Page (Keyboard/Keypad)
        0x19.toByte(), 0x00.toByte(),       //   Usage Minimum (0)
        0x2A.toByte(), 0xFF.toByte(), 0x00.toByte(), // Usage Maximum (255)
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x95.toByte(), 0x06.toByte(),       //   Report Count (6)
        0x81.toByte(), 0x00.toByte(),       //   Input (Data,Array,Abs) - 6 Keycodes
        0xC0.toByte()                       // End Collection (Keyboard)
    )
}
