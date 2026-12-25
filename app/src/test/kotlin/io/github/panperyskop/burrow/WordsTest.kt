package io.github.panperyskop.burrow

import io.github.panperyskop.burrow.core.ProblemItem
import io.github.panperyskop.burrow.core.ProblemKind
import io.github.panperyskop.burrow.terminal.commonStart
import io.github.panperyskop.burrow.terminal.letters
import io.github.panperyskop.burrow.ui.Touch
import io.github.panperyskop.burrow.ui.code
import io.github.panperyskop.burrow.ui.nearby
import io.github.panperyskop.burrow.ui.say
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    @Test
    fun keepsWhatTheKeyboardDidNotChange() {
        assertEquals(3, commonStart("sys", "system"))
        assertEquals(1, commonStart("sl", "ss"))
        assertEquals(0, commonStart("", "a"))
        assertEquals(1, commonStart("a\uD83D\uDE00", "a\uD83D\uDE01"))
        assertEquals(2, letters("a\uD83D\uDE00"))
    }

    @Test
    fun olderPhonesOnlyGetVibrationsTheyKnow() {
        assertTrue(Touch.entries.all { it.code(29) <= 9 })
        assertTrue(Touch.entries.all { it.code(33) <= 17 })
        assertEquals(Touch.entries.size, Touch.entries.map { it.code(34) }.toSet().size)
    }

    @Test
    fun knowsWhichAddressesAreNearby() {
        listOf("192.168.1.4", "10.0.0.2", "172.16.4.1", "nas.local", "nas").forEach { assertTrue(it, nearby(it)) }
        listOf("192.0.2.10", "172.32.0.1", "example.com", "2001:db8::1").forEach { assertFalse(it, nearby(it)) }
    }

    @Test
    fun saysWhatIsWrongFirst() {
        fun problem(kind: ProblemKind, host: String? = null) = ProblemItem("k", "t", kind, host, null, null, null)
        assertEquals("0 servers", say(emptyList(), emptyList(), false))
        assertEquals("This phone is offline", say(emptyList(), listOf(problem(ProblemKind.DISK), problem(ProblemKind.OFFLINE)), true))
        assertEquals("1 problem", say(emptyList(), listOf(problem(ProblemKind.DISK)), true))
        assertEquals("2 problems", say(emptyList(), listOf(problem(ProblemKind.DISK), problem(ProblemKind.CERTIFICATE)), true))
    }
}
