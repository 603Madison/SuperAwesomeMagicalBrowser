package app.superawesomemagical.browser

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class BrowserRestoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun browserWithSaved(tabs: String, selected: Int = 0): Browser {
        context.getSharedPreferences("tabs", Context.MODE_PRIVATE).edit().putString("tabs", tabs).putInt("selected", selected).commit()
        return Browser(context, { null }, History(temp.newFolder())).apply { restore() }
    }

    @Test fun tabsComeBackWhereTheyWere() {
        val browser = browserWithSaved("""[{"url":"https://a.example/","title":"A"},{"url":"https://b.example/","title":"B"}]""", selected = 1)
        assertEquals(listOf("A", "B"), browser.tabs.map { it.title })
        assertEquals("B", browser.selected?.title)
    }

    @Test fun somethingOddInWhatWasSavedDoesNotStopTheApp() {
        val browser = browserWithSaved("""[{"title":"no address"}, 5, null, {"url":""}, {"url":"https://kept.example/","title":"Kept"}]""", selected = 9)
        assertEquals(listOf("Kept"), browser.tabs.map { it.title })
        assertEquals("Kept", browser.selected?.title)
    }

    @Test fun nothingReadableStartsANewTab() {
        val browser = browserWithSaved("not json")
        assertEquals(1, browser.tabs.size)
        assertEquals(true, browser.selected?.isStart)
    }
}
