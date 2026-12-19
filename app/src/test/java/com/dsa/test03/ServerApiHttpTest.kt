package com.dsa.test03

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference

/**
 * android.jar 만으로 컴파일되는 순수 java.net 기반 미니 HTTP 서버.
 * (com.sun.net.httpserver 는 안드로이드 단위 테스트 컴파일 경로에 없습니다.)
 */
private class MiniHttpServer(private val handler: (Req) -> Resp) : Closeable {
    data class Req(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String
    )

    data class Resp(val code: Int, val body: String)

    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    @Volatile
    private var running = true
    // 테스트마다 요청이 하나뿐이라 연결을 순서대로 처리합니다 (스레드를 아껴 자원 한계에서도 안정적).
    private val acceptThread = Thread {
        while (running) {
            val socket = try {
                server.accept()
            } catch (e: Exception) {
                break
            }
            handle(socket)
        }
    }.apply {
        isDaemon = true
        start()
    }

    val port: Int get() = server.localPort

    private fun handle(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = 4000
                val input = s.getInputStream().buffered()
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }
                val length = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 65536) ?: 0
                val bodyBytes = ByteArray(length)
                var read = 0
                while (read < length) {
                    val r = input.read(bodyBytes, read, length - read)
                    if (r < 0) break
                    read += r
                }
                val body = String(bodyBytes, 0, read, Charsets.UTF_8)
                val resp = handler(Req(parts[0], parts[1], headers, body))
                val respBytes = resp.body.toByteArray(Charsets.UTF_8)
                val out = s.getOutputStream()
                val head = "HTTP/1.1 " + resp.code + " " + statusText(resp.code) + "\r\n" +
                    "Content-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: " + respBytes.size + "\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray(Charsets.US_ASCII))
                out.write(respBytes)
                out.flush()
            }
        } catch (e: Exception) {
            // 테스트 중 연결 종료 오류는 무시
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 8192) return sb.toString()
        }
    }

    private fun statusText(code: Int): String = when (code) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        else -> "Status"
    }

    override fun close() {
        running = false
        try {
            server.close()
        } catch (e: Exception) {
            // ignore
        }
        acceptThread.interrupt()
    }
}

class ServerApiHttpTest {

    private lateinit var server: MiniHttpServer
    private var port: Int = 0
    private val lastTokenHeader = AtomicReference<String?>(null)
    private val lastActionBody = AtomicReference<String?>(null)
    private val lastActionMethod = AtomicReference<String?>(null)

    @Before
    fun setUp() {
        server = MiniHttpServer { req ->
            when {
                req.path == "/status" -> {
                    lastTokenHeader.set(req.headers["x-status-token"])
                    if (req.headers["x-status-token"] != "secret-token") {
                        MiniHttpServer.Resp(401, "")
                    } else {
                        MiniHttpServer.Resp(
                            200,
                            """{"online":true,"version":2,"cpu_percent":12.5,"mem_percent":40.0,"disk_percent":55.0,
                               "uptime_seconds":3600,"net_rx_bps":2048,"net_tx_bps":1024,
                               "services":["myapi"],"logs":["ok log"]}"""
                        )
                    }
                }
                req.path == "/plain" -> MiniHttpServer.Resp(200, "plain text response")
                req.path == "/err" -> MiniHttpServer.Resp(500, "{\"error\":\"boom\"}")
                req.path == "/slow" -> {
                    try {
                        Thread.sleep(600)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    MiniHttpServer.Resp(200, "{\"online\":true}")
                }
                req.path == "/action" -> {
                    lastActionMethod.set(req.method)
                    lastActionBody.set(req.body)
                    when {
                        req.headers["x-status-token"] != "secret-token" ->
                            MiniHttpServer.Resp(401, "")
                        req.body.contains("restart_service:myapi") ->
                            MiniHttpServer.Resp(200, "{\"ok\":true,\"message\":\"myapi 재시작 완료\"}")
                        req.body.contains("restart_container:bad") ->
                            MiniHttpServer.Resp(502, "{\"ok\":false,\"message\":\"docker 실패\"}")
                        else ->
                            MiniHttpServer.Resp(400, "{\"ok\":false,\"message\":\"동작 형식이 올바르지 않습니다\"}")
                    }
                }
                else -> MiniHttpServer.Resp(404, "")
            }
        }
        port = server.port
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun config(path: String = "/status", token: String = "secret-token"): ServerConfig =
        ServerConfig("id", "test", "127.0.0.1", port, path, token)

    @Test
    fun fetch_success_sendsTokenAndParsesJson() {
        val s = ServerApi.fetch(config(), connectTimeoutMs = 1000, readTimeoutMs = 2000)
        assertTrue(s.online)
        assertEquals("secret-token", lastTokenHeader.get())
        assertEquals(12.5, s.cpuPercent!!, 0.001)
        assertEquals(40.0, s.memPercent!!, 0.001)
        assertEquals(3600L, s.uptimeSeconds)
        assertEquals(2048.0, s.netRxBps!!, 0.001)
        assertEquals(listOf("myapi"), s.services)
        assertEquals(listOf("ok log"), s.logs)
        assertTrue(s.latencyMs >= 0)
        assertNull(s.error)
    }

    @Test
    fun fetch_withoutToken_doesNotSendTokenHeader() {
        val s = ServerApi.fetch(config(token = ""), connectTimeoutMs = 1000, readTimeoutMs = 1000)
        assertFalse(s.online)
        assertNull(lastTokenHeader.get())
        assertEquals("HTTP 401", s.error)
        assertEquals("토큰 불일치 (401)", StatusLogic.errorReason(s.error))
    }

    @Test
    fun fetch_wrongToken_returns401Offline() {
        val s = ServerApi.fetch(config(token = "wrong"), connectTimeoutMs = 1000, readTimeoutMs = 1000)
        assertFalse(s.online)
        assertEquals("HTTP 401", s.error)
    }

    @Test
    fun fetch_http500_returnsOfflineWithHttpCode() {
        val s = ServerApi.fetch(config(path = "/err"), connectTimeoutMs = 1000, readTimeoutMs = 1000)
        assertFalse(s.online)
        assertEquals("HTTP 500", s.error)
        assertTrue(s.latencyMs >= 0)
    }

    @Test
    fun fetch_plainTextSuccess_isOnlineWithoutMetrics() {
        val s = ServerApi.fetch(config(path = "/plain"), connectTimeoutMs = 1000, readTimeoutMs = 1000)
        assertTrue(s.online)
        assertNull(s.cpuPercent)
    }

    @Test
    fun fetch_timesOutOnSlowServer() {
        val start = System.currentTimeMillis()
        val s = ServerApi.fetch(config(path = "/slow"), connectTimeoutMs = 500, readTimeoutMs = 150)
        val elapsed = System.currentTimeMillis() - start
        assertFalse(s.online)
        assertEquals("응답 시간 초과", s.error)
        assertTrue("timeout must be bounded, was $elapsed ms", elapsed < 5000)
    }

    @Test
    fun fetch_connectionRefused_isHandledAsOffline() {
        val freePort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val cfg = ServerConfig("id", "closed", "127.0.0.1", freePort, "/status", "tok")
        val s = ServerApi.fetch(cfg, connectTimeoutMs = 500, readTimeoutMs = 500)
        assertFalse(s.online)
        assertNotNull(s.error)
        assertTrue(s.error!!.isNotBlank())
    }

    @Test
    fun fetch_malformedHost_isHandledAsOffline() {
        val cfg = ServerConfig("id", "bad host", "bad host", 8088, "/status", "")
        val s = ServerApi.fetch(cfg, connectTimeoutMs = 200, readTimeoutMs = 200)
        assertFalse(s.online)
        assertNotNull(s.error)
    }

    @Test
    fun executeAction_postsJsonWithTokenAndParsesSuccess() {
        val result = ServerApi.executeAction(config(), "restart_service:myapi", 1000, 2000)
        assertTrue(result.ok)
        assertEquals("myapi 재시작 완료", result.message)
        assertEquals("POST", lastActionMethod.get())
        val body = lastActionBody.get()!!
        assertTrue(body.contains("\"id\""))
        assertTrue(body.contains("restart_service:myapi"))
    }

    @Test
    fun executeAction_failureMessageFromServerIsKept() {
        val result = ServerApi.executeAction(config(), "restart_container:bad", 1000, 2000)
        assertFalse(result.ok)
        assertEquals("docker 실패", result.message)
    }

    @Test
    fun executeAction_unauthorizedAndBlankId() {
        val badToken = ServerApi.executeAction(config(token = "nope"), "restart_service:myapi", 1000, 1000)
        assertFalse(badToken.ok)
        assertEquals("토큰 불일치 (401)", badToken.message)

        val blank = ServerApi.executeAction(config(), "   ", 1000, 1000)
        assertFalse(blank.ok)
        assertTrue(blank.message.isNotBlank())
    }
}
