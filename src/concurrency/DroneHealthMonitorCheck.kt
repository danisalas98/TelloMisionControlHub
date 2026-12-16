package concurrency

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

fun main() = runBlocking {

    // Timeout reduït per agilitzar la prova
    val monitor = DroneHealthMonitor(
        timeoutMs = 2000L
    )

    // Comprova l'estat abans de rebre telemetria
    println("Estat inicial: ${monitor.isAvailable()}")

    check(!monitor.isAvailable())

    // Simula la recepció de telemetria
    monitor.recordTelemetry()

    println("Telemetria rebuda: ${monitor.isAvailable()}")

    check(monitor.isAvailable())

    // Espera un segon
    delay(1000)

    println("Després d'1 segon: ${monitor.isAvailable()}")

    check(monitor.isAvailable())

    // Espera fins a superar el timeout
    delay(1500)

    println("Després de 2,5 segons: ${monitor.isAvailable()}")

    check(!monitor.isAvailable())

    // Simula la recuperació de la comunicació
    monitor.recordTelemetry()

    println("Nova telemetria: ${monitor.isAvailable()}")

    check(monitor.isAvailable())

    // Reinicia el monitor
    monitor.reset()

    println("Monitor reiniciat: ${monitor.isAvailable()}")

    check(!monitor.isAvailable())

    println("\nTotes les proves del monitor superades")
}