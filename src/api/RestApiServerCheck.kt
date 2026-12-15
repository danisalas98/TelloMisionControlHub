package api

import concurrency.CommandHistoryManager
import concurrency.DroneHealthMonitor
import concurrency.FlightCommandManager
import concurrency.FlightQueueManager
import concurrency.TelemetryService
import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import model.CommandResult
import model.DroneMode
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking<Unit> {

    // Crea els gestors del sistema
    val droneManager = DroneManager()
    val queueManager = FlightQueueManager()
    val historyManager = CommandHistoryManager()
    val healthMonitor = DroneHealthMonitor()

    val telemetryService = TelemetryService(
        droneManager,
        healthMonitor
    )

    val commandManager = FlightCommandManager(
        droneManager,
        queueManager,
        historyManager
    )

    // Crea el servidor REST amb els gestors compartits
    val restApiServer = RestApiServer(
        queueManager,
        historyManager,
        telemetryService
    )

    try {

        // Inicia automàticament el simulador
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED)

        // Inicia la recepció de telemetria
        telemetryService.start(this)

        // Espera la primera telemetria
        withTimeout(10_000L) {

            telemetryService.telemetry.first()
        }

        // Crea tres sessions de client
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

        // Els clients B i C entren a la cua
        queueManager.requestTurn(clientB, "Client B")
        queueManager.requestTurn(clientC, "Client C")

        // Executa comandes per generar l'historial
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
                "height?"
            ) == CommandResult.Success("0cm")
        )

        // Inicia el servidor HTTP
        restApiServer.start()

        println("\nEndpoints disponibles:")

        println("http://localhost:8082/api/v1/queue")
        println("http://localhost:8082/api/v1/history")
        println("http://localhost:8082/api/v1/telemetry")

        println("\nConsulta els endpoints abans de continuar")
        println("Prem ENTER per aturar el sistema")

        // Manté el servidor actiu durant les proves
        withContext(Dispatchers.IO) {

            readln()
        }

    } finally {

        // Atura el servidor HTTP
        restApiServer.stop()

        // Atura la recepció de telemetria
        telemetryService.stop()

        // Allibera els recursos del dron
        withContext(NonCancellable + Dispatchers.IO) {

            droneManager.stop()
        }
    }
}