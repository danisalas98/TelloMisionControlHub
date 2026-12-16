package server

import broker.BrokerClient
import broker.BrokerCoordinator
import broker.BrokerEvent
import com.google.gson.JsonObject
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.selects.select
import model.CommandResult
import model.TurnRequestResult
import security.PasswordData
import security.PasswordHasher
import javax.net.ssl.SSLSocket

class ClientHandler(
    private val socket: SSLSocket,
    private val coordinator: BrokerCoordinator,
    private val users: Map<String, PasswordData>
) {

    private val passwordHasher = PasswordHasher()

    // Client autenticat al coordinador
    private var client: BrokerClient? = null

    // Objecte encarregat de gestionar els missatges JSON
    private lateinit var protocol: JsonProtocol

    // Missatge pendent d'enviar al client
    private data class OutgoingMessage(
        val json: JsonObject,
        val confirmation: CompletableDeferred<Unit>? = null
    )

    // Canal de respostes i notificacions importants
    private val messages = Channel<OutgoingMessage>(64)

    // Només guarda l'última telemetria pendent d'enviar
    private val telemetryMessages =
        Channel<OutgoingMessage>(Channel.CONFLATED)

    // Corrutina que executa una comanda del dron
    private var commandJob: Job? = null

    // Corrutines de notificacions i telemetria
    private var eventsJob: Job? = null
    private var telemetryJob: Job? = null

    // Gestiona tota la connexió del client
    suspend fun handle() = coroutineScope {

        try {

            // Temps màxim d'espera durant la connexió
            socket.soTimeout = 20_000

            // Estableix la connexió segura TLS
            socket.startHandshake()

            protocol = JsonProtocol(
                socket.getInputStream().buffered(),
                socket.getOutputStream().buffered()
            )

            println("Connexió TLS establerta")

            // Una sola corrutina escriu al socket
            val writer = launch(Dispatchers.IO) {
                writeMessages()
            }

            try {

                // Llegeix els missatges del client
                readMessages(this)

            } finally {

                // Tanca el socket per desbloquejar les lectures
                closeSocket()

                commandJob?.cancel()
                eventsJob?.cancel()
                telemetryJob?.cancel()
                writer.cancel()
            }

        } catch (e: CancellationException) {

            throw e

        } catch (e: Exception) {

            // No mostrem credencials ni tokens
            println("Connexió del client finalitzada")

        } finally {

            // Elimina el client encara que es cancel·li la corrutina
            withContext(NonCancellable) {

                closeSocket()

                client?.let {
                    coordinator.disconnect(it.id)
                }

                messages.close()
                telemetryMessages.close()
            }
        }
    }

    // Llegeix i processa els missatges del client
    private suspend fun readMessages(
        scope: CoroutineScope
    ) {

        while (!socket.isClosed) {

            val message = try {

                protocol.readMessage() ?: break

            } catch (e: ProtocolException) {

                val response = protocol.createMessage(
                    "ERROR",
                    "code" to e.code,
                    "message" to (
                            e.message ?: "Missatge incorrecte"
                            )
                )

                // Tanca la connexió si el missatge és massa gran
                if (e.code == "MESSAGE_TOO_LARGE") {

                    sendAndWait(response)
                    break
                }

                send(response)
                continue
            }

            val type = protocol.getString(
                message,
                "type"
            )

            if (type == null) {

                error(
                    "INVALID_MESSAGE",
                    "Falta el camp type"
                )

                continue
            }

            // Permet desconnectar-se en qualsevol moment
            if (type == "DISCONNECT") {

                sendAndWait(
                    protocol.createMessage("BYE")
                )

                break
            }

            // Comprova l'autenticació
            if (type != "AUTH" && client == null) {

                error(
                    "NOT_AUTHENTICATED",
                    "Primer has d'iniciar sessió"
                )

                continue
            }

            // Només permet una comanda pendent per client
            // Els PING poden continuar arribant
            if (
                type != "PING" &&
                commandJob?.isCompleted == false
            ) {

                error(
                    "COMMAND_IN_PROGRESS",
                    "Hi ha una comanda pendent"
                )

                continue
            }

            when (type) {

                "AUTH" -> authenticate(message, scope)

                "REQUEST_TURN" -> requestTurn()

                "COMMAND" -> {

                    // Executa la comanda en una altra corrutina
                    // Així podem continuar rebent PING
                    commandJob = scope.launch {

                        executeCommand(message)
                    }
                }

                "RELEASE_TURN" -> releaseTurn(message)

                "GET_STATUS" -> sendStatus()

                "PING" -> ping()

                else -> error(
                    "INVALID_MESSAGE",
                    "Tipus de missatge desconegut"
                )
            }
        }
    }

    // Comprova les credencials del client
    private suspend fun authenticate(
        message: JsonObject,
        scope: CoroutineScope
    ) {

        if (client != null) {

            error(
                "ALREADY_AUTHENTICATED",
                "Ja has iniciat sessió"
            )

            return
        }

        val username = protocol.getString(
            message,
            "username"
        )

        val password = protocol.getString(
            message,
            "password"
        )

        if (username == null || password == null) {

            error(
                "INVALID_MESSAGE",
                "Falten les credencials"
            )

            return
        }

        // Comprova l'usuari i la contrasenya
        val storedPassword = users[username]
        val validCredentials = storedPassword != null &&
                passwordHasher.verifyPassword(password, storedPassword)

        if (!validCredentials) {

            send(
                protocol.createMessage(
                    "AUTH_RESPONSE",
                    "success" to false,
                    "message" to "Credencials incorrectes"
                )
            )

            return
        }

        // Registra la connexió al coordinador
        val authenticatedClient = try {

            coordinator.registerAuthenticated(username)

        } catch (e: IllegalArgumentException) {

            send(
                protocol.createMessage(
                    "AUTH_RESPONSE",
                    "success" to false,
                    "message" to "L'usuari ja està connectat"
                )
            )

            return
        }

        client = authenticatedClient

        // Confirma l'autenticació
        send(
            protocol.createMessage(
                "AUTH_RESPONSE",
                "success" to true,
                "message" to "Autenticació correcta"
            )
        )

        // Comença a rebre notificacions privades
        eventsJob = scope.launch {

            receiveEvents(authenticatedClient)
        }

        // Comença a rebre la telemetria compartida
        telemetryJob = scope.launch {

            coordinator.telemetry.collect { data ->

                val response = protocol.createMessage(
                    "TELEMETRY",
                    "data" to data
                )

                telemetryMessages.trySend(
                    OutgoingMessage(response)
                )
            }
        }
    }

    // Sol·licita el torn de vol
    private suspend fun requestTurn() {

        val id = client?.id ?: return

        when (coordinator.requestTurn(id)) {

            // El coordinador ja envia les notificacions
            // No enviem un TURN_GRANTED duplicat
            is TurnRequestResult.Granted -> Unit

            is TurnRequestResult.Queued -> Unit

            TurnRequestResult.AlreadyQueued -> {

                error(
                    "ALREADY_QUEUED",
                    "Ja estàs a la cua"
                )
            }

            TurnRequestResult.AlreadyPilot -> {

                error(
                    "ALREADY_PILOT",
                    "Ja disposes del torn"
                )
            }

            null -> {

                closeSocket()
            }
        }
    }

    // Executa una comanda del dron
    private suspend fun executeCommand(
        message: JsonObject
    ) {

        val id = client?.id ?: return

        val token = protocol.getString(
            message,
            "token"
        )

        val command = protocol.getString(
            message,
            "command"
        )

        if (token == null || command == null) {

            error(
                "INVALID_MESSAGE",
                "Falta el token o la comanda"
            )

            return
        }

        // El coordinador valida el token i executa l'ordre
        when (
            val result = coordinator.command(
                id,
                token,
                command
            )
        ) {

            is CommandResult.Success -> {

                sendCommandResponse(
                    true,
                    command,
                    result.response
                )
            }

            is CommandResult.DroneError -> {

                sendCommandResponse(
                    false,
                    command,
                    result.response
                )
            }

            CommandResult.InvalidToken -> {

                error(
                    "INVALID_TOKEN",
                    "El token no és vàlid"
                )
            }

            CommandResult.InvalidCommand -> {

                error(
                    "INVALID_COMMAND",
                    "La comanda no està permesa"
                )
            }

            is CommandResult.CommunicationError -> {

                val code = if (
                    result.response == "timeout"
                ) {
                    "DRONE_TIMEOUT"
                } else {
                    "DRONE_UNAVAILABLE"
                }

                error(
                    code,
                    "Error de comunicació amb el dron"
                )
            }
        }
    }

    // Envia el resultat d'una comanda
    private fun sendCommandResponse(
        success: Boolean,
        command: String,
        response: String
    ) {

        send(
            protocol.createMessage(
                "COMMAND_RESPONSE",
                "success" to success,
                "command" to command,
                "message" to response
            )
        )
    }

    // Allibera el torn de vol
    private suspend fun releaseTurn(
        message: JsonObject
    ) {

        val id = client?.id ?: return

        val token = protocol.getString(
            message,
            "token"
        )

        if (token == null) {

            error(
                "INVALID_MESSAGE",
                "Falta el token"
            )

            return
        }

        if (!coordinator.releaseTurn(id, token)) {

            error(
                "INVALID_TOKEN",
                "El token no és vàlid"
            )
        }

        // Si funciona, el coordinador envia TURN_RELEASED
    }

    // Consulta l'estat actual del client
    private suspend fun sendStatus() {

        val id = client?.id ?: return

        val position = coordinator.status(id)

        if (position == null) {

            closeSocket()
            return
        }

        send(
            protocol.createMessage(
                "STATUS_RESPONSE",
                "authenticated" to true,
                "hasTurn" to (position == 0),
                "queuePosition" to position
            )
        )
    }

    // Actualitza el heartbeat del client
    private suspend fun ping() {

        val id = client?.id ?: return

        if (coordinator.ping(id)) {

            send(
                protocol.createMessage("PONG")
            )

        } else {

            closeSocket()
        }
    }

    // Rep les notificacions privades del coordinador
    private suspend fun receiveEvents(
        authenticatedClient: BrokerClient
    ) {

        try {

            for (event in authenticatedClient.events) {

                when (event) {

                    is BrokerEvent.Granted -> {

                        send(
                            protocol.createMessage(
                                "TURN_GRANTED",
                                "token" to event.session
                                    .token.toString(),
                                "expiresIn" to 60
                            )
                        )
                    }

                    is BrokerEvent.QueueUpdate -> {

                        val text = when {

                            event.position == 0 ->
                                "Disposes del torn"

                            event.position > 0 ->
                                "Estàs a la cua d'espera"

                            else ->
                                "No disposes del torn"
                        }

                        send(
                            protocol.createMessage(
                                "QUEUE_UPDATE",
                                "position" to event.position,
                                "message" to text
                            )
                        )
                    }

                    is BrokerEvent.Revoked -> {

                        send(
                            protocol.createMessage(
                                "TOKEN_REVOKED",
                                "reason" to event.reason.name
                            )
                        )
                    }

                    BrokerEvent.Released -> {

                        send(
                            protocol.createMessage(
                                "TURN_RELEASED",
                                "success" to true
                            )
                        )
                    }

                    BrokerEvent.Disconnected -> {

                        break
                    }
                }
            }

        } finally {

            // Intenta enviar les notificacions pendents
            // abans de tancar una connexió revocada
            if (!socket.isClosed) {

                val confirmation =
                    CompletableDeferred<Unit>()

                val marker = OutgoingMessage(
                    protocol.createMessage("BYE"),
                    confirmation
                )

                if (messages.trySend(marker).isSuccess) {

                    withTimeoutOrNull(1000L) {

                        confirmation.await()
                    }
                }

                closeSocket()
            }
        }
    }

    // Afegeix un missatge important al canal de sortida
    private fun send(message: JsonObject) {

        val result = messages.trySend(
            OutgoingMessage(message)
        )

        // Desconnecta els clients que no poden rebre dades
        if (result.isFailure) {

            closeSocket()
        }
    }

    // Envia un missatge i espera que s'hagi escrit
    private suspend fun sendAndWait(
        message: JsonObject
    ) {

        val confirmation = CompletableDeferred<Unit>()

        val result = messages.trySend(
            OutgoingMessage(
                message,
                confirmation
            )
        )

        if (result.isSuccess) {

            withTimeoutOrNull(1000L) {

                confirmation.await()
            }
        }
    }

    // Crea una resposta d'error
    private fun error(
        code: String,
        message: String
    ) {

        send(
            protocol.createMessage(
                "ERROR",
                "code" to code,
                "message" to message
            )
        )
    }

    // Escriu tots els missatges des d'una única corrutina
    private suspend fun writeMessages() {

        try {

            while (!socket.isClosed) {

                // Prioritza les respostes importants
                val message = messages.tryReceive()
                    .getOrNull()
                    ?: select<OutgoingMessage> {

                        messages.onReceive {
                            it
                        }

                        telemetryMessages.onReceive {
                            it
                        }
                    }

                // Només aquesta corrutina escriu al socket
                protocol.writeMessage(message.json)

                message.confirmation?.complete(Unit)
            }

        } catch (e: CancellationException) {

            throw e

        } catch (e: Exception) {

            closeSocket()
        }
    }

    // Tanca la connexió sense provocar errors duplicats
    private fun closeSocket() {

        runCatching {
            socket.close()
        }
    }
}