package app.superawesomemagical.browser

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportsTest {
    @Test fun crashesAndFreezesAreReported() {
        assertTrue(CrashReports.unexpected(ApplicationExitInfo.REASON_CRASH, RunningAppProcessInfo.IMPORTANCE_CACHED))
        assertTrue(CrashReports.unexpected(ApplicationExitInfo.REASON_CRASH_NATIVE, RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
        assertTrue(CrashReports.unexpected(ApplicationExitInfo.REASON_ANR, RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
    }

    @Test fun runningOutOfMemoryCountsOnlyOnScreen() {
        assertTrue(CrashReports.unexpected(ApplicationExitInfo.REASON_LOW_MEMORY, RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
        assertFalse(CrashReports.unexpected(ApplicationExitInfo.REASON_LOW_MEMORY, RunningAppProcessInfo.IMPORTANCE_CACHED))
    }

    @Test fun ordinaryEndsAreNot() {
        assertFalse(CrashReports.unexpected(ApplicationExitInfo.REASON_USER_REQUESTED, RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
        assertFalse(CrashReports.unexpected(ApplicationExitInfo.REASON_EXIT_SELF, RunningAppProcessInfo.IMPORTANCE_CACHED))
    }

    @Test fun nativeFramesComeOutOfATombstone() {
        val tombstone = byteArrayOf(1, 2) + "libxul.so".toByteArray() + byteArrayOf(0, 18) +
            "mozilla::layers::CompositorBridgeParent::Composite".toByteArray() + byteArrayOf(0) + "abc".toByteArray() +
            byteArrayOf(7) + "unrelated text".toByteArray() + byteArrayOf(0) + "libxul.so".toByteArray()
        assertEquals(
            listOf("libxul.so", "mozilla::layers::CompositorBridgeParent::Composite"),
            CrashReports.nativeFrames(tombstone),
        )
    }
}
