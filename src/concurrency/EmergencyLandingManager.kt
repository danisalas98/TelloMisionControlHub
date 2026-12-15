package concurrency

import drone.DroneManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import model.DroneMode

class EmergencyLandingManager(
    private val droneManager: DroneManager
) {

    // Comparteix el Mutex amb FlightCommandManager
    private val commandMutex = droneManager.commandMutex

    // Executa el procediment d'aterratge de seguretat
    suspend fun landSafely(): Boolean = commandMutex.withLock {

        // Aquesta versió només està validada amb el simulador
        if (droneManager.mode != DroneMode.SIMULATED) {

            println("No es pot confirmar l’aterratge sense el simulador actiu")

            return@withLock false
        }

        // Completa el procediment de seguretat una vegada iniciat
        withContext(Dispatchers.IO + NonCancellable) {

            try {

                println("Iniciant el procediment de seguretat")

                // Envia l'ordre d'aterratge
                val response = droneManager.sendCommand("land")

                println("Resposta a land: $response")

                // Consulta l'altura després de l'aterratge
                val heightResponse =
                    droneManager.sendCommand("height?")

                println("Altura actual: $heightResponse")

                // Converteix la resposta a un valor numèric
                val height = heightResponse
                    .trim()
                    .removeSuffix("cm")
                    .toIntOrNull()

                // Comprova que el simulador estigui a terra
                if (height == 0) {

                    println("Aterratge de seguretat confirmat")

                    true

                } else {

                    println("No s'ha pogut confirmar l'aterratge")

                    false
                }

            } catch (e: CancellationException) {

                // Respecta les excepcions de cancel·lació
                throw e

            } catch (e: Exception) {

                println("Error durant l'aterratge: ${e.message}")

                false
            }
        }
    }
}
