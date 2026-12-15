package concurrency

import java.util.concurrent.TimeUnit

class DroneHealthMonitor(
    private val timeoutMs: Long = 5000L
) {

    // Moment de recepció de l'última telemetria vàlida
    @Volatile
    private var lastTelemetryNanos: Long? = null

    // Converteix el timeout a nanosegons
    private val timeoutNanos =
        TimeUnit.MILLISECONDS.toNanos(timeoutMs)

    init {
        // Comprova que el timeout sigui positiu
        require(timeoutMs > 0) {
            "El timeout ha de ser superior a zero"
        }
    }

    // Registra la recepció d'una telemetria vàlida
    fun recordTelemetry() {

        lastTelemetryNanos = System.nanoTime()
    }

    // Comprova si s'ha rebut telemetria recentment
    fun isAvailable(): Boolean {

        // Si encara no hem rebut telemetria,
        // no podem considerar el dron disponible
        val lastTelemetry =
            lastTelemetryNanos ?: return false

        val now = System.nanoTime()

        // Comprova que no s'hagi superat el timeout
        return now - lastTelemetry < timeoutNanos
    }

    // Reinicia l'estat del monitor
    fun reset() {

        lastTelemetryNanos = null
    }
}