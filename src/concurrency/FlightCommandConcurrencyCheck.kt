package concurrency

import drone.DroneManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import model.CommandResult
import model.DroneMode
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea els gestors del sistema
    val droneManager = DroneManager()
    val queueManager = FlightQueueManager()

    val commandManager = FlightCommandManager(
        droneManager,
        queueManager
    )

    val landingManager =
        EmergencyLandingManager(droneManager)

    try {

        // Inicia automàticament el simulador
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED)

        // Crea dues sessions de client
        val clientA = UUID.randomUUID()
        val clientB = UUID.randomUUID()

        // Client A obté el primer torn
        val resultA = queueManager.requestTurn(
            clientA,
            "Client A"
        )

        check(resultA is TurnRequestResult.Granted)

        val tokenA = resultA.session.token.toString()

        // Client B entra a la cua
        queueManager.requestTurn(clientB, "Client B")

        println("\nEstat inicial:")
        println(queueManager.getQueueState())

        // ==========================================
        // PROVA 1: Revocació amb una comanda pendent
        // ==========================================

        println("\nPROVA 1: Revocació del token")

        // Bloqueja temporalment el canal de comandes
        droneManager.commandMutex.lock()

        val pendingCommand = try {

            println("Canal UDP ocupat")

            // Inicia una comanda en una altra corrutina
            val command = async(
                start = CoroutineStart.UNDISPATCHED
            ) {

                println("Client A sol·licita takeoff")

                commandManager.executeCommand(
                    clientA,
                    tokenA,
                    "takeoff"
                )
            }

            // Comprova que la comanda continua pendent
            check(!command.isCompleted)

            println("Comanda pendent del Mutex")

            // Revoca el torn mentre la comanda espera
            val revokedSession =
                queueManager.disconnectClient(clientA)

            check(revokedSession?.sessionId == clientA)

            println("Token del client A revocat")

            // Comprova que la cua continua bloquejada
            check(queueManager.getQueueState().pilotActual == null)

            command

        } finally {

            // Allibera el canal perquè continuï la comanda
            droneManager.commandMutex.unlock()
        }

        // Espera el resultat de la comanda pendent
        val commandResult = withTimeout(10_000L) {

            pendingCommand.await()
        }

        println("Resultat: $commandResult")

        // La comanda s'ha de rebutjar
        check(commandResult == CommandResult.InvalidToken)

        // Comprova que el simulador no s'ha enlairat
        val height = withContext(Dispatchers.IO) {

            droneManager.sendCommand("height?")
        }

        println("Altura del simulador: $height")

        check(height == "0cm")

        println("PROVA 1 SUPERADA")

        // ==========================================
        // PROVA 2: Serialització de l'aterratge
        // ==========================================

        println("\nPROVA 2: Aterratge de seguretat")

        // Confirma que el simulador està a terra
        check(landingManager.landSafely())

        // Concedeix el torn al següent client
        val sessionB = queueManager.markDroneAvailable()
            ?: error("No s'ha concedit el torn")

        check(sessionB.sessionId == clientB)

        val tokenB = sessionB.token.toString()

        println("Nou pilot: ${sessionB.username}")

        // Enlaira el simulador amb el token nou
        val takeoff = commandManager.executeCommand(
            clientB,
            tokenB,
            "takeoff"
        )

        check(takeoff == CommandResult.Success("ok"))

        println("Simulador enlairat")

        // Simula un intercanvi UDP encara en curs
        droneManager.commandMutex.lock()

        val pendingLanding = try {

            println("Canal UDP ocupat")

            // Revoca el pilot actual
            val revokedSession =
                queueManager.disconnectClient(clientB)

            check(revokedSession?.sessionId == clientB)

            println("Token del client B revocat")

            // Inicia l'aterratge en una altra corrutina
            val landing = async(
                start = CoroutineStart.UNDISPATCHED
            ) {

                landingManager.landSafely()
            }

            // L'aterratge ha d'esperar el mateix Mutex
            check(!landing.isCompleted)

            println("Aterratge pendent del Mutex")

            landing

        } finally {

            // Simula la finalització de l'intercanvi UDP
            droneManager.commandMutex.unlock()
        }

        println("Canal UDP alliberat")

        // Espera que finalitzi l'aterratge
        val landed = withTimeout(15_000L) {

            pendingLanding.await()
        }

        check(landed)

        // Comprova l'altura final
        val finalHeight = withContext(Dispatchers.IO) {

            droneManager.sendCommand("height?")
        }

        println("Altura final: $finalHeight")

        check(finalHeight == "0cm")

        // Comprova que el token continua invalidat
        check(!queueManager.validateToken(clientB, tokenB))

        println("PROVA 2 SUPERADA")

        println("\nTotes les proves de coordinació superades")

    } finally {

        // Allibera els recursos del sistema
        withContext(NonCancellable + Dispatchers.IO) {

            droneManager.stop()
        }
    }
}