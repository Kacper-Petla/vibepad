package com.xboxbtpad.hid

/**
 * Standard USB/Bluetooth HID Keyboard Usage Page (0x07) keycodes & modifier bitmasks,
 * including US-QWERTY + Polish Programmers (AltGr) character mapping.
 */
object HidKeycodes {
    // Modifier bitmask (Byte 0 of Keyboard HID report)
    const val MOD_NONE = 0x00
    const val MOD_LCTRL = 0x01
    const val MOD_LSHIFT = 0x02
    const val MOD_LALT = 0x04
    const val MOD_LGUI = 0x08   // Windows key
    const val MOD_RCTRL = 0x10
    const val MOD_RSHIFT = 0x20
    const val MOD_RALT = 0x40   // AltGr (Polish diacritics)
    const val MOD_RGUI = 0x80

    // Special / Navigation / Function keys
    const val KEY_ENTER = 0x28
    const val KEY_ESC = 0x29
    const val KEY_BACKSPACE = 0x2A
    const val KEY_TAB = 0x2B
    const val KEY_SPACE = 0x2C
    const val KEY_F1 = 0x3A
    const val KEY_F2 = 0x3B
    const val KEY_F3 = 0x3C
    const val KEY_F4 = 0x3D
    const val KEY_F5 = 0x3E
    const val KEY_F6 = 0x3F
    const val KEY_F7 = 0x40
    const val KEY_F8 = 0x41
    const val KEY_F9 = 0x42
    const val KEY_F10 = 0x43
    const val KEY_F11 = 0x44
    const val KEY_F12 = 0x45
    const val KEY_HOME = 0x4A
    const val KEY_PAGE_UP = 0x4B
    const val KEY_DELETE = 0x4C
    const val KEY_END = 0x4D
    const val KEY_PAGE_DOWN = 0x4E
    const val KEY_RIGHT = 0x4F
    const val KEY_LEFT = 0x50
    const val KEY_DOWN = 0x51
    const val KEY_UP = 0x52

    // Letter helpers (A = 0x04 .. Z = 0x1D)
    const val KEY_A = 0x04
    const val KEY_C = 0x06
    const val KEY_D = 0x07
    const val KEY_E = 0x08
    const val KEY_L = 0x0F
    const val KEY_N = 0x11
    const val KEY_O = 0x12
    const val KEY_S = 0x16
    const val KEY_V = 0x19
    const val KEY_X = 0x1B
    const val KEY_Z = 0x1D

    data class KeyStroke(val modifiers: Int, val keycode: Int)

    /**
     * Converts a Unicode character (ASCII + Polish diacritics) into a HID [KeyStroke]
     * assuming Windows Polish (Programmers) / US QWERTY layout.
     */
    fun fromChar(c: Char): KeyStroke? = when (c) {
        in 'a'..'z' -> KeyStroke(MOD_NONE, 0x04 + (c - 'a'))
        in 'A'..'Z' -> KeyStroke(MOD_LSHIFT, 0x04 + (c - 'A'))
        in '1'..'9' -> KeyStroke(MOD_NONE, 0x1E + (c - '1'))
        '0' -> KeyStroke(MOD_NONE, 0x27)
        '\n', '\r' -> KeyStroke(MOD_NONE, KEY_ENTER)
        '\t' -> KeyStroke(MOD_NONE, KEY_TAB)
        ' ' -> KeyStroke(MOD_NONE, KEY_SPACE)

        // Punctuation (US / Polish Programmers)
        '-' -> KeyStroke(MOD_NONE, 0x2D)
        '_' -> KeyStroke(MOD_LSHIFT, 0x2D)
        '=' -> KeyStroke(MOD_NONE, 0x2E)
        '+' -> KeyStroke(MOD_LSHIFT, 0x2E)
        '[' -> KeyStroke(MOD_NONE, 0x2F)
        '{' -> KeyStroke(MOD_LSHIFT, 0x2F)
        ']' -> KeyStroke(MOD_NONE, 0x30)
        '}' -> KeyStroke(MOD_LSHIFT, 0x30)
        '\\' -> KeyStroke(MOD_NONE, 0x31)
        '|' -> KeyStroke(MOD_LSHIFT, 0x31)
        ';' -> KeyStroke(MOD_NONE, 0x33)
        ':' -> KeyStroke(MOD_LSHIFT, 0x33)
        '\'' -> KeyStroke(MOD_NONE, 0x34)
        '"' -> KeyStroke(MOD_LSHIFT, 0x34)
        '`' -> KeyStroke(MOD_NONE, 0x35)
        '~' -> KeyStroke(MOD_LSHIFT, 0x35)
        ',' -> KeyStroke(MOD_NONE, 0x36)
        '<' -> KeyStroke(MOD_LSHIFT, 0x36)
        '.' -> KeyStroke(MOD_NONE, 0x37)
        '>' -> KeyStroke(MOD_LSHIFT, 0x37)
        '/' -> KeyStroke(MOD_NONE, 0x38)
        '?' -> KeyStroke(MOD_LSHIFT, 0x38)

        // Shifted digits
        '!' -> KeyStroke(MOD_LSHIFT, 0x1E)
        '@' -> KeyStroke(MOD_LSHIFT, 0x1F)
        '#' -> KeyStroke(MOD_LSHIFT, 0x20)
        '$' -> KeyStroke(MOD_LSHIFT, 0x21)
        '%' -> KeyStroke(MOD_LSHIFT, 0x22)
        '^' -> KeyStroke(MOD_LSHIFT, 0x23)
        '&' -> KeyStroke(MOD_LSHIFT, 0x24)
        '*' -> KeyStroke(MOD_LSHIFT, 0x25)
        '(' -> KeyStroke(MOD_LSHIFT, 0x26)
        ')' -> KeyStroke(MOD_LSHIFT, 0x27)

        // Polish diacritics via AltGr (Right Alt)
        'ą' -> KeyStroke(MOD_RALT, KEY_A)
        'Ą' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_A)
        'ć' -> KeyStroke(MOD_RALT, KEY_C)
        'Ć' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_C)
        'ę' -> KeyStroke(MOD_RALT, KEY_E)
        'Ę' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_E)
        'ł' -> KeyStroke(MOD_RALT, KEY_L)
        'Ł' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_L)
        'ń' -> KeyStroke(MOD_RALT, KEY_N)
        'Ń' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_N)
        'ó' -> KeyStroke(MOD_RALT, KEY_O)
        'Ó' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_O)
        'ś' -> KeyStroke(MOD_RALT, KEY_S)
        'Ś' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_S)
        'ź' -> KeyStroke(MOD_RALT, KEY_X)
        'Ź' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_X)
        'ż' -> KeyStroke(MOD_RALT, KEY_Z)
        'Ż' -> KeyStroke(MOD_RALT or MOD_LSHIFT, KEY_Z)

        else -> null
    }
}
