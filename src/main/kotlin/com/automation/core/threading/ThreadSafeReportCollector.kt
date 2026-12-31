package com.automation.core.threading

import io.qameta.allure.Allure
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mu.KotlinLogging
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

private val logger = KotlinLogging.logger {}

/**
 * Thread-safe collector for API request metrics.
 */
class ThreadSafeReportCollector {
    private val metrics = mutableListOf<RequestMetric>()
    private val errors = mutableListOf<ErrorRecord>()
    private val lock = ReentrantReadWriteLock()

    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

    fun recordRequest(
        requestId: String,
        method: String,
        path: String,
        statusCode: Int,
        duration: Long,
        threadName: String = Thread.currentThread().name,
        requestBody: String? = null,
        responseBody: String? = null,
    ) {
        val metric =
            RequestMetric(
                requestId = requestId,
                method = method,
                path = path,
                statusCode = statusCode,
                duration = duration,
                threadName = threadName,
                timestamp = System.currentTimeMillis(),
                requestBody = requestBody,
                responseBody = responseBody?.take(1000),
            )

        lock.write {
            metrics.add(metric)
        }

        logger.trace { "Recorded request: $method $path -> $statusCode (${duration}ms) on $threadName" }
    }

    fun recordError(
        requestId: String,
        exception: Throwable,
        method: String? = null,
        path: String? = null,
    ) {
        val errorRecord =
            ErrorRecord(
                requestId = requestId,
                errorType = exception::class.simpleName ?: "Unknown",
                message = exception.message ?: "No message",
                stackTrace = exception.stackTraceToString().take(2000),
                method = method,
                path = path,
                threadName = Thread.currentThread().name,
                timestamp = System.currentTimeMillis(),
            )

        lock.write {
            errors.add(errorRecord)
        }

        logger.warn { "Recorded error for request $requestId: ${exception.message}" }
    }

    fun getMetrics(): List<RequestMetric> {
        return lock.read { metrics.toList() }
    }

    fun getErrors(): List<ErrorRecord> {
        return lock.read { errors.toList() }
    }

    fun getStatistics(): MetricStatistics {
        val (requests, errorCount) = lock.read { metrics.toList() to errors.size }
        return summarize(requests, errorCount)
    }

    private fun summarize(
        requests: List<RequestMetric>,
        errorCount: Int,
    ): MetricStatistics {
        val total = requests.size.toLong()
        return MetricStatistics(
            totalRequests = total,
            totalErrors = errorCount.toLong(),
            averageDuration = if (total == 0L) 0 else requests.sumOf { it.duration } / total,
            minDuration = requests.minOfOrNull { it.duration } ?: 0,
            maxDuration = requests.maxOfOrNull { it.duration } ?: 0,
            statusCodeDistribution = requests.groupingBy { it.statusCode }.eachCount().mapValues { it.value.toLong() },
            methodDistribution = requests.groupingBy { it.method }.eachCount().mapValues { it.value.toLong() },
            uniqueThreads = requests.map { it.threadName }.toSet().size,
        )
    }

    fun generateAllureAttachments() {
        val (metrics, errors) = lock.read { metrics.toList() to errors.toList() }
        val stats = summarize(metrics, errors.size)

        if (metrics.isNotEmpty()) {
            Allure.addAttachment(
                "API Metrics",
                "application/json",
                json.encodeToString(metrics),
                ".json",
            )
        }

        if (errors.isNotEmpty()) {
            Allure.addAttachment(
                "API Errors",
                "application/json",
                json.encodeToString(errors),
                ".json",
            )
        }

        Allure.addAttachment(
            "Metrics Summary",
            "application/json",
            json.encodeToString(stats),
            ".json",
        )

        logger.info { "Generated Allure attachments: ${metrics.size} requests, ${errors.size} errors" }
    }

    fun clear() {
        lock.write {
            metrics.clear()
            errors.clear()
        }
        logger.debug { "Report collector cleared" }
    }
}

@Serializable
data class RequestMetric(
    val requestId: String,
    val method: String,
    val path: String,
    val statusCode: Int,
    val duration: Long,
    val threadName: String,
    val timestamp: Long,
    val requestBody: String? = null,
    val responseBody: String? = null,
)

@Serializable
data class ErrorRecord(
    val requestId: String,
    val errorType: String,
    val message: String,
    val stackTrace: String,
    val method: String?,
    val path: String?,
    val threadName: String,
    val timestamp: Long,
)

@Serializable
data class MetricStatistics(
    val totalRequests: Long,
    val totalErrors: Long,
    val averageDuration: Long,
    val minDuration: Long,
    val maxDuration: Long,
    val statusCodeDistribution: Map<Int, Long>,
    val methodDistribution: Map<String, Long>,
    val uniqueThreads: Int,
)
