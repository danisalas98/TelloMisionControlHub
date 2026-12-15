package concurrency

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.UUID

fun main() = runBlocking {

    // Utilitza un timeout de 3 segons per agilitzar la prova
    val manager = HeartbeatManager(timeoutMs = 3000L)

    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()

    // Registra els dos clients
    manager.registerClient(clientA)
    manager.registerClient(clientB)

    println("Clients registrats: ${manager.getConnectedCount()}")

    check(manager.getConnectedCount() == 2)

    // Espera 2 segons
    delay(2000)

    // El client A continua enviant heartbeats
    println("Client A envia un PING")

    check(manager.heartbeat(clientA))

    // Espera 1,5 segons més
    delay(1500)

    // El client B ja porta més de 3 segons sense heartbeat
    val expiredClients = manager.getExpiredClients()

    println("\nComprovant els clients:")

    println("Client A caducat: ${clientA in expiredClients}")
    println("Client B caducat: ${clientB in expiredClients}")

    // Comprova que només hagi caducat el client B
    check(clientA !in expiredClients)
    check(clientB in expiredClients)
    check(expiredClients.size == 1)

    println(
        "Clients registrats: ${manager.getConnectedCount()}"
    )

    // Comprova que un client eliminat no pugui
    // tornar a registrar-se enviant només un PING
    val accepted = manager.heartbeat(clientB)

    println("\nPING del client desconnectat acceptat: $accepted")

    check(!accepted)

    // El client A es desconnecta voluntàriament
    manager.removeClient(clientA)

    println(
        "Clients registrats: ${manager.getConnectedCount()}"
    )

    check(manager.getConnectedCount() == 0)

    println("\nTotes les proves de heartbeat superades")
}