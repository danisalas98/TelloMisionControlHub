package concurrency

import drone.DroneManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import model.CommandResult
import model.DroneMode
import model.FlightSession
import model.RevocationReason
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea els gestors del sistema
    val droneManager = DroneManager()
    val queueManager = FlightQueueManager()

    val landingManager =
        EmergencyLandingManager(droneManager)

    // Guarda la notificació de revocació
    val revocation = CompletableDeferred<
            Pair<FlightSession, RevocationReason>
            >()

    // Crea el gestor de comandes amb callback
    val commandManager = FlightCommandManager(
        droneManager,
        queueManager
    ) { session, reason ->

        println("\nRevocació detectada")
        println("Pilot revocat: ${session.username}")
        println("Motiu: $reason")

        // Intenta executar el procediment de seguretat
        val landed = landingManager.landSafely()

        println("Aterratge confirmat: $landed")

        // No podem confirmar l'aterratge
        // si el dispositiu no està disponible
        check(!landed)

        revocation.complete(Pair(session, reason))
    }

    try {

        // Inicia el simulador
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED)

        // Simula tres connexions de clients
        val clientA = UUID.randomUUID()
        val clientB = UUID.randomUUID()
        val clientC = UUID.randomUUID()

        // Client A obté el control
        val resultA = queueManager.requestTurn(
            clientA,
            "Client A"
        )

        check(resultA is TurnRequestResult.Granted)

        val tokenA = resultA.session.token.toString()

        // Client B entra a la cua
        queueManager.requestTurn(clientB, "Client B")

        // Comprova que la comunicació funciona inicialment
        val battery = commandManager.executeCommand(
            clientA,
            tokenA,
            "battery?"
        )

        println("\nBateria inicial: $battery")

        check(battery == CommandResult.Success("100"))

        println("\nEstat inicial:")
        println(queueManager.getQueueState())

        // Atura manualment el procés fill abans de continuar
        println("\nATURA EL PROCÉS FILL DEL SIMULADOR")
        println("Utilitza el PID indicat a l'arrencada")
        println("Després, prem ENTER per continuar")

        withContext(Dispatchers.IO) {
            readln()
        }

        // Intenta enviar una comanda després de la fallada
        println("\nEnviant una comanda al simulador aturat:")

        val result = commandManager.executeCommand(
            clientA,
            tokenA,
            "battery?"
        )

        println("Resultat: $result")

        // Comprova que s'ha detectat un error UDP
        check(result is CommandResult.CommunicationError)

        // Comprova que s'ha notificat la revocació
        check(revocation.isCompleted)

        val (session, reason) = revocation.await()

        check(session.sessionId == clientA)
        check(reason == RevocationReason.DRONE_UNAVAILABLE)

        // Comprova que el token anterior està invalidat
        val validToken = queueManager.validateToken(
            clientA,
            tokenA
        )

        println("\nToken anterior vàlid: $validToken")

        check(!validToken)

        // Intenta tornar a utilitzar el token revocat
        val secondCommand = commandManager.executeCommand(
            clientA,
            tokenA,
            "takeoff"
        )

        println("Segona comanda: $secondCommand")

        check(secondCommand == CommandResult.InvalidToken)

        // Client C demana torn després de la fallada
        val resultC = queueManager.requestTurn(
            clientC,
            "Client C"
        )

        println("\nClient C demana torn:")
        println(resultC)

        check(resultC is TurnRequestResult.Queued)
        check(resultC.position == 2)

        // Comprova que no hi ha cap pilot actiu
        val state = queueManager.getQueueState()

        println("\nEstat final:")
        println(state)

        check(state.pilotActual == null)
        check(state.cua == listOf("Client B", "Client C"))

        println("\nTotes les proves d'errors UDP superades")

    } finally {

        // Allibera els recursos encara que falli la prova
        withContext(NonCancellable + Dispatchers.IO) {
            droneManager.stop()
        }
    }
}