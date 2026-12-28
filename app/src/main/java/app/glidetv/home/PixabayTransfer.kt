package app.glidetv.home

import android.util.Base64
import app.glidetv.engine.adb.PairingServer
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/** One local submission. The QR fragment is not part of the HTTP request.
 * The form itself is served over HTTP, so this is for trusted LANs only. */
internal class PixabayTransfer(private val html: String, private val receive: (String) -> Unit) : Closeable {
    private val secret = ByteArray(32).also(SecureRandom()::nextBytes)
    private val address = InetAddress.getByName(checkNotNull(PairingServer.lanAddress()))
    private val server = ServerSocket(0, 3, address)
    private val origin = "http://${address.hostAddress}:${server.localPort}"
    private val path = "/" + ByteArray(16).also(SecureRandom()::nextBytes).token()
    @Volatile private var active: Socket? = null
    private fun ByteArray.token() = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    fun start(): String {
        thread(isDaemon = true, name = "glide-key-input") {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                active = socket
                val value = runCatching { socket.use { if (!server.isClosed) handle(it) else null } }.getOrNull()
                active = null
                if (value != null && !server.isClosed) {
                    close()
                    receive(value)
                    break
                }
            }
        }
        return "$origin$path#${secret.token()}"
    }

    private fun handle(socket: Socket): String? {
        require(socket.inetAddress.isSiteLocalAddress)
        socket.soTimeout = 3500
        val input = DataInputStream(socket.getInputStream())
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) {
            require(header.length < 8192)
            header.append(input.readUnsignedByte().toChar())
        }
        val lines = header.toString().split("\r\n")
        val fields = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        require(fields["host"] == origin.removePrefix("http://"))
        val value = when (lines.first()) {
            "GET $path HTTP/1.1" -> null
            "POST $path HTTP/1.1" -> {
                require(fields["origin"] == origin && fields["content-type"] == "application/octet-stream")
                val length = fields.getValue("content-length").toInt()
                require(length in 44..128)
                val body = ByteArray(length).also { input.readFully(it) }
                decrypt(secret, body)
            }
            else -> error("Unknown path")
        }
        val bytes = (if (value == null) html else "OK").toByteArray()
        val headers = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; " +
            "connect-src 'self'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n" +
            "Connection: close\r\nContent-Length: ${bytes.size}\r\n\r\n"
        socket.getOutputStream().apply { write(headers.toByteArray()); write(bytes); flush() }
        return value
    }

    override fun close() {
        runCatching { server.close() }
        runCatching { active?.close() }
        secret.fill(0)
    }

    companion object {
        fun decrypt(secret: ByteArray, body: ByteArray): String {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, body, 0, 12))
            val value = String(cipher.doFinal(body, 12, body.size - 12), Charsets.UTF_8)
            require(Pixabay.keyPattern.matches(value))
            return value
        }
    }
}
