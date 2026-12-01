package app.melobox.data.mediastore

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRefresherTest {

    private fun result(n: Int) = SyncResult(scanned = n, written = 0, markedUnavailable = 0)

    @Test
    fun changeDuringScanTriggersExactlyOneMorePass() = runTest(UnconfinedTestDispatcher()) {
        var runs = 0
        var gate = CompletableDeferred<Unit>()
        val refresher = LibraryRefresher({ runs++; gate.await(); result(runs) }, this)

        refresher.rescan()
        assertTrue(refresher.scanning.value)
        // Three changes arrive while the first scan is still running.
        refresher.rescan(); refresher.rescan(); refresher.rescan()

        val first = gate
        gate = CompletableDeferred()
        first.complete(Unit)
        runCurrent()
        assertEquals("one extra pass for all three changes", 2, runs)

        gate.complete(Unit)
        runCurrent()
        assertEquals(2, runs)
        assertFalse(refresher.scanning.value)
        assertEquals(2, refresher.lastResult.value?.scanned)
    }

    @Test
    fun failureIsReportedAndDoesNotStopLaterScans() = runTest(UnconfinedTestDispatcher()) {
        var fail = true
        val refresher = LibraryRefresher({ if (fail) error("disk gone") else result(5) }, this)

        refresher.rescan()
        assertEquals("disk gone", refresher.lastError.value)
        assertFalse(refresher.scanning.value)

        fail = false
        refresher.rescan()
        assertEquals(null, refresher.lastError.value)
        assertEquals(5, refresher.lastResult.value?.scanned)
    }
}
