package com.example.ytsaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadProgressTest {
    @Test fun estimatesDownloadedBytesFromPercentAndTotalSize() {
        val progress = parseDownloadProgressDetails("[download] 25.0% of ~8.00MiB at 1.20MiB/s ETA 00:05", 25f)

        assertEquals(2_097_152L, progress.downloadedBytes)
        assertEquals(8_388_608L, progress.totalBytes)
    }

    @Test fun usesExactTransferredAmountWhenReported() {
        val progress = parseDownloadProgressDetails("[download] 2.00MiB of 8.00MiB", 25f)

        assertEquals(2_097_152L, progress.downloadedBytes)
        assertEquals(8_388_608L, progress.totalBytes)
    }

    @Test fun leavesUnknownTotalsUnestimated() {
        val progress = parseDownloadProgressDetails("[download] 45.0% at 1.20MiB/s ETA 00:05", 45f)

        assertNull(progress.downloadedBytes)
        assertNull(progress.totalBytes)
    }
}
