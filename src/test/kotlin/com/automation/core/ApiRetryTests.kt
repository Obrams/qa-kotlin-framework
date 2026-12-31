package com.automation.core

import com.automation.core.api.ApiClient
import com.automation.core.api.ApiResponse
import com.automation.core.threading.ThreadSafeReportCollector
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

@Tag("offline")
class ApiRetryTests {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val calls = AtomicInteger()
    private val collector = ThreadSafeReportCollector()

    private fun client(
        vararg statuses: Int,
        retries: Long = 1,
    ): ApiClient {
        server.createContext("/") { exchange ->
            exchange.use {
                it.requestBody.readAllBytes()
                val index = calls.getAndIncrement()
                val status = statuses.getOrElse(index) { 200 }
                val bytes = "\"attempt-$index\"".toByteArray()
                it.responseHeaders.add("Content-Type", "application/json")
                it.responseHeaders.add("X-Attempt", index.toString())
                it.sendResponseHeaders(status, bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
        server.start()
        return ApiClient("http://127.0.0.1:${server.address.port}", collector, maxRetries = retries)
    }

    @AfterEach
    fun stop() {
        server.stop(0)
    }

    @ParameterizedTest
    @ValueSource(ints = [408, 429, 500, 502, 503, 504])
    fun `GET retries transient responses and records only the final result`(status: Int) {
        assertEquals("attempt-1", client(status).get<String>("/").getOrThrow())
        assertEquals(2, calls.get())
        assertEquals(200, collector.getMetrics().single().statusCode)
    }

    @Test
    fun `exhaustion preserves the last HTTP response`() {
        val error = client(503, 502).get<String>("/") as ApiResponse.HttpError
        assertEquals(2, calls.get())
        assertEquals(502, error.statusCode)
        assertEquals("\"attempt-1\"", error.body)
        assertEquals("1", error.headers.entries.single { it.key.equals("X-Attempt", true) }.value)
        assertEquals(502, collector.getMetrics().single().statusCode)
    }

    @Test
    fun `zero retries returns the first response`() {
        val error = client(503, retries = 0).get<String>("/") as ApiResponse.HttpError
        assertEquals(503, error.statusCode)
        assertEquals(1, calls.get())
    }

    @Test
    fun `GET does not retry missing resources`() {
        val error = client(404).get<String>("/") as ApiResponse.HttpError
        assertEquals(404, error.statusCode)
        assertEquals(1, calls.get())
    }

    @ParameterizedTest
    @ValueSource(strings = ["POST", "PUT", "DELETE"])
    fun `writes are never replayed on transient status`(method: String) {
        val api = client(503)
        val result =
            when (method) {
                "POST" -> api.post<String, String>("/", "data")
                "PUT" -> api.put<String, String>("/", "data")
                else -> api.delete<String>("/")
            }
        assertEquals(503, (result as ApiResponse.HttpError).statusCode)
        assertEquals(1, calls.get())
    }
}
