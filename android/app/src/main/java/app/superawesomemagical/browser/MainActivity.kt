package app.superawesomemagical.browser

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.superawesomemagical.browser.ui.BrowserScreen
import app.superawesomemagical.browser.ui.BrowserTheme
import app.superawesomemagical.browser.ui.Notice
import app.superawesomemagical.browser.ui.ScreenActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse

class MainActivity : ComponentActivity(), BrowserHost {
    private val app get() = application as BrowserApplication
    private val browser get() = app.browser
    private val messages = MutableSharedFlow<Notice>(extraBufferCapacity = 4)

    private var filesPicked: ((List<Uri>) -> Unit)? = null
    private val pickOne = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        filesPicked?.invoke(listOfNotNull(uri)); filesPicked = null
    }
    private val pickMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        filesPicked?.invoke(uris); filesPicked = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        browser.host = this
        if (browser.tabs.isEmpty()) {
            browser.restore()
            if (savedInstanceState == null) open(intent)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!browser.back()) moveTaskToBack(true)
            }
        })

        // A page's video in full screen: the system bars go too.
        lifecycleScope.launch {
            snapshotFlow { browser.fullScreen }.collect { full ->
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                if (full) {
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    bars.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }

        val actions = ScreenActions(share = ::share, copy = ::copy, orchestratorAvailable = { Orchestrator.available(this) }, sendToDevice = ::sendToDevice)
        setContent {
            BrowserTheme {
                BrowserScreen(browser, app.history, messages, actions) { modifier ->
                    val tab = browser.selected
                    AndroidView(
                        factory = { context -> GeckoView(context) },
                        update = { view ->
                            // The tab's session, taken afresh when it was opened again: a session that was closed
                            // (its page's process stopped) has nowhere to draw until a view acquires it again.
                            val shown = view.tag as? Pair<*, *>
                            val wanted = tab?.let { it.id to it.reopened }
                            if (tab != null && (view.session != tab.session || shown != wanted)) {
                                view.releaseSession()
                                view.setSession(tab.session)
                                view.tag = wanted
                            }
                        },
                        // A view the layout no longer has (the screen grew past a phone's width, say) lets go of its
                        // session, for the new one to take.
                        onRelease = { view -> view.releaseSession() },
                        modifier = modifier,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // What went wrong last time, if anything did, for the person to send on.
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) { runCatching { CrashReports.collect(applicationContext) }.getOrNull() }
            if (report != null) {
                messages.emit(Notice("The browser stopped unexpectedly last time", "Share report") { shareReport(report) })
            }
        }
    }

    private fun shareReport(report: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "SuperAwesomeMagical Browser crash report")
            .putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(send, null))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onStop() {
        super.onStop()
        browser.save()
    }

    /** Links from other apps, searches, and text shared to the browser. */
    private fun open(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { browser.newTab(it) }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)?.let { browser.newTab(Address.search(it)) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                Address.toUrl(text)?.let { browser.newTab(it) }
            }
        }
    }

    // ---- BrowserHost ----

    override fun pickFiles(mimeTypes: List<String>, multiple: Boolean, done: (List<Uri>) -> Unit) {
        filesPicked?.invoke(emptyList())
        filesPicked = done
        val types = mimeTypes.filter { '/' in it }.ifEmpty { listOf("*/*") }.toTypedArray()
        try {
            if (multiple) pickMany.launch(types) else pickOne.launch(types)
        } catch (e: ActivityNotFoundException) {
            filesPicked = null
            done(emptyList())
        }
    }

    override fun openElsewhere(url: String): Boolean {
        val intent = if (url.startsWith("intent:")) {
            runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull()?.apply {
                // Only to apps that take links, never to a named component of another app.
                addCategory(Intent.CATEGORY_BROWSABLE)
                component = null
                selector = null
                // Nor with any flags or attached content of the page's choosing (URI grants, a new document...).
                flags = 0
                clipData = null
            }
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        return try {
            startActivity(intent ?: return false)
            true
        } catch (e: ActivityNotFoundException) {
            val fallback = intent?.getStringExtra("browser_fallback_url")
            if (fallback != null && Address.isWeb(fallback)) browser.go(fallback) else message("No app here can open that link")
            false
        }
    }

    override fun download(response: WebResponse) {
        lifecycleScope.launch {
            val saved = Downloads.save(applicationContext, response)
            message(if (saved != null) "Saved ${saved.name} to Downloads" else "That download didn't work")
        }
    }

    override fun message(text: String) {
        messages.tryEmit(Notice(text))
    }

    private fun share(title: String, url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        if (title.isNotBlank()) send.putExtra(Intent.EXTRA_SUBJECT, title)
        startActivity(Intent.createChooser(send, null))
    }

    /** To SuperAwesomeMagicalOrchestrator's app, which asks which device. Only ever from a menu. */
    private fun sendToDevice(title: String, url: String) {
        val send = Orchestrator.sendIntent(url, title) ?: return
        try {
            startActivity(send)
        } catch (e: ActivityNotFoundException) {
            message("SuperAwesomeMagicalOrchestrator couldn't take that")
        }
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", text))
    }
}
