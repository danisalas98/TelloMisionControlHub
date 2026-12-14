package simulator

fun main() {
    val manager = SimulatorManager()

    manager.registerShutdownHook()

    manager.start()

    check(manager.waitUntilReady()) {
        "El simulador no està disponible"
    }

    println("Simulador actiu: ${manager.isRunning()}")
    println("Finalitzant la JVM...")

    System.exit(0)
}