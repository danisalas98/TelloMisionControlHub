package drone

fun main() {
    val manager = DroneManager()

    try {
        manager.start()

        println("Mode actual: ${manager.mode}")

        println("Bateria: ${manager.sendCommand("battery?")}")

        repeat(3) {
            println(manager.receiveTelemetry())
        }

    } finally {
        manager.stop()
    }
}