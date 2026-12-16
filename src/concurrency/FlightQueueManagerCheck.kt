package concurrency

import kotlinx.coroutines.runBlocking
import model.TurnRequestResult
import java.util.*

fun main() = runBlocking {

    val manager = FlightQueueManager()

    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()
    val clientC = UUID.randomUUID()

    // Sol·licitud de torns
    val resultA = manager.requestTurn(clientA, "Client A")

    check(resultA is TurnRequestResult.Granted)

    val tokenA = resultA.session.token.toString()

    println(manager.requestTurn(clientB, "Client B"))
    println(manager.requestTurn(clientC, "Client C"))

    println("\nEstat inicial:")
    println(manager.getQueueState())

    // Validació de tokens
    println("\nValidació de tokens:")

    println("Token correcte: ${
        manager.validateToken(clientA, tokenA)
    }")

    println("Token incorrecte: ${
        manager.validateToken(clientA, "incorrecte")
    }")

    println("Token utilitzat per un altre client: ${
        manager.validateToken(clientB, tokenA)
    }")

    // Intent d'alliberament no autoritzat
    println("\nClient B intenta alliberar el torn:")

    println(manager.releaseTurn(clientB, tokenA))

    // Alliberament correcte
    println("\nClient A allibera el torn:")

    println(manager.releaseTurn(clientA, tokenA))

    println(manager.getQueueState())

    // Comprova que el token anterior ja no funciona
    println("\nToken anterior vàlid: ${
        manager.validateToken(clientA, tokenA)
    }")

    // Simula que el dron ja està disponible
    println("\nEl dron torna a estar disponible")

    val nextSession = manager.markDroneAvailable()

    println("Nou pilot: ${nextSession?.username}")

    println("Estat final:")
    println(manager.getQueueState())
}