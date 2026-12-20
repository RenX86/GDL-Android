package com.renx86.gdlapp

import com.renx86.gdlapp.data.DownloadCoordinator
import com.renx86.gdlapp.data.db.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStatusTest {

    @Test
    fun testStatusValues() {
        assertEquals("QUEUED", DownloadStatus.QUEUED)
        assertEquals("DOWNLOADING", DownloadStatus.DOWNLOADING)
        assertEquals("COMPLETED", DownloadStatus.COMPLETED)
        assertEquals("FAILED", DownloadStatus.FAILED)
        assertEquals("CANCELLED", DownloadStatus.CANCELLED)
    }

    @Test
    fun testTerminalStates() {
        assertTrue(DownloadStatus.isTerminal(DownloadStatus.COMPLETED))
        assertTrue(DownloadStatus.isTerminal(DownloadStatus.FAILED))
        assertTrue(DownloadStatus.isTerminal(DownloadStatus.CANCELLED))
        assertFalse(DownloadStatus.isTerminal(DownloadStatus.QUEUED))
        assertFalse(DownloadStatus.isTerminal(DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStatus.isTerminal("UNKNOWN"))
    }

    @Test
    fun testActiveOrQueuedStates() {
        assertTrue(DownloadStatus.isActiveOrQueued(DownloadStatus.QUEUED))
        assertTrue(DownloadStatus.isActiveOrQueued(DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStatus.isActiveOrQueued(DownloadStatus.COMPLETED))
        assertFalse(DownloadStatus.isActiveOrQueued(DownloadStatus.FAILED))
        assertFalse(DownloadStatus.isActiveOrQueued(DownloadStatus.CANCELLED))
        assertFalse(DownloadStatus.isActiveOrQueued("UNKNOWN"))
    }

    @Test
    fun testNotificationTextFormatting() {
        assertNull(DownloadCoordinator.formatActiveNotificationText(0, 0))
        assertEquals("Downloading 1 item...", DownloadCoordinator.formatActiveNotificationText(1, 0))
        assertEquals("Downloading 1 item(s), 2 queued", DownloadCoordinator.formatActiveNotificationText(1, 2))
        assertEquals("1 item queued", DownloadCoordinator.formatActiveNotificationText(0, 1))

        assertNull(DownloadCoordinator.formatCompletionNotificationText(0, 0))
        assertEquals("Download complete" to "1 item downloaded", DownloadCoordinator.formatCompletionNotificationText(1, 0))
        assertEquals("Downloads complete" to "3 items downloaded", DownloadCoordinator.formatCompletionNotificationText(3, 0))
        assertEquals("Downloads finished" to "2 completed, 1 failed", DownloadCoordinator.formatCompletionNotificationText(2, 1))
        assertEquals("Download failed" to "1 item failed", DownloadCoordinator.formatCompletionNotificationText(0, 1))
    }
}
