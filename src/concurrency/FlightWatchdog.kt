package concurrency

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import model.FlightSession
import model.RevocationReason
import java.util.UUID

class FlightWatchdog(
    private val queueManager: FlightQueueManager,
    private val heartbeatManager: HeartbeatManager,

    // Monitor opcional de la comunicació amb el dron
    private val droneHealthMonitor: DroneHealthMonitor? = null,

    // Notifica la pèrdua de connexió d'un client
    private val onDisconnected: suspend (UUID) -> Unit = {},

    // Notifica la revocació d'un torn de vol
    private val onRevoked: suspend (
        FlightSession,
        RevocationReason
    ) -> Unit
) {

    // Referència a la corrutina del watchdog
    private var watchdogJob: Job? = null

    companion object {

        // Interval entre comprovacions en mil·lisegons
        private const val CHECK_INTERVAL_MS = 250L
    }

    // Inicia la supervisió automàtica
    @Synchronized
    fun start(scope: CoroutineScope) {

        // Evita iniciar diversos watchdogs
        if (watchdogJob?.isCompleted == false) {
            return
        }

        watchdogJob = scope.launch {

            println("Watchdog iniciat")

            try {

                // Manté la supervisió mentre estigui actiu
                while (isActive) {

                    // Comprova l'estat de la comunicació amb el dron
                    checkDroneHealth()

                    // Comprova les connexions dels clients
                    checkConnections()

                    // Comprova la caducitat del torn actual
                    checkTurnExpiration()

                    // Suspèn la corrutina abans de repetir
                    delay(CHECK_INTERVAL_MS)
                }

            } finally {
                println("Watchdog aturat")
            }
        }
    }

    // Comprova si el dron continua enviant telemetria
    private suspend fun checkDroneHealth() {

        // Si no hi ha monitor, omet aquesta comprovació
        val monitor = droneHealthMonitor ?: return

        // Si el dron està disponible, no cal actuar
        if (monitor.isAvailable()) {
            return
        }

        // Bloqueja nous torns i revoca el pilot actual
        val revokedSession =
            queueManager.markDroneUnavailable()

        // Notifica la revocació si hi havia un pilot actiu
        if (revokedSession != null) {

            println("Comunicació amb el dron perduda")

            onRevoked(
                revokedSession,
                RevocationReason.DRONE_UNAVAILABLE
            )
        }
    }

    // Comprova si algun client ha perdut la connexió
    private suspend fun checkConnections() {

        // Obté els clients que han superat el timeout
        val expiredClients =
            heartbeatManager.getExpiredClients()

        // Guarda les sessions de vol revocades
        val revokedSessions = mutableListOf<FlightSession>()

        // Elimina els clients caducats de la cua
        for (sessionId in expiredClients) {

            println("Connexió perduda: $sessionId")

            val revokedSession =
                queueManager.disconnectClient(sessionId)

            // Guarda la sessió si era el pilot actual
            if (revokedSession != null) {
                revokedSessions.add(revokedSession)
            }
        }

        // Notifica les revocacions dels torns
        for (session in revokedSessions) {

            onRevoked(
                session,
                RevocationReason.DISCONNECTED
            )
        }

        // Notifica les desconnexions al Broker
        for (sessionId in expiredClients) {
            onDisconnected(sessionId)
        }
    }

    // Comprova si el torn actual ha caducat
    private suspend fun checkTurnExpiration() {

        val expiredSession = queueManager.expireTurn()

        // Notifica la revocació si el torn ha caducat
        if (expiredSession != null) {

            println(
                "Torn caducat: ${expiredSession.username}"
            )

            onRevoked(
                expiredSession,
                RevocationReason.TIMEOUT
            )
        }
    }

    // Sol·licita la cancel·lació del watchdog
    @Synchronized
    fun stop() {
        watchdogJob?.cancel()
    }
}