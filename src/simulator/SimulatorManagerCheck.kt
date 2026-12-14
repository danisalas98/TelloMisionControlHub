package simulator

import drone.DroneConnection
import drone.TelemetryReceiver

fun main() {
    val manager = SimulatorManager()

    manager.registerShutdownHook()

    try {
        println("Iniciant el simulador...")

        manager.start()

        if (!manager.waitUntilReady()) {
            println("El simulador no està disponible")
            return
        }

        println("Simulador preparat per rebre comandes")

        val drone = DroneConnection("127.0.0.1")
        val receiver = TelemetryReceiver(host = "127.0.0.1")

        try {
            val response = drone.sendCommand("command")
            println("Command: $response")

            if (response != "ok") {
                return
            }

            println("Bateria: ${drone.sendCommand("battery?")}%")

            repeat(3) {
                println(receiver.receiveTelemetry())
            }

        } finally {
            receiver.close()
            drone.close()
        }

    } finally {
        manager.stop()

        println("Simulador actiu: ${manager.isRunning()}")
    }
}