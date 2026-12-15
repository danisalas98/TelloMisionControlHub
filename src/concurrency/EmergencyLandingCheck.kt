package concurrency

import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import model.DroneMode

fun main() = runBlocking {

    // Crea el gestor del dron
    val droneManager = DroneManager()

    try {

        // Inicia automàticament el dispositiu
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED) {
            "Aquesta prova només es pot fer amb el simulador"
        }

        // Crea el gestor d'aterratge
        val landingManager =
            EmergencyLandingManager(droneManager)

        // Enlaira el simulador
        println("\nEnlairant el simulador...")

        val takeoffResponse = withContext(Dispatchers.IO) {
            droneManager.sendCommand("takeoff")
        }

        check(takeoffResponse == "ok")

        // Consulta l'altura abans de l'aterratge
        val initialHeight = withContext(Dispatchers.IO) {
            droneManager.sendCommand("height?")
        }

        println("Altura abans de l'aterratge: $initialHeight")

        check(initialHeight == "50cm")

        // Executa l'aterratge de seguretat
        println("\nExecutant l'aterratge de seguretat...")

        val landed = landingManager.landSafely()

        check(landed)

        // Comprova l'altura final
        val finalHeight = withContext(Dispatchers.IO) {
            droneManager.sendCommand("height?")
        }

        println("Altura final: $finalHeight")

        check(finalHeight == "0cm")

        // Comprova què passa si el simulador ja està a terra
        println("\nProvant l'aterratge amb el dron a terra...")

        check(landingManager.landSafely())

        println("\nTotes les proves d'aterratge superades")

    } finally {

        // Tanca les connexions i el procés fill
        withContext(Dispatchers.IO) {
            droneManager.stop()
        }
    }
}