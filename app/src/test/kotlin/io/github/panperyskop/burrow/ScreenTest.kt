package io.github.panperyskop.burrow

import io.github.panperyskop.burrow.data.Run
import io.github.panperyskop.burrow.data.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ScreenTest {
    private fun frame(vararg head: Int, rows: ByteBuffer.() -> Unit): ByteArray {
        val b = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        head.forEach { b.putInt(it) }
        b.rows()
        return b.array().copyOf(b.position())
    }

    private fun ByteBuffer.run(start: Int, cells: Int, style: Int, text: String) {
        putShort(start.toShort())
        putShort(cells.toShort())
        putInt(1)
        putInt(-1)
        putShort(style.toShort())
        putShort(text.length.toShort())
        text.forEach { putShort(it.code.toShort()) }
    }

    @Test
    fun readsHeaderAndRuns() {
        val screen = Screen.read(
            frame(2, 80, 1, 5, 0, 120, 4 or 16, 118) {
                putShort(2)
                run(0, 2, Run.BOLD, "ls")
                run(5, 4, 0, "żółw")
                putShort(0)
            },
        )
        assertEquals(80, screen.cols)
        assertEquals(120, screen.history)
        assertEquals(118, screen.firstLine)
        assertTrue(screen.alternate)
        assertTrue(screen.cursorHidden)
        assertFalse(screen.mouse)
        assertTrue(screen.lines[0][0].has(Run.BOLD))
        assertEquals("ls   żółw", screen.rowText(0))
        assertEquals("", screen.rowText(1))
        assertEquals("", screen.rowText(9))
    }
}
