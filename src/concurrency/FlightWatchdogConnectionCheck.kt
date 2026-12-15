package concurrency

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import model.FlightSession
import model.RevocationReason
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea els gestors
    val queueManager = FlightQueueManager()

    // Timeout reduït per agilitzar la prova
    val heartbeatManager = HeartbeatManager(
        timeoutMs = 3000L
    )

    // Permet esperar la revocació del pilot
    val revocation = CompletableDeferred<
            Pair<FlightSession, RevocationReason>
            >()

    // Crea el watchdog
    val watchdog = FlightWatchdog(
        queueManager,
        heartbeatManager
    ) { session, reason ->

        println("\nRevocació detectada")
        println("Pilot: ${session.username}")
        println("Motiu: $reason")

        revocation.complete(Pair(session, reason))
    }

    // Simula tres connexions
    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()
    val clientC = UUID.randomUUID()

    // Registra els clients al gestor de heartbeats
    heartbeatManager.registerClient(clientA)
    heartbeatManager.registerClient(clientB)
    heartbeatManager.registerClient(clientC)

    // El client A obté el primer torn
    val resultA = queueManager.requestTurn(
        clientA,
        "Client A"
    )

    check(resultA is TurnRequestResult.Granted)

    // Els altres clients entren a la cua
    queueManager.requestTurn(clientB, "Client B")
    queueManager.requestTurn(clientC, "Client C")

    println("Estat inicial:")
    println(queueManager.getQueueState())

    // Inicia el watchdog
    watchdog.start(this)

    // Simula que només el client C continua connectat
    val heartbeatJob = launch {

        while (true) {

            delay(500)

            check(heartbeatManager.heartbeat(clientC))

            println("Client C envia PING")
        }
    }

    try {

        println("\nClients A i B deixen d'enviar PING")

        // Espera la revocació automàtica
        val (session, reason) = withTimeout(7000L) {
            revocation.await()
        }

        // Comprova que s'ha revocat el pilot correcte
        check(session.sessionId == clientA)

        // Comprova el motiu de la revocació
        check(reason == RevocationReason.DISCONNECTED)

        // Comprova que el token anterior està invalidat
        check(
            !queueManager.validateToken(
                clientA,
                resultA.session.token.toString()
            )
        )

        // Comprova que només queda el client C
        val state = queueManager.getQueueState()

        check(state.pilotActual == null)
        check(state.cua == listOf("Client C"))

        println("\nEstat després de les desconnexions:")
        println(state)

        println(
            "Clients connectats: " +
                    heartbeatManager.getConnectedCount()
        )

        check(heartbeatManager.getConnectedCount() == 1)

        // Simula que el dron torna a estar segur
        println("\nEl dron torna a estar disponible")

        val nextPilot = queueManager.markDroneAvailable()

        check(nextPilot?.sessionId == clientC)

        println("Nou pilot: ${nextPilot?.username}")

        println("\nEstat final:")
        println(queueManager.getQueueState())

        println("\nProva de desconnexió superada")

    } finally {

        // Cancel·la la corrutina que envia heartbeats
        heartbeatJob.cancel()

        // Atura el watchdog
        watchdog.stop()
    }
}