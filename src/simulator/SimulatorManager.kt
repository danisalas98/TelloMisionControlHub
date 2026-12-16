package simulator

import java.io.File
import java.util.concurrent.TimeUnit
import drone.DroneConnection
import java.io.IOException

class SimulatorManager {

    // Referència al procés fill del simulador
    private var process: Process? = null

    fun start() {

        // Evita iniciar el simulador més d'una vegada
        if (process?.isAlive == true) {
            println("El simulador ja està en execució")
            return
        }

        // Obté la ruta de l'executable de Java
        val javaHome = System.getProperty("java.home")
        val javaExecutable = File(javaHome, "bin/java.exe").absolutePath

        // Obté les classes i biblioteques del projecte
        val classpath = System.getProperty("java.class.path")

        // Configura el procés fill
        val processBuilder = ProcessBuilder(
            javaExecutable,
            "-cp",
            classpath,
            "simulator.TelloSimulatorKt"
        )

        // Unifica la sortida estàndard i la sortida d'errors
        processBuilder.redirectErrorStream(true)

        // Inicia el procés del simulador
        val child = processBuilder.start()
        process = child

        // Tanca l'entrada estàndard perquè no la necessitem
        child.outputStream.close()

        println("Procés del simulador iniciat. PID: ${child.pid()}")

        // Llegeix la sortida del procés sense bloquejar el programa principal
        Thread {
            child.inputStream.bufferedReader().use { reader ->
                reader.forEachLine { line ->
                    println("[Simulador] $line")
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun isRunning(): Boolean {
        return process?.isAlive == true
    }

    // Comprova si el simulador està preparat per rebre comandes
    fun waitUntilReady(): Boolean {

        repeat(10) {

            // Comprova que el procés continua actiu
            if (!isRunning()) {
                return false
            }

            try {
                val drone = DroneConnection(
                    host = "127.0.0.1",
                    timeoutMs = 500
                )

                try {
                    if (drone.sendCommand("command") == "ok") {
                        return true
                    }
                } finally {
                    drone.close()
                }

            } catch (e: IOException) {
                // El simulador encara no està disponible
            }

            // Espera abans de tornar-ho a intentar
            Thread.sleep(200)
        }

        return false
    }

    fun stop() {
        val child = process ?: return

        // Sol·licita la finalització del procés
        child.destroy()

        // Espera un màxim de 3 segons
        if (!child.waitFor(3, TimeUnit.SECONDS)) {

            // Força la finalització si encara continua actiu
            child.destroyForcibly()
            child.waitFor()
        }

        println("Procés del simulador aturat")

        process = null
    }

    // Registra el tancament automàtic del procés fill
    fun registerShutdownHook() {
        Runtime.getRuntime().addShutdownHook(
            Thread {
                println("Tancament de la JVM: aturant el simulador")
                stop()
            }
        )
    }
}