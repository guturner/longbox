package com.guturner.longbox.server

import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * A server on this machine that sends each of [answers] once, as JSON on kept-alive connections, then hangs up without
 * a word on every request after. For what a client does when a connection it's reusing is dropped: OkHttp would resend
 * the request by itself on a new one, behind the rate limiters' back, unless it's told not to.
 */
class DroppedConnections(vararg answers: String) : AutoCloseable {
    private val requests = AtomicInteger()
    private val socket = ServerSocket(0)

    val url = "http://127.0.0.1:${socket.localPort}"

    /** How many requests arrived, answered or not. */
    val requestCount: Int get() = requests.get()

    init {
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val connection = socket.accept()
                    thread(isDaemon = true) {
                        connection.use {
                            val input = it.getInputStream().bufferedReader()
                            while (true) {
                                val head = generateSequence { input.readLine() }.takeWhile { line -> line.isNotEmpty() }.toList()
                                if (head.isEmpty()) break
                                val length =
                                    head.firstOrNull { line -> line.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt()
                                        ?: 0
                                repeat(length) { input.read() }
                                val body = answers.getOrNull(requests.getAndIncrement()) ?: break
                                val answer = body.toByteArray()
                                val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${answer.size}\r\n\r\n"
                                it.getOutputStream().write(headers.toByteArray() + answer)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun close() = socket.close()
}
