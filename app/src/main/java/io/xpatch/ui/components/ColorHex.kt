package io.xpatch.ui.components

internal object ColorHex {
    fun format(argb: Long): String {
        val value = argb and 0xFFFFFFFFL
        return "#" + value.toString(16).uppercase().padStart(8, '0')
    }

    fun parse(input: String): Long? {
        val trimmed = input.trim()
        val text = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
        if (text.length != 6 && text.length != 8) return null
        if (!text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val digits = if (text.length == 6) "FF" + text else text
        return digits.toLong(16) and 0xFFFFFFFFL
    }
}
