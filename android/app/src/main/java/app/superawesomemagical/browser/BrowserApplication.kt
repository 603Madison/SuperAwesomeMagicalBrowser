package app.superawesomemagical.browser

import android.app.Application
import android.content.ComponentCallbacks2
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * Holds Firefox's engine (one GeckoRuntime for the app, as GeckoView requires) and the tabs.
 * Gecko's own processes start this class too, so nothing is made until the activity asks.
 */
class BrowserApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReports.install(this)
    }

    val runtime: GeckoRuntime by lazy {
        val blocking = ContentBlocking.Settings.Builder()
            // Firefox's standard Enhanced Tracking Protection, with Total Cookie Protection.
            .antiTracking(ContentBlocking.AntiTracking.DEFAULT or ContentBlocking.AntiTracking.STP)
            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .build()
        val settings = GeckoRuntimeSettings.Builder()
            .contentBlocking(blocking)
            .globalPrivacyControlEnabled(true)
            .consoleOutput(BuildConfig.DEBUG)
            .build()
        GeckoRuntime.create(this, settings)
    }

    val history: History by lazy { History(filesDir) }

    private var browserMade = false
    val browser: Browser by lazy {
        browserMade = true
        Browser(this, { runtime }, history)
    }

    // Short of memory: the tabs that aren't shown put their pages away (they come back when picked), rather than
    // Android stopping the pages' process, which takes every tab and can leave the one on screen blank.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val short = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (short && browserMade) browser.unloadBackgroundTabs()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (browserMade) browser.unloadBackgroundTabs()
    }
}
