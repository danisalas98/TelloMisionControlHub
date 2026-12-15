package concurrency

import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.collect
import model.DroneMode

fun main() = runBlocking {

    // Crea els gestors del sistema
    val droneManager = DroneManager()
    val healthMonitor = DroneHealthMonitor()

    val telemetryService = TelemetryService(
        droneManager,
        healthMonitor
    )

    try {

        // Inicia automàticament el simulador
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Comprova que estem utilitzant el simulador
        check(droneManager.mode == DroneMode.SIMULATED)

        // Encara no hem rebut cap telemetria
        check(telemetryService.getLatestTelemetry() == null)

        // Simula un primer client consumidor
        val clientA = launch {

            telemetryService.telemetry
                .take(3)
                .collect { data ->

                    println("Client A rep: $data")
                }
        }

        // Simula un segon client consumidor
        val clientB = launch {

            telemetryService.telemetry
                .take(3)
                .collect { data ->

                    println("Client B rep: $data")
                }
        }

        // Inicia la recepció contínua
        telemetryService.start(this)

        // Espera que els dos clients rebin les tres mostres
        withTimeout(15_000L) {

            clientA.join()
            clientB.join()
        }

        // Consulta l'última telemetria emmagatzemada
        val latestTelemetry =
            telemetryService.getLatestTelemetry()

        println("\nÚltima telemetria:")
        println(latestTelemetry)

        check(latestTelemetry != null)

        // Comprova que el monitor s'ha actualitzat
        println(
            "\nDron disponible: ${healthMonitor.isAvailable()}"
        )

        check(healthMonitor.isAvailable())

        // Simula un client que es connecta més tard
        println("\nEs connecta el client C:")

        withTimeout(3000L) {

            telemetryService.telemetry
                .take(1)
                .collect { data ->

                    println("Client C rep: $data")
                }
        }

        println("\nTotes les proves de telemetria superades")

    } finally {

        // Cancel·la la corrutina de telemetria
        telemetryService.stop()

        // Tanca els sockets UDP i el procés fill
        withContext(NonCancellable + Dispatchers.IO) {

            droneManager.stop()
        }
    }
}