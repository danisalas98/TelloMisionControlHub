package concurrency

import drone.DroneManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import model.Telemetria

class TelemetryService(
    private val droneManager: DroneManager,
    private val droneHealthMonitor: DroneHealthMonitor
) {

    // Flux compartit de telemetria modificable internament
    private val _telemetry = MutableSharedFlow<Telemetria>(
        replay = 1,
        extraBufferCapacity = 10,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    // Flux públic de només lectura
    val telemetry: SharedFlow<Telemetria> =
        _telemetry.asSharedFlow()

    // Referència a la corrutina de recepció
    private var telemetryJob: Job? = null

    // Inicia la recepció contínua de telemetria
    @Synchronized
    fun start(scope: CoroutineScope) {

        // Evita iniciar diverses corrutines de recepció
        if (telemetryJob?.isCompleted == false) {
            return
        }

        // Reinicia el monitor de comunicació
        droneHealthMonitor.reset()

        // Executa la recepció UDP en un dispatcher d'E/S
        telemetryJob = scope.launch(Dispatchers.IO) {

            println("Servei de telemetria iniciat")

            try {

                // Rep telemetria mentre la corrutina estigui activa
                while (isActive) {

                    val data = droneManager.receiveTelemetry()

                    // Comprova que la telemetria sigui vàlida
                    if (data != null) {

                        // Actualitza el monitor de comunicació
                        droneHealthMonitor.recordTelemetry()

                        // Distribueix la telemetria als consumidors
                        _telemetry.emit(data)

                    } else {

                        // Evita un bucle constant si no hi ha dades
                        delay(100)
                    }
                }

            } catch (e: CancellationException) {

                // Respecta la cancel·lació de la corrutina
                throw e

            } catch (e: Exception) {

                // Mostra l'error només si la corrutina continua activa
                if (isActive) {

                    println(
                        "Error rebent telemetria: ${e.message}"
                    )
                }

            } finally {

                // Invalida el monitor quan finalitza la recepció
                droneHealthMonitor.reset()

                println("Servei de telemetria aturat")
            }
        }
    }

    // Retorna l'última telemetria registrada
    fun getLatestTelemetry(): Telemetria? {

        return telemetry.replayCache.lastOrNull()
    }

    // Sol·licita la cancel·lació de la corrutina
    @Synchronized
    fun stop() {

        telemetryJob?.cancel()
    }
}