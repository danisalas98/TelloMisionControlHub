package concurrency

import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import model.CommandResult
import model.FlightSession
import model.RevocationReason
import security.CommandValidator
import java.util.UUID

class FlightCommandManager(
    private val droneManager: DroneManager,
    private val queueManager: FlightQueueManager,

    // Gestor de l'historial de comandes
    private val historyManager: CommandHistoryManager =
        CommandHistoryManager(),

    // Notifica la revocació provocada per un error UDP
    private val onRevoked: suspend (
        FlightSession,
        RevocationReason
    ) -> Unit = { _, _ -> }
) {

    // Utilitza el Mutex compartit del gestor del dron
    private val commandMutex = droneManager.commandMutex

    // Valida les comandes dels clients
    private val commandValidator = CommandValidator()

    // Executa una comanda enviada per un client
    suspend fun executeCommand(
        sessionId: UUID,
        token: String,
        command: String
    ): CommandResult {

        // Guarda la sessió revocada si es produeix un error
        var revokedSession: FlightSession? = null

        try {

            return commandMutex.withLock {

                // Comprova inicialment el token
                if (!queueManager.validateToken(sessionId, token)) {
                    return@withLock CommandResult.InvalidToken
                }

                // Comprova que la comanda estigui permesa
                if (!commandValidator.isValid(command)) {
                    return@withLock CommandResult.InvalidCommand
                }

                // Conserva el context original del client
                val callerContext = currentCoroutineContext()

                // Completa l'intercanvi UDP encara que
                // es cancel·li la corrutina del client
                withContext(Dispatchers.IO + NonCancellable) {

                    var sendError: String? = null

                    // Guarda el nom del pilot autoritzat
                    var username: String? = null

                    // Valida el token i envia el paquet
                    // dins de la mateixa secció crítica
                    val authorized =
                        queueManager.executeIfAuthorized(
                            sessionId,
                            token
                        ) { session ->

                            // Comprova la cancel·lació
                            // abans d'enviar el paquet
                            callerContext.ensureActive()

                            // Obté el nom de la sessió validada
                            username = session.username

                            // Envia la comanda UDP
                            sendError =
                                droneManager.sendPacket(command)
                        }

                    // Rebutja la comanda si no està autoritzada
                    if (!authorized) {
                        return@withContext CommandResult.InvalidToken
                    }

                    // Obté la resposta o l'error d'enviament
                    val response = sendError
                        ?: droneManager.receiveResponse()

                    // Classifica la resposta del dispositiu
                    val result = when (response) {

                        "timeout",
                        "unreachable",
                        "connection_error" -> {

                            println(
                                "Error de comunicació UDP: $response"
                            )

                            // Bloqueja nous torns i revoca el pilot
                            revokedSession =
                                queueManager.markDroneUnavailable()

                            CommandResult.CommunicationError(
                                response
                            )
                        }

                        "error" -> {
                            CommandResult.DroneError(response)
                        }

                        else -> {
                            CommandResult.Success(response)
                        }
                    }

                    // Registra la comanda autoritzada
                    // i la resposta rebuda
                    historyManager.addCommand(
                        username = checkNotNull(username),
                        command = command,
                        response = response
                    )

                    // Retorna el resultat al client
                    result
                }
            }

        } finally {

            // Notifica la revocació fora del Mutex de comandes
            val session = revokedSession

            if (session != null) {

                withContext(NonCancellable) {

                    onRevoked(
                        session,
                        RevocationReason.DRONE_UNAVAILABLE
                    )
                }
            }
        }
    }
}