package concurrency

import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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

    try {

        // Inicia automàticament el simulador
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED)

        // Simula dues connexions de clients
        val clientA = UUID.randomUUID()
        val clientB = UUID.randomUUID()

        // Client A obté el control
        val resultA = queueManager.requestTurn(
            clientA,
            "Client A"
        )

        check(resultA is TurnRequestResult.Granted)

        val tokenA = resultA.session.token.toString()

        // Client B entra a la cua
        queueManager.requestTurn(clientB, "Client B")

        // Prova una comanda amb el token correcte
        println("\nClient A consulta la bateria:")

        val battery = commandManager.executeCommand(
            clientA,
            tokenA,
            "battery?"
        )

        println(battery)

        check(battery == CommandResult.Success("100"))

        // Prova un token incorrecte
        println("\nClient A utilitza un token incorrecte:")

        val invalidToken = commandManager.executeCommand(
            clientA,
            "incorrecte",
            "takeoff"
        )

        println(invalidToken)

        check(invalidToken == CommandResult.InvalidToken)

        // Prova el token des d'una altra connexió
        println("\nClient B intenta utilitzar el token del client A:")

        val stolenToken = commandManager.executeCommand(
            clientB,
            tokenA,
            "takeoff"
        )

        println(stolenToken)

        check(stolenToken == CommandResult.InvalidToken)

        // Prova una comanda no permesa
        println("\nClient A envia una comanda incorrecta:")

        val invalidCommand = commandManager.executeCommand(
            clientA,
            tokenA,
            "hola"
        )

        println(invalidCommand)

        check(invalidCommand == CommandResult.InvalidCommand)

        // Enlaira el simulador amb una comanda autoritzada
        println("\nClient A enlaira el simulador:")

        val takeoff = commandManager.executeCommand(
            clientA,
            tokenA,
            "takeoff"
        )

        println(takeoff)

        check(takeoff == CommandResult.Success("ok"))

        // Comprova l'altura
        val height = commandManager.executeCommand(
            clientA,
            tokenA,
            "height?"
        )

        println("Altura: $height")

        check(height == CommandResult.Success("50cm"))

        // Intenta enlairar-lo quan ja està volant
        println("\nClient A torna a intentar enlairar-lo:")

        val repeatedTakeoff = commandManager.executeCommand(
            clientA,
            tokenA,
            "takeoff"
        )

        println(repeatedTakeoff)

        check(repeatedTakeoff == CommandResult.DroneError("error"))

        // Aterra el simulador
        println("\nClient A aterra el simulador:")

        val land = commandManager.executeCommand(
            clientA,
            tokenA,
            "land"
        )

        println(land)

        check(land == CommandResult.Success("ok"))

        // Comprova l'altura final
        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "height?"
            ) == CommandResult.Success("0cm")
        )

        // Allibera el torn
        check(queueManager.releaseTurn(clientA, tokenA))

        // Intenta utilitzar un token revocat
        println("\nClient A intenta utilitzar el token revocat:")

        val revokedToken = commandManager.executeCommand(
            clientA,
            tokenA,
            "takeoff"
        )

        println(revokedToken)

        check(revokedToken == CommandResult.InvalidToken)

        println("\nTotes les proves de comandes superades")

    } finally {

        // Allibera els recursos del sistema
        withContext(NonCancellable + Dispatchers.IO) {
            droneManager.stop()
        }
    }
}