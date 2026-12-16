
package server

import broker.BrokerCoordinator
import broker.BrokerEvent
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import model.CommandResult
import model.TurnRequestResult
import security.PasswordData
import security.PasswordHasher
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

class BrokerServer(
    private val sslContext: SSLContext,
    private val coordinator: BrokerCoordinator,
    private val port: Int = 9000,
    private val users: Map<String, PasswordData>
) {

    companion object {
        private const val MAX_MESSAGE_SIZE = 8192
    }

    private val gson = Gson()
    private val passwordHasher = PasswordHasher()

    @Volatile
    private var serverSocket: SSLServerSocket? = null

    private val connections =
        ConcurrentHashMap<UUID, SSLSocket>()

    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {

        val socket = sslContext.serverSocketFactory
            .createServerSocket() as SSLServerSocket

        socket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
        socket.bind(InetSocketAddress(port))
        serverSocket = socket

        println("Broker iniciado en puerto $port")

        while (!socket.isClosed) {

            try {
                val client = socket.accept() as SSLSocket

                Thread {
                    handleClient(client)
                }.start()

            } catch (e: Exception) {

                if (!socket.isClosed) {
                    println("Error aceptando cliente: ${e.message}")
                }
            }
        }
    }

    private fun handleClient(socket: SSLSocket) {

        var clientId: UUID? = null

        try {
            socket.use { client ->

                client.startHandshake()

                val reader = BufferedReader(
                    InputStreamReader(
                        client.inputStream,
                        StandardCharsets.UTF_8
                    )
                )

                val writer = BufferedWriter(
                    OutputStreamWriter(
                        client.outputStream,
                        StandardCharsets.UTF_8
                    )
                )

                // Evita que dos tareas mezclen mensajes
                val writeLock = Any()

                fun send(response: JsonObject) {
                    synchronized(writeLock) {
                        writer.write(gson.toJson(response))
                        writer.newLine()
                        writer.flush()
                    }
                }

                fun error(code: String, message: String) {
                    val response = JsonObject()
                    response.addProperty("type", "ERROR")
                    response.addProperty("code", code)
                    response.addProperty("message", message)
                    send(response)
                }

                // Lee los mensajes del cliente
                while (true) {

                    val line = reader.readLine() ?: break

                    if (line.length > MAX_MESSAGE_SIZE) {
                        error("MESSAGE_TOO_LARGE", "Mensaje demasiado grande")
                        break
                    }

                    val message = try {
                        JsonParser.parseString(line).asJsonObject
                    } catch (e: Exception) {
                        error("INVALID_MESSAGE", "JSON incorrecto")
                        continue
                    }

                    val type = message.get("type")?.asString ?: ""

                    when (type) {

                        "AUTH" -> {

                            if (clientId != null) {
                                error(
                                    "ALREADY_AUTHENTICATED",
                                    "El cliente ya está autenticado"
                                )
                                continue
                            }

                            val username =
                                message.get("username")?.asString ?: ""

                            val password =
                                message.get("password")?.asString ?: ""

                            val storedData = users[username]

                            val valid = storedData != null &&
                                    passwordHasher.verifyPassword(
                                        password,
                                        storedData
                                    )

                            val response = JsonObject()
                            response.addProperty("type", "AUTH_RESPONSE")
                            response.addProperty("success", valid)

                            if (valid) {

                                try {
                                    val registered = runBlocking {
                                        coordinator.registerAuthenticated(username)
                                    }

                                    clientId = registered.id
                                    connections[registered.id] = client

                                    response.addProperty(
                                        "message",
                                        "Autenticación correcta"
                                    )

                                    // Escucha las notificaciones del Broker
                                    scope.launch {
                                        for (event in registered.events) {
                                            val notification =
                                                eventToJson(event)

                                            synchronized(writeLock) {
                                                if (!client.isClosed) {
                                                    writer.write(
                                                        gson.toJson(notification)
                                                    )
                                                    writer.newLine()
                                                    writer.flush()
                                                }
                                            }
                                        }
                                    }

                                } catch (e: Exception) {

                                    response.addProperty("success", false)
                                    response.addProperty(
                                        "message",
                                        "No se pudo registrar el cliente"
                                    )
                                }

                            } else {

                                response.addProperty(
                                    "message",
                                    "Usuario o contraseña incorrectos"
                                )
                            }

                            send(response)
                        }

                        "DISCONNECT" -> {
                            send(JsonObject().apply {
                                addProperty("type", "BYE")
                            })
                            break
                        }

                        "PING" -> {
                            if (clientId == null) {
                                error("NOT_AUTHENTICATED", "Inicia sesión primero")
                            } else {
                                val alive = runBlocking {
                                    coordinator.ping(clientId!!)
                                }

                                if (alive) {
                                    send(JsonObject().apply {
                                        addProperty("type", "PONG")
                                    })
                                } else {
                                    error("NOT_AUTHENTICATED", "Cliente desconectado")
                                }
                            }
                        }

                        "REQUEST_TURN" -> {
                            val id = clientId
                            if (id == null) {
                                error("NOT_AUTHENTICATED", "Inicia sesión primero")
                                continue
                            }

                            val result = runBlocking {
                                coordinator.requestTurn(id)
                            }

                            when (result) {
                                is TurnRequestResult.Granted -> {
                                    send(JsonObject().apply {
                                        addProperty("type", "TURN_GRANTED")
                                        addProperty("token", result.session.token.toString())
                                        addProperty("expiresIn", 60)
                                    })
                                }

                                is TurnRequestResult.Queued -> {
                                    send(JsonObject().apply {
                                        addProperty("type", "QUEUE_UPDATE")
                                        addProperty("position", result.position)
                                        addProperty("message", "En cola de espera")
                                    })
                                }

                                TurnRequestResult.AlreadyQueued ->
                                    error("ALREADY_QUEUED", "Ya estás en la cola")

                                TurnRequestResult.AlreadyPilot ->
                                    error("ALREADY_PILOT", "Ya tienes el turno")

                                null ->
                                    error("INTERNAL_ERROR", "No se pudo solicitar el turno")
                            }
                        }

                        "COMMAND" -> {
                            val id = clientId
                            if (id == null) {
                                error("NOT_AUTHENTICATED", "Inicia sesión primero")
                                continue
                            }

                            val token = message.get("token")?.asString ?: ""
                            val command = message.get("command")?.asString ?: ""

                            val result = runBlocking {
                                coordinator.command(id, token, command)
                            }

                            val response = JsonObject()
                            response.addProperty("type", "COMMAND_RESPONSE")
                            response.addProperty("command", command)

                            when (result) {
                                is CommandResult.Success -> {
                                    response.addProperty("success", true)
                                    response.addProperty("message", result.response)
                                }

                                else -> {
                                    response.addProperty("success", false)
                                    response.addProperty("message", result.toString())
                                }
                            }

                            send(response)
                        }

                        "RELEASE_TURN" -> {
                            val id = clientId
                            if (id == null) {
                                error("NOT_AUTHENTICATED", "Inicia sesión primero")
                                continue
                            }

                            val token = message.get("token")?.asString ?: ""

                            val released = runBlocking {
                                coordinator.releaseTurn(id, token)
                            }

                            send(JsonObject().apply {
                                addProperty("type", "TURN_RELEASED")
                                addProperty("success", released)
                            })
                        }

                        "GET_STATUS" -> {
                            val id = clientId
                            if (id == null) {
                                error("NOT_AUTHENTICATED", "Inicia sesión primero")
                                continue
                            }

                            val position = runBlocking {
                                coordinator.status(id)
                            }

                            send(JsonObject().apply {
                                addProperty("type", "STATUS_RESPONSE")
                                addProperty("authenticated", true)
                                addProperty("hasTurn", position == 0)
                                addProperty("queuePosition", position ?: -1)
                            })
                        }

                        else -> error(
                            "INVALID_MESSAGE",
                            "Tipo de mensaje desconocido"
                        )
                    }
                }
            }

        } catch (e: Exception) {
            println("Error de cliente: ${e.message}")

        } finally {

            clientId?.let { id ->
                connections.remove(id)

                runBlocking {
                    coordinator.disconnect(id)
                }
            }
        }
    }

    private fun eventToJson(event: BrokerEvent): JsonObject {

        val response = JsonObject()

        when (event) {

            is BrokerEvent.QueueUpdate -> {
                response.addProperty("type", "QUEUE_UPDATE")
                response.addProperty("position", event.position)
            }

            is BrokerEvent.Granted -> {
                response.addProperty("type", "TURN_GRANTED")
                response.addProperty("token", event.session.token.toString())
                response.addProperty("expiresIn", 60)
            }

            is BrokerEvent.Revoked -> {
                response.addProperty("type", "TOKEN_REVOKED")
                response.addProperty("reason", event.reason.name)
            }

            BrokerEvent.Released -> {
                response.addProperty("type", "TURN_RELEASED")
                response.addProperty("success", true)
            }

            BrokerEvent.Disconnected -> {
                response.addProperty("type", "BYE")
            }
        }

        return response
    }

    fun stop() {
        serverSocket?.close()
        scope.cancel()
        println("Broker detenido")
    }
}
