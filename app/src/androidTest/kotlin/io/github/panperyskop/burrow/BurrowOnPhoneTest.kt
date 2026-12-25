package io.github.panperyskop.burrow

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.panperyskop.burrow.core.Held
import io.github.panperyskop.burrow.core.TermKey
import io.github.panperyskop.burrow.data.Door
import io.github.panperyskop.burrow.terminal.TerminalConnection
import io.github.panperyskop.burrow.terminal.Typist
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BurrowOnPhoneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private class Heard : Typist {
        val all = StringBuilder()

        override fun type(text: String, held: Held?) {
            all.append(text)
        }

        override fun press(key: TermKey, held: Held?) {
            if (key == TermKey.BACKSPACE) all.deleteCharAt(all.length - 1) else all.append("<$key>")
        }
    }

    @Test
    fun vaultOpensWithTheKeyOfThePhone() = runBlocking {
        val core = (context.applicationContext as BurrowApp).core
        core.open()
        assertEquals(Door.Open, core.gate.value)
        assertTrue(core.burrow.isOpen())
    }

    @Test
    fun suggestionsOfTheKeyboardReplaceOnlyWhatChanged() {
        val heard = Heard()
        val line = TerminalConnection(View(context), heard)
        line.setComposingText("sys", 1)
        line.setComposingText("systm", 1)
        line.commitText("system ", 1)
        assertEquals("system ", heard.all.toString())
        line.commitText("ls\n", 1)
        assertEquals("system ls<ENTER>", heard.all.toString())
    }

    @Test
    fun privateFilesStayInTheApp() {
        assertFalse(context.packageManager.getPackageInfo(context.packageName, 0).applicationInfo!!.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
    }
}
