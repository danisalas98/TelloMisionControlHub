package concurrency

import drone.DroneManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import model.DroneMode
import model.FlightSession
import model.RevocationReason
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea els gestors del sistema
    val droneManager = DroneManager()
    val queueManager = FlightQueueManager()
    val heartbeatManager = HeartbeatManager()
    val healthMonitor = DroneHealthMonitor()

    // Crea el servei de recepció contínua de telemetria
    val telemetryService = TelemetryService(
        droneManager,
        healthMonitor
    )

    // Crea el gestor d'aterratge de seguretat
    val landingManager =
        EmergencyLandingManager(droneManager)

    // Permet esperar el resultat de la revocació
    val revocation = CompletableDeferred<FlightSession>()

    // Crea el watchdog amb el monitor de telemetria
    val watchdog = FlightWatchdog(
        queueManager,
        heartbeatManager,
        healthMonitor
    ) { session, reason ->

        println("\nRevocació detectada")
        println("Pilot revocat: ${session.username}")
        println("Motiu: $reason")

        check(reason == RevocationReason.DRONE_UNAVAILABLE)

        // Intenta executar l'aterratge de seguretat
        val landed = landingManager.landSafely()

        println("Aterratge confirmat: $landed")

        // Com que hem interromput el simulador,
        // no s'ha de poder confirmar l'aterratge
        check(!landed)

        println("Nous torns bloquejats per seguretat")

        // Notifica que ha finalitzat la revocació
        revocation.complete(session)
    }

    try {

        // Inicia automàticament el dispositiu
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED)

        // Inicia la recepció contínua de telemetria
        telemetryService.start(this)

        // Espera fins a rebre la primera telemetria
        val firstTelemetry = withTimeout(10_000L) {
            telemetryService.telemetry.first()
        }

        println("\nPrimera telemetria rebuda:")
        println(firstTelemetry)

        check(healthMonitor.isAvailable())

        // Simula tres connexions de clients
        val clientA = UUID.randomUUID()
        val clientB = UUID.randomUUID()
        val clientC = UUID.randomUUID()

        // Client A obté el control
        val resultA = queueManager.requestTurn(
            clientA,
            "Client A"
        )

        check(resultA is TurnRequestResult.Granted)

        // Client B entra a la cua
        queueManager.requestTurn(clientB, "Client B")

        println("\nEstat inicial:")
        println(queueManager.getQueueState())

        // Enlaira el simulador
        val response = withContext(Dispatchers.IO) {
            droneManager.sendCommand("takeoff")
        }

        check(response == "ok")

        println("Simulador enlairat")

        // Inicia el watchdog
        watchdog.start(this)

        println("\nATURA EL PROCÉS FILL DEL SIMULADOR")
        println("Utilitza el PID indicat a l'arrencada")

        // Espera la detecció automàtica de la pèrdua
        // de comunicació i l'intent d'aterratge
        val session = withTimeout(45_000L) {
            revocation.await()
        }

        // Comprova que s'ha revocat el pilot correcte
        check(session.sessionId == clientA)

        // Comprova que el token anterior està invalidat
        check(
            !queueManager.validateToken(
                clientA,
                resultA.session.token.toString()
            )
        )

        // Comprova que el dron no està disponible
        check(!healthMonitor.isAvailable())

        println("\nEstat després de la revocació:")
        println(queueManager.getQueueState())

        // Client C demana torn després de la incidència
        val resultC = queueManager.requestTurn(
            clientC,
            "Client C"
        )

        println("\nClient C demana torn:")
        println(resultC)

        // Comprova que el client queda a la cua
        check(resultC is TurnRequestResult.Queued)
        check(resultC.position == 2)

        // Comprova l'estat final del sistema
        val state = queueManager.getQueueState()

        check(state.pilotActual == null)
        check(state.cua == listOf("Client B", "Client C"))

        println("\nEstat final:")
        println(state)

        println("\nProva de pèrdua de comunicació superada")

    } finally {

        // Cancel·la les corrutines de supervisió i recepció
        watchdog.stop()
        telemetryService.stop()

        // Allibera els recursos encara que es cancel·li la prova
        withContext(NonCancellable + Dispatchers.IO) {
            droneManager.stop()
        }
    }
}