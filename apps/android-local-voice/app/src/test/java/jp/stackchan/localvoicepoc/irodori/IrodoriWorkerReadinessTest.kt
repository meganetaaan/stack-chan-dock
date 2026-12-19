package jp.stackchan.localvoicepoc.irodori

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrodoriWorkerReadinessTest {
    @Test fun stopsBeforeReadyWithoutPublishingOldDataAndAllowsAFreshWorker() = runBlocking {
        val executor = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        var publishedOld = false
        try {
            val interrupted = launch(Dispatchers.Default) {
                awaitWorkerReady(executor, stopped::countDown) {
                    entered.countDown()
                    check(stopped.await(10, TimeUnit.SECONDS))
                    "old"
                }
                publishedOld = true
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            withTimeout(1000) { interrupted.cancelAndJoin() }
            assertEquals(0L, stopped.count)
            assertFalse(publishedOld)
            assertEquals("fresh", withTimeout(1000) {
                awaitWorkerReady(executor, {}) { "fresh" }
            })
        } finally {
            executor.shutdownNow()
        }
    }
}
