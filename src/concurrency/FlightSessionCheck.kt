package concurrency

import kotlinx.coroutines.runBlocking
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    val manager = FlightQueueManager()

    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()
    val clientC = UUID.randomUUID()
    val clientD = UUID.randomUUID()

    val resultA = manager.requestTurn(clientA, "Client A")

    check(resultA is TurnRequestResult.Granted)

    manager.requestTurn(clientB, "Client B")
    manager.requestTurn(clientC, "Client C")
    manager.requestTurn(clientD, "Client D")

    println("Estat inicial:")
    println(manager.getQueueState())

    // Comprova el torn abans de caducar
    println("\nComprovació abans dels 60 segons:")

    val notExpired = manager.expireTurn(
        resultA.session.expiresAt.minusSeconds(1)
    )

    check(notExpired == null)

    println("Torn revocat: ${notExpired != null}")

    // Simula la caducitat del torn
    println("\nHan passat 60 segons:")

    val expired = manager.expireTurn(
        resultA.session.expiresAt
    )

    check(expired == resultA.session)

    println("Pilot revocat: ${expired?.username}")
    println(manager.getQueueState())

    check(
        !manager.validateToken(
            clientA,
            resultA.session.token.toString()
        )
    )

    // El client C abandona la cua
    println("\nClient C es desconnecta:")

    manager.disconnectClient(clientC)

    println(manager.getQueueState())

    // Simula que el dron torna a estar disponible
    println("\nEl dron torna a estar disponible:")

    val nextPilot = manager.markDroneAvailable()

    check(nextPilot?.sessionId == clientB)

    println("Nou pilot: ${nextPilot?.username}")
    println(manager.getQueueState())

    // El pilot actual es desconnecta
    println("\nClient B es desconnecta:")

    val disconnected = manager.disconnectClient(clientB)

    check(disconnected?.sessionId == clientB)

    println("Pilot revocat: ${disconnected?.username}")
    println(manager.getQueueState())

    // Simula una nova comprovació de seguretat
    println("\nEl dron torna a estar disponible:")

    val finalPilot = manager.markDroneAvailable()

    check(finalPilot?.sessionId == clientD)

    println("Nou pilot: ${finalPilot?.username}")
    println(manager.getQueueState())

    println("\nTotes les comprovacions superades")
}