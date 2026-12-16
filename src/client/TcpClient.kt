package client

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
    private val incomingMessages = LinkedBlockingQueue<JsonObject>(256)

    @Volatile
    private var connected = false

    @Volatile
    private var authenticated = false

    private var heartbeatExecutor: ScheduledExecutorService? = null

    fun connect() {
        val newSocket = sslContext.socketFactory
            .createSocket(host, port) as SSLSocket

        try {
            newSocket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")

            // Verifica que el certificat també correspon al nom del servidor.
            val parameters = newSocket.sslParameters
            parameters.endpointIdentificationAlgorithm = "HTTPS"
            newSocket.sslParameters = parameters

            newSocket.startHandshake()
            socket = newSocket
            writer = BufferedWriter(
                OutputStreamWriter(newSocket.outputStream, StandardCharsets.UTF_8)
            )
            connected = true

            Thread {
                try {
                    val reader = BufferedReader(
                        InputStreamReader(newSocket.inputStream, StandardCharsets.UTF_8)
                    )

                    while (connected) {
                        val line = reader.readLine() ?: break
                        if (line.toByteArray(StandardCharsets.UTF_8).size > MAX_MESSAGE_SIZE) {
                            throw IllegalArgumentException("Missatge massa gran")
                        }

                        val message = JsonParser.parseString(line).asJsonObject
                        enqueueIncoming(message)
                    }
                } catch (e: Exception) {
                    if (connected) {
                        val error = JsonObject().apply {
                            addProperty("type", "CLIENT_ERROR")
                            addProperty("message", e.message ?: "Error de connexió")
                        }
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

            println("Connexió TCP/TLS establerta i certificat verificat")
        } catch (e: Exception) {
            connected = false
            runCatching { newSocket.close() }
            throw e
        }
    }


    private fun enqueueIncoming(message: JsonObject) {
        val type = message.get("type")?.asString

        // La telemetria és freqüent: conservem només la més recent pendent.
        if (type == "TELEMETRY") {
            incomingMessages.removeIf { it.get("type")?.asString == "TELEMETRY" }
            incomingMessages.offer(message)
            return
        }

        // Si la cua és plena, descartem telemetria abans que notificacions importants.
        if (!incomingMessages.offer(message)) {
            incomingMessages.removeIf { it.get("type")?.asString == "TELEMETRY" }
            incomingMessages.put(message)
        }
    }

    @Synchronized
    fun send(message: JsonObject) {
        check(connected) { "El client no està connectat" }

        val json = gson.toJson(message)
        require(json.toByteArray(StandardCharsets.UTF_8).size <= MAX_MESSAGE_SIZE) {
            "El missatge supera els 8192 bytes"
        }

        writer?.apply {
            write(json)
            newLine()
            flush()
        }
    }

    fun receive(timeoutMs: Long = 5000): JsonObject? =
        incomingMessages.poll(timeoutMs, TimeUnit.MILLISECONDS)

    fun sendHeartbeat() {
        if (!connected || !authenticated) return
        send(JsonObject().apply { addProperty("type", "PING") })
    }

    @Synchronized
    fun startHeartbeat() {
        if (!connected || !authenticated || heartbeatExecutor != null) return

        heartbeatExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "tcp-client-heartbeat").apply { isDaemon = true }
        }

        heartbeatExecutor?.scheduleAtFixedRate(
            {
                try {
                    sendHeartbeat()
                } catch (e: Exception) {
                    println("Error enviant heartbeat: ${e.message}")
                }
            },
            HEARTBEAT_INTERVAL_MS,
            HEARTBEAT_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )
        println("Heartbeat automàtic iniciat")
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
            println("Error tancant la connexió: ${e.message}")
        }

        writer = null
        socket = null
        println("Client desconnectat")
    }
}
