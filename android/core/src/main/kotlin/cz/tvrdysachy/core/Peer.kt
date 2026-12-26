package cz.tvrdysachy.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/** Messages of the phone-to-phone protocol; one text line each. */
sealed interface PeerMsg {
    data class Hello(val name: String) : PeerMsg
    /** Sent by the host: [hostWhite] colour of the host, clock settings for both sides. */
    data class Start(val hostWhite: Boolean, val timeMin: Int, val incSec: Int) : PeerMsg
    data class Move(val uci: String) : PeerMsg
    data object Resign : PeerMsg
    /** The sender's clock ran out, so the sender lost. */
    data object Flag : PeerMsg

    fun encode(): String = when (this) {
        is Hello -> "HELLO ${name.replace('\n', ' ')}"
        is Start -> "START ${if (hostWhite) 1 else 0} $timeMin $incSec"
        is Move -> "MOVE $uci"
        Resign -> "RESIGN"
        Flag -> "FLAG"
    }

    companion object {
        fun decode(line: String): PeerMsg? {
            val p = line.trim().split(" ", limit = 2)
            return when (p[0]) {
                "HELLO" -> Hello(p.getOrElse(1) { "Přítel" })
                "START" -> p.getOrNull(1)?.split(" ")?.takeIf { it.size == 3 }?.let {
                    val t = it[1].toIntOrNull(); val i = it[2].toIntOrNull()
                    if (t == null || i == null) null else Start(it[0] == "1", t, i)
                }
                "MOVE" -> p.getOrNull(1)?.takeIf { it.length in 4..5 }?.let { Move(it) }
                "RESIGN" -> Resign
                "FLAG" -> Flag
                else -> null
            }
        }
    }
}

/** A connected opponent. Blocking I/O: call [receive] from a background thread. */
class PeerLink(private val socket: Socket) : AutoCloseable {
    private val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
    private val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
    val remoteHost: String get() = socket.inetAddress?.hostAddress ?: ""

    @Synchronized fun send(m: PeerMsg) { writer.write(m.encode()); writer.newLine(); writer.flush() }

    /** Next valid message, or null when the connection is closed. Unknown lines are skipped. */
    fun receive(): PeerMsg? {
        while (true) {
            val line = try { reader.readLine() } catch (e: java.io.IOException) { null } ?: return null
            PeerMsg.decode(line)?.let { return it }
        }
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        const val DEFAULT_PORT = 5050

        fun connect(host: String, port: Int = DEFAULT_PORT, timeoutMs: Int = 8000): PeerLink {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.tcpNoDelay = true
            return PeerLink(s)
        }

        /** IPv4 addresses of this device on local networks (Wi-Fi, hotspot). */
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filter { it is java.net.Inet4Address && !it.isLoopbackAddress }
                .map { it.hostAddress!! }
        }.getOrDefault(emptyList())
    }
}

/** Listens for one friend. */
class PeerServer(port: Int = PeerLink.DEFAULT_PORT) : AutoCloseable {
    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
    val port: Int get() = server.localPort

    /** Blocks until someone connects; throws when [close] is called meanwhile. */
    fun accept(): PeerLink { val s = server.accept(); s.tcpNoDelay = true; return PeerLink(s) }

    override fun close() { runCatching { server.close() } }
}
