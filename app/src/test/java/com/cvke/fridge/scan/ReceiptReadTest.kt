// Check the lifetime of the receipt photo when recognition is slow or fails.
package com.cvke.fridge.scan

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ReceiptReadTest {
    @Test(timeout = 5_000)
    fun timeoutAllowsANewReadBeforeTheOldPhotoCanBeReleased() = runBlocking {
        var releases = 0
        lateinit var late: (String?) -> Unit
        val timedOut = withTimeoutOrNull(100) {
            awaitReceiptRead<String>({ releases++ }) { late = it }
        }
        assertNull(timedOut)
        assertEquals(0, releases)
        val current = awaitReceiptRead<String>({ releases++ }) { it("current") }
        assertEquals(1, releases)
        late("previous")
        late(null)
        assertEquals(2, releases)
        assertEquals("current", current)
    }

    @Test(timeout = 5_000)
    fun navigatingAwayCancelsTheWaitAndDoesNotRecycleThePhotoInUse() = runBlocking {
        var releases = 0
        var review: String? = null
        lateinit var complete: (String?) -> Unit
        val capture = launch(start = CoroutineStart.UNDISPATCHED) {
            review = awaitReceiptRead({ releases++ }) { complete = it }
        }
        capture.cancelAndJoin()
        assertEquals(0, releases)
        complete("late")
        assertEquals(1, releases)
        assertNull(review)
    }

    @Test
    fun failedSetupAndFailedReadsReleaseEachPhotoOnce() {
        var releases = 0
        assertThrows(IllegalStateException::class.java) {
            runBlocking { awaitReceiptRead<String>({ releases++ }) { error("unavailable") } }
        }
        assertEquals(1, releases)
        assertNull(runBlocking { awaitReceiptRead<String>({ releases++ }) { it(null) } })
        assertEquals(2, releases)
    }
}
