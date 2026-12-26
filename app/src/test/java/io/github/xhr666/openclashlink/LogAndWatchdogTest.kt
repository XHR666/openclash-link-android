package io.github.xhr666.openclashlink

import org.junit.Assert.*
import org.junit.Test

class LogAndWatchdogTest {

    @Test
    fun sortBlocksNewestFirstOrdersByTimestampAndKeepsTiesReversed() {
        val raw = """
            2026-12-23 10:00:00
            Old event A
            -----
            2026-12-24 00:52:44
            Newest event C
            -----
            2026-12-23 22:15:00
            Middle event B1
            -----
            2026-12-23 22:15:00
            Middle event B2
            -----
        """.trimIndent()

        val sorted = AppLog.sortBlocksNewestFirst(raw)
        val idxC = sorted.indexOf("Newest event C")
        val idxB2 = sorted.indexOf("Middle event B2")
        val idxB1 = sorted.indexOf("Middle event B1")
        val idxA = sorted.indexOf("Old event A")

        assertTrue(idxC in 0 until idxB2)
        assertTrue(idxB2 < idxB1)
        assertTrue(idxB1 < idxA)
        assertTrue(sorted.contains("-----"))
    }

    @Test
    fun isIdleNativePollRecognizesMessageQueueSleepOnly() {
        val idle = StackTraceElement("android.os.MessageQueue", "nativePollOnce", "MessageQueue.java", -2)
        val busy = StackTraceElement("io.github.xhr666.openclashlink.MainActivity", "onCreate", "MainActivity.kt", 80)
        assertTrue(AnrWatchdog.isIdleNativePoll(idle))
        assertFalse(AnrWatchdog.isIdleNativePoll(busy))
    }
}
