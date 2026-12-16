
package client

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Gson
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

class TcpClient(
    private val sslContext: SSLContext,
    private val host: String = "localhost",
    private val port: Int = 9000
) {

    companion object {
        private const val MAX_MESSAGE_SIZE = 8192
        private const val HEARTBEAT_INTERVAL_MS = 5000L
    }

    private var socket: SSLSocket? = null
    private var writer: BufferedWriter? = null

    private val gson = Gson()

    private val incomingMessages =
        LinkedBlockingQueue<JsonObject>()

    @Volatile
    private var connected = false

    @Volatile
    private var authenticated = false

    private var heartbeatExecutor: ScheduledExecutorService? = null

    fun connect() {

        val newSocket = sslContext.socketFactory
            .createSocket(host, port) as SSLSocket

        try {
            newSocket.enabledProtocols =
                arrayOf("TLSv1.3", "TLSv1.2")

            newSocket.startHandshake()

            socket = newSocket

            writer = BufferedWriter(
                OutputStreamWriter(
                    newSocket.outputStream,
                    StandardCharsets.UTF_8
                )
            )

            connected = true

            Thread {
                try {
                    val reader = BufferedReader(
                        InputStreamReader(
                            newSocket.inputStream,
                            StandardCharsets.UTF_8
                        )
                    )

                    while (connected) {

                        val line = reader.readLine() ?: break

                        if (line.toByteArray(StandardCharsets.UTF_8).size >
                            MAX_MESSAGE_SIZE
                        ) {
                            throw IllegalArgumentException(
                                "Mensaje demasiado grande"
                            )
                        }

                        val message = JsonParser
                            .parseString(line)
                            .asJsonObject

                        incomingMessages.put(message)
                    }

                } catch (e: Exception) {

                    if (connected) {
                        val error = JsonObject()
                        error.addProperty("type", "CLIENT_ERROR")
                        error.addProperty("message", e.message)
                        incomingMessages.offer(error)
                    }

                } finally {
                    connected = false
                    authenticated = false
                    stopHeartbeat()
                }

            }.apply {
                name = "tcp-client-reader"
                isDaemon = true
                start()
            }

            println("Conexión TCP/TLS establecida")

        } catch (e: Exception) {
            connected = false
            newSocket.close()
            throw e
        }
    }

    @Synchronized
    fun send(message: JsonObject) {

        check(connected) {
            "El cliente no está conectado"
        }

        val json = gson.toJson(message)

        require(
            json.toByteArray(StandardCharsets.UTF_8).size <=
                    MAX_MESSAGE_SIZE
        ) {
            "El mensaje supera los 8192 bytes"
        }

        writer?.apply {
            write(json)
            newLine()
            flush()
        }
    }

    fun receive(timeoutMs: Long = 5000): JsonObject? {

        return incomingMessages.poll(
            timeoutMs,
            TimeUnit.MILLISECONDS
        )
    }

    fun sendHeartbeat() {

        if (!connected || !authenticated) return

        val message = JsonObject()
        message.addProperty("type", "PING")

        send(message)
    }

    // Inicia los PING automáticos después de autenticar
    @Synchronized
    fun startHeartbeat() {

        if (!connected || !authenticated) return

        if (heartbeatExecutor != null) return

        heartbeatExecutor =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "tcp-client-heartbeat").apply {
                    isDaemon = true
                }
            }

        heartbeatExecutor?.scheduleAtFixedRate(
            {
                try {
                    sendHeartbeat()
                } catch (e: Exception) {
                    println("Error enviando heartbeat: ${e.message}")
                }
            },
            HEARTBEAT_INTERVAL_MS,
            HEARTBEAT_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )

        println("Heartbeat automático iniciado")
    }

    fun markAuthenticated() {
        authenticated = true
        startHeartbeat()
    }

    @Synchronized
    fun stopHeartbeat() {
        heartbeatExecutor?.shutdownNow()
        heartbeatExecutor = null
    }

    fun isConnected(): Boolean = connected

    fun close() {

        authenticated = false
        stopHeartbeat()
        connected = false

        try {
            writer?.close()
            socket?.close()
        } catch (e: Exception) {
            println("Error cerrando la conexión: ${e.message}")
        }

        writer = null
        socket = null

        println("Cliente desconectado")
    }
}
