package com.automation.core

import com.automation.core.threading.ThreadSafeReportCollector
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Tag("offline")
class CollectorTests {
    private val collector = ThreadSafeReportCollector()

    @Test
    fun `clear resets durations distributions and errors together`() {
        val empty = collector.getStatistics()
        collector.recordRequest("1", "GET", "/", 200, 3)
        collector.recordRequest("2", "POST", "/", 503, 7)
        collector.recordError("3", IllegalStateException("test"))
        val stats = collector.getStatistics()
        assertEquals(5L, stats.averageDuration)
        assertEquals(3L, stats.minDuration)
        assertEquals(7L, stats.maxDuration)
        assertEquals(1L, stats.totalErrors)
        assertEquals(mapOf(200 to 1L, 503 to 1L), stats.statusCodeDistribution)
        collector.clear()
        assertEquals(empty, collector.getStatistics())
        assertEquals(0, collector.getErrors().size)
        assertEquals(0, collector.getMetrics().size)
    }

    @Test
    fun `parallel snapshots agree with both distributions`() {
        val start = CyclicBarrier(3)
        Executors.newFixedThreadPool(2).use { pool ->
            val writers =
                listOf("GET", "POST").map { method ->
                    pool.submit {
                        start.await(5, TimeUnit.SECONDS)
                        repeat(1000) { collector.recordRequest("$method-$it", method, "/", 200, 4) }
                    }
                }
            start.await(5, TimeUnit.SECONDS)
            repeat(50) {
                val stats = collector.getStatistics()
                assertEquals(stats.totalRequests, stats.statusCodeDistribution.values.sum())
                assertEquals(stats.totalRequests, stats.methodDistribution.values.sum())
                if (stats.totalRequests > 0) assertEquals(4L, stats.averageDuration)
            }
            writers.forEach { it.get(10, TimeUnit.SECONDS) }
        }
        val stats = collector.getStatistics()
        assertEquals(2000L, stats.totalRequests)
        assertEquals(mapOf("GET" to 1000L, "POST" to 1000L), stats.methodDistribution)
        assertEquals(2, stats.uniqueThreads)
    }
}
