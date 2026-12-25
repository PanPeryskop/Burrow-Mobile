package io.github.panperyskop.burrow.data

import java.nio.ByteBuffer
import java.nio.ByteOrder

class Run(val start: Int, val cells: Int, val fg: Int, val bg: Int, val style: Int, val text: String) {
    fun has(flag: Int) = style and flag != 0

    companion object {
        const val BOLD = 1
        const val ITALIC = 2
        const val UNDERLINE = 4
        const val DIM = 8
        const val INVERSE = 16
        const val WIDE = 32
    }
}

class Screen(
    val rows: Int,
    val cols: Int,
    val cursorRow: Int,
    val cursorCol: Int,
    val back: Int,
    val history: Int,
    private val flags: Int,
    val firstLine: Int,
    val lines: Array<Array<Run>>,
) {
    val alternate get() = flags and 4 != 0
    val mouse get() = flags and 8 != 0
    val cursorHidden get() = flags and 16 != 0

    fun rowText(row: Int): String {
        val runs = lines.getOrNull(row) ?: return ""
        val out = StringBuilder()
        for (run in runs) {
            while (out.length < run.start) out.append(' ')
            out.append(run.text)
        }
        return out.toString()
    }

    companion object {
        fun read(bytes: ByteArray): Screen {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val head = IntArray(8) { b.int }
            val lines = Array(head[0]) {
                Array(b.short.toInt() and 0xFFFF) {
                    val start = b.short.toInt() and 0xFFFF
                    val cells = b.short.toInt() and 0xFFFF
                    val fg = b.int
                    val bg = b.int
                    val style = b.short.toInt() and 0xFFFF
                    val size = b.short.toInt() and 0xFFFF
                    val text = String(CharArray(size) { b.short.toInt().toChar() })
                    Run(start, cells, fg, bg, style, text)
                }
            }
            return Screen(head[0], head[1], head[2], head[3], head[4], head[5], head[6], head[7], lines)
        }
    }
}
