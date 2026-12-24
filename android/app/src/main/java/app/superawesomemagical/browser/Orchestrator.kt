package app.superawesomemagical.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.security.MessageDigest

/**
 * "Send to device": hands a page or a link to SuperAwesomeMagicalOrchestrator's app, which shows the person's devices
 * and sends it to the one they pick. The browser has no account of its own, so that's all it does with the
 * orchestrator, and only when asked: browsing is never told to other devices by itself.
 *
 * Only the real orchestrator app is used: the one signed with the certificate the family's apps pin (the same as in
 * SAM-DeviceOrchestrator's `kits/android/OrchestratorLink.kt`), so an app that merely took its package name never
 * sees what's being browsed.
 */
object Orchestrator {
    const val PACKAGE = "app.superawesomemagical.orchestrator"

    /** SHA-256 of the certificate SuperAwesomeMagicalOrchestrator's releases are signed with (lowercase hex). */
    val PINNED_CERTIFICATES: Set<String> = setOf("8686b8721c2d854e211c2265f46adb9a227a640c45cd0b945eeb968e7f37491a")

    /** Whether the real orchestrator app is on this phone and takes a shared link (the manifest's <queries> lets us see it). */
    fun available(context: Context): Boolean {
        val pm = context.packageManager
        val certificate = try {
            val signing = pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return false
            // Several signers at once is nothing the orchestrator's releases do.
            if (signing.hasMultipleSigners()) return false
            signing.signingCertificateHistory?.lastOrNull() ?: return false
        } catch (e: PackageManager.NameNotFoundException) {
            return false
        }
        if (sha256(certificate.toByteArray()) !in PINNED_CERTIFICATES) return false
        return pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PACKAGE), 0).isNotEmpty()
    }

    /** Only web pages go to other devices: never about:, file:, data: or another app's links. */
    fun sendable(url: String?): Boolean {
        val lower = url?.trim()?.lowercase() ?: return false
        return (lower.startsWith("http://") && lower.length > 7) || (lower.startsWith("https://") && lower.length > 8)
    }

    /** Whether to offer "Send to device" for [url]. */
    fun offers(available: Boolean, url: String?): Boolean = available && sendable(url)

    /** The address and its title for the orchestrator's app, and no other: an explicit share. Null for anything but a web page. */
    fun sendIntent(url: String, title: String): Intent? {
        if (!sendable(url)) return null
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PACKAGE).putExtra(Intent.EXTRA_TEXT, url.trim())
        if (title.isNotBlank()) send.putExtra(Intent.EXTRA_SUBJECT, title.trim())
        return send
    }

    internal fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
