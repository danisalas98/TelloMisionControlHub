package concurrency

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import model.FlightSession
import model.RevocationReason
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea el gestor de torns
    val queueManager = FlightQueueManager()

    // Permet esperar fins que el watchdog detecti la caducitat
    val revocation = CompletableDeferred<
            Pair<FlightSession, RevocationReason>
            >()

    val heartbeatManager = HeartbeatManager()

    // Crea el watchdog i defineix què farà quan revoqui un torn
    val watchdog = FlightWatchdog(
        queueManager,
        heartbeatManager
    ) { session, reason ->

        println("Revocació detectada")
        println("Pilot: ${session.username}")
        println("Motiu: $reason")

        revocation.complete(Pair(session, reason))
    }

    // Simula dues connexions de clients
    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()

    // El client A obté el primer torn
    val resultA = queueManager.requestTurn(clientA, "Client A")

    check(resultA is TurnRequestResult.Granted)

    // El client B entra a la cua
    queueManager.requestTurn(clientB, "Client B")

    println("Estat inicial:")
    println(queueManager.getQueueState())

    // Inicia el watchdog dins del runBlocking
    watchdog.start(this)

    try {

        println("Esperant la caducitat automàtica del torn...")

        // Espera la revocació durant un màxim de 65 segons
        val (session, reason) = withTimeout(65_000L) {
            revocation.await()
        }

        // Comprova que s'ha revocat el pilot correcte
        check(session.sessionId == clientA)

        // Comprova el motiu de la revocació
        check(reason == RevocationReason.TIMEOUT)

        // Comprova que el token anterior ja no és vàlid
        check(
            !queueManager.validateToken(
                clientA,
                resultA.session.token.toString()
            )
        )

        println("\nEstat després de la revocació:")
        println(queueManager.getQueueState())

        // Simula que l'aterratge ha finalitzat correctament
        println("\nSimulant que el dron torna a estar disponible")

        val nextPilot = queueManager.markDroneAvailable()

        check(nextPilot?.sessionId == clientB)

        println("Nou pilot: ${nextPilot?.username}")

        println("\nEstat final:")
        println(queueManager.getQueueState())

        println("\nProva del watchdog superada")

    } finally {

        // Cancel·la la corrutina del watchdog
        watchdog.stop()
    }
}