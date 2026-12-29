package de.hoko.kalender

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class Request(val path: String, val headers: Map<String, String>)
class Reply(val code: Int, val body: String = "", vararg val headers: Pair<String, String>)

/** Kleinster Webserver für die Abo-Tests; das Android-Testumfeld kennt den aus dem JDK nicht. */
class TinyServer : AutoCloseable {
    @Volatile var handler: (Request) -> Reply = { Reply(404) }
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val base = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { c ->
                    val lines = c.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }
                    val headers = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val reply = handler(Request(lines[0].split(' ')[1], headers))
                    val body = reply.body.toByteArray()
                    val head = "HTTP/1.1 ${reply.code} X\r\nConnection: close\r\nContent-Length: ${body.size}\r\n" +
                        reply.headers.joinToString("") { "${it.first}: ${it.second}\r\n" } + "\r\n"
                    c.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
                }
            }
        }
    }

    override fun close() = socket.close()
}
