package concurrency

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import model.FlightSession
import model.RevocationReason
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea els gestors del sistema
    val queueManager = FlightQueueManager()
    val heartbeatManager = HeartbeatManager()

    // Timeout reduït per agilitzar la prova
    val droneHealthMonitor = DroneHealthMonitor(
        timeoutMs = 2000L
    )

    // Permet esperar la revocació del pilot
    val revocation = CompletableDeferred<
            Pair<FlightSession, RevocationReason>
            >()

    // Crea el watchdog amb el monitor del dron
    val watchdog = FlightWatchdog(
        queueManager,
        heartbeatManager,
        droneHealthMonitor
    ) { session, reason ->

        println("\nRevocació detectada")
        println("Pilot: ${session.username}")
        println("Motiu: $reason")

        revocation.complete(Pair(session, reason))
    }

    // Simula tres connexions de clients
    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()
    val clientC = UUID.randomUUID()

    // Simula la recepció de telemetria inicial
    droneHealthMonitor.recordTelemetry()

    println("Dron disponible: ${droneHealthMonitor.isAvailable()}")

    // Client A obté el primer torn
    val resultA = queueManager.requestTurn(
        clientA,
        "Client A"
    )

    check(resultA is TurnRequestResult.Granted)

    // Client B entra a la cua
    queueManager.requestTurn(clientB, "Client B")

    println("\nEstat inicial:")
    println(queueManager.getQueueState())

    // Inicia el watchdog
    watchdog.start(this)

    try {

        // Deixem de registrar telemetria expressament
        println("\nSimulant la pèrdua de telemetria...")

        // Espera la revocació automàtica
        val (session, reason) = withTimeout(7000L) {
            revocation.await()
        }

        // Comprova que s'ha revocat el pilot correcte
        check(session.sessionId == clientA)

        // Comprova el motiu de la revocació
        check(reason == RevocationReason.DRONE_UNAVAILABLE)

        // Comprova que el dron no està disponible
        check(!droneHealthMonitor.isAvailable())

        // Comprova que el token anterior està invalidat
        check(
            !queueManager.validateToken(
                clientA,
                resultA.session.token.toString()
            )
        )

        println("\nEstat després de perdre la comunicació:")
        println(queueManager.getQueueState())

        // Client C demana torn mentre el dron no està disponible
        println("\nClient C demana torn:")

        val resultC = queueManager.requestTurn(
            clientC,
            "Client C"
        )

        println(resultC)

        // Comprova que no se li concedeixi el control
        check(resultC is TurnRequestResult.Queued)
        check(resultC.position == 2)

        // Simula la recuperació de la telemetria
        println("\nEs recupera la telemetria")

        droneHealthMonitor.recordTelemetry()

        check(droneHealthMonitor.isAvailable())

        // Recuperar la telemetria no garanteix
        // que el dron estigui en condicions segures
        val state = queueManager.getQueueState()

        check(state.pilotActual == null)
        check(state.cua == listOf("Client B", "Client C"))

        println("\nEstat final:")
        println(state)

        println("\nNous torns bloquejats per seguretat")

        println("\nTotes les comprovacions superades")

    } finally {

        // Atura el watchdog
        watchdog.stop()
    }
}