package app.superawesomemagical.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class OrchestratorTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun notOfferedWithoutTheOrchestrator() {
        assertFalse(Orchestrator.available(context))
        assertFalse(Orchestrator.offers(available = false, url = "https://example.org/a"))
    }

    @Test fun anAppThatOnlyTookItsNameIsntTrusted() {
        // The right package name, but not signed with the orchestrator's certificate.
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = Orchestrator.PACKAGE })
        assertFalse(Orchestrator.available(context))
    }

    @Test fun onlyWebPagesAreOffered() {
        assertTrue(Orchestrator.offers(available = true, url = "https://example.org/a"))
        assertTrue(Orchestrator.sendable("https://example.org/a?b=c#d"))
        assertTrue(Orchestrator.sendable("HTTP://192.168.1.20/admin"))
        for (url in listOf(null, "", "https://", "http://", "about:blank", "file:///sdcard/a.html", "data:text/html,x", "javascript:alert(1)", "intent://x#Intent;end", "mailto:a@example.org")) {
            assertFalse(url, Orchestrator.sendable(url))
        }
    }

    @Test fun theShareGoesToTheOrchestratorAlone() {
        val send = Orchestrator.sendIntent(" https://example.org/a ", " A page ")!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals(Orchestrator.PACKAGE, send.`package`)
        assertEquals("https://example.org/a", send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("A page", send.getStringExtra(Intent.EXTRA_SUBJECT))
        assertNull(Orchestrator.sendIntent("https://example.org/a", "")!!.getStringExtra(Intent.EXTRA_SUBJECT))
        assertNull(Orchestrator.sendIntent("about:blank", "x"))
    }

    @Test fun certificatesAreComparedAsTheKitDoes() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Orchestrator.sha256(ByteArray(0)))
        assertTrue(Orchestrator.PINNED_CERTIFICATES.all { it.matches(Regex("[0-9a-f]{64}")) })
    }
}
