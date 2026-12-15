package concurrency

import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import model.CommandResult
import model.DroneMode
import model.TurnRequestResult
import java.time.Instant
import java.util.UUID

fun main() = runBlocking {

    // Crea els gestors del sistema
    val droneManager = DroneManager()
    val queueManager = FlightQueueManager()
    val historyManager = CommandHistoryManager()

    // Proporciona el gestor d'historial compartit
    val commandManager = FlightCommandManager(
        droneManager,
        queueManager,
        historyManager
    )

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

        // ==========================================
        // PROVA 1: Historial inicial buit
        // ==========================================

        println("\nHistorial inicial:")
        println(historyManager.getHistory())

        check(historyManager.getCommandCount() == 0)

        println("PROVA 1 SUPERADA")

        // ==========================================
        // PROVA 2: Comandes autoritzades
        // ==========================================

        println("\nExecutant comandes autoritzades...")

        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "battery?"
            ) == CommandResult.Success("100")
        )

        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "takeoff"
            ) == CommandResult.Success("ok")
        )

        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "height?"
            ) == CommandResult.Success("50cm")
        )

        // Comprova que també es registrin errors del dron
        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "takeoff"
            ) == CommandResult.DroneError("error")
        )

        // Aterra el simulador
        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "land"
            ) == CommandResult.Success("ok")
        )

        // Comprova el nombre de comandes registrades
        check(historyManager.getCommandCount() == 5)

        println("Comandes registrades: 5")
        println("PROVA 2 SUPERADA")

        // ==========================================
        // PROVA 3: Comandes no autoritzades
        // ==========================================

        println("\nExecutant comandes no autoritzades...")

        // Token incorrecte
        check(
            commandManager.executeCommand(
                clientA,
                "incorrecte",
                "takeoff"
            ) == CommandResult.InvalidToken
        )

        // Token utilitzat per un altre client
        check(
            commandManager.executeCommand(
                clientB,
                tokenA,
                "takeoff"
            ) == CommandResult.InvalidToken
        )

        // Comanda no permesa
        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "hola"
            ) == CommandResult.InvalidCommand
        )

        // Allibera el torn del client A
        check(queueManager.releaseTurn(clientA, tokenA))

        // Intenta utilitzar un token revocat
        check(
            commandManager.executeCommand(
                clientA,
                tokenA,
                "takeoff"
            ) == CommandResult.InvalidToken
        )

        // Les peticions rebutjades no modifiquen l'historial
        check(historyManager.getCommandCount() == 5)

        println("Comandes registrades: 5")
        println("PROVA 3 SUPERADA")

        // ==========================================
        // PROVA 4: Validació de l'historial
        // ==========================================

        val history = historyManager.getHistory()

        // Comprova els identificadors
        check(
            history.map { it.id } == (1L..5L).toList()
        )

        // Comprova el nom del pilot
        check(
            history.all { it.usuari == "Client A" }
        )

        // Comprova l'ordre de les comandes
        check(
            history.map { it.comanda } == listOf(
                "battery?",
                "takeoff",
                "height?",
                "takeoff",
                "land"
            )
        )

        // Comprova les respostes rebudes
        check(
            history.map { it.resposta } == listOf(
                "100",
                "ok",
                "50cm",
                "error",
                "ok"
            )
        )

        // Mostra els registres i valida les dates
        println("\nHistorial final:")

        history.forEach { record ->

            Instant.parse(record.dataHora)

            println(record)
        }

        println("\nPROVA 4 SUPERADA")

        println("\nTotes les proves d'integració de l'historial superades")

    } finally {

        // Allibera els recursos del sistema
        withContext(NonCancellable + Dispatchers.IO) {
            droneManager.stop()
        }
    }
}