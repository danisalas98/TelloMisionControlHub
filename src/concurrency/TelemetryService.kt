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
import java.util.concurrent.TimeUnit

class TelemetryService(
    private val droneManager: DroneManager,
    private val droneHealthMonitor: DroneHealthMonitor
) {

    // Guarda les dades de telemetria i el moment de recepció
    private data class TelemetrySample(
        val data: Telemetria,
        val receivedAt: Long
    )

    // Última mostra rebuda, compartida entre diferents fils
    @Volatile
    private var latestSample: TelemetrySample? = null

    // Temps màxim durant el qual considerem recent una mostra
    private val maxAgeNanos =
        TimeUnit.SECONDS.toNanos(5)

    // Flux compartit de telemetria
    private val _telemetry = MutableSharedFlow<Telemetria>(
        replay = 1,
        extraBufferCapacity = 10,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    // Els altres components només poden llegir el flux
    val telemetry: SharedFlow<Telemetria> =
        _telemetry.asSharedFlow()

    // Corrutina encarregada de rebre la telemetria
    private var telemetryJob: Job? = null

    // Inicia la recepció contínua de telemetria
    @Synchronized
    fun start(scope: CoroutineScope) {

        // Evita iniciar el servei dues vegades
        if (telemetryJob?.isCompleted == false) {
            return
        }

        // Reinicia les dades i el monitor de comunicació
        latestSample = null
        droneHealthMonitor.reset()

        telemetryJob = scope.launch(Dispatchers.IO) {

            println("Servei de telemetria iniciat")

            try {

                while (isActive) {

                    // Rep les dades UDP del dron
                    val data = droneManager.receiveTelemetry()

                    if (data != null) {

                        // Guarda les dades i el moment de recepció
                        latestSample = TelemetrySample(
                            data,
                            System.nanoTime()
                        )

                        // Indica que el dron continua comunicant-se
                        droneHealthMonitor.recordTelemetry()

                        // Distribueix les dades als consumidors
                        _telemetry.emit(data)

                    } else {

                        // Evita un bucle constant sense dades
                        delay(100)
                    }
                }

            } catch (e: CancellationException) {

                throw e

            } catch (e: Exception) {

                if (isActive) {
                    println(
                        "Error rebent telemetria: ${e.message}"
                    )
                }

            } finally {

                droneHealthMonitor.reset()

                println("Servei de telemetria aturat")
            }
        }
    }

    // Retorna l'última telemetria registrada per a l'API REST
    fun getLatestTelemetry(): Telemetria? {

        return latestSample?.data
    }

    // Retorna la telemetria només si encara és recent
    // Opcionalment, comprova que sigui posterior a un moment concret
    fun getFreshTelemetry(
        afterNanos: Long? = null
    ): Telemetria? {

        val sample = latestSample ?: return null

        // Comprova l'antiguitat de la mostra
        val age = System.nanoTime() - sample.receivedAt

        if (age >= maxAgeNanos) {
            return null
        }

        // Comprova que el dron continuï disponible
        if (!droneHealthMonitor.isAvailable()) {
            return null
        }

        // Si indiquem un moment concret, la mostra ha de ser posterior
        if (
            afterNanos != null &&
            sample.receivedAt - afterNanos <= 0
        ) {
            return null
        }

        return sample.data
    }

    // Atura la corrutina de recepció
    @Synchronized
    fun stop() {

        telemetryJob?.cancel()
    }
}