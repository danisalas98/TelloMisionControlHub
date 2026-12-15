package concurrency

import drone.DroneManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

    // Timeout reduït per agilitzar la prova
    val heartbeatManager = HeartbeatManager(
        timeoutMs = 3000L
    )

    val landingManager =
        EmergencyLandingManager(droneManager)

    // Permet esperar el resultat del procediment de seguretat
    val completed = CompletableDeferred<FlightSession?>()

    // Simula dues connexions de clients
    val clientA = UUID.randomUUID()
    val clientB = UUID.randomUUID()

    // Crea el watchdog i defineix el procediment de seguretat
    val watchdog = FlightWatchdog(
        queueManager,
        heartbeatManager
    ) { session, reason ->

        println("\nRevocació detectada")
        println("Pilot revocat: ${session.username}")
        println("Motiu: $reason")

        check(session.sessionId == clientA)
        check(reason == RevocationReason.DISCONNECTED)

        // Comprova que el token anterior està invalidat
        check(
            !queueManager.validateToken(
                session.sessionId,
                session.token.toString()
            )
        )

        // Comprova que no hi ha cap pilot actiu
        val state = queueManager.getQueueState()

        check(state.pilotActual == null)
        check(state.cua == listOf("Client B"))

        println("Estat abans de l'aterratge:")
        println(state)

        // Executa l'aterratge de seguretat
        val landed = landingManager.landSafely()

        if (landed) {

            println("\nEl dron torna a estar disponible")

            // Concedeix el torn al següent client
            val nextPilot = queueManager.markDroneAvailable()

            completed.complete(nextPilot)

        } else {

            // Manté bloquejats els nous torns
            println("No s'ha pogut confirmar l'aterratge")

            completed.complete(null)
        }
    }

    try {

        // Inicia el simulador automàticament
        withContext(Dispatchers.IO) {
            droneManager.start()
        }

        // Evita executar la prova amb el dron físic
        check(droneManager.mode == DroneMode.SIMULATED)

        // Client A demana el control
        val resultA = queueManager.requestTurn(
            clientA,
            "Client A"
        )

        check(resultA is TurnRequestResult.Granted)

        // Client B entra a la cua
        val resultB = queueManager.requestTurn(
            clientB,
            "Client B"
        )

        check(resultB is TurnRequestResult.Queued)

        println("\nEstat inicial:")
        println(queueManager.getQueueState())

        // Comprova el token abans de l'enlairament
        check(
            queueManager.validateToken(
                clientA,
                resultA.session.token.toString()
            )
        )

        // Enlaira el simulador
        val takeoff = withContext(Dispatchers.IO) {
            droneManager.sendCommand("takeoff")
        }

        check(takeoff == "ok")

        val initialHeight = withContext(Dispatchers.IO) {
            droneManager.sendCommand("height?")
        }

        check(initialHeight == "50cm")

        println("Altura inicial: $initialHeight")

        // Registra els clients al gestor de heartbeats
        heartbeatManager.registerClient(clientA)
        heartbeatManager.registerClient(clientB)

        // Inicia el watchdog
        watchdog.start(this)

        // Només el client B continua enviant heartbeats
        val heartbeatJob = launch {

            while (true) {

                delay(500)

                check(heartbeatManager.heartbeat(clientB))

                println("Client B envia PING")
            }
        }

        try {

            println("\nClient A deixa d'enviar PING")

            // Espera que finalitzi el procediment de seguretat
            val nextPilot = withTimeout(20_000L) {
                completed.await()
            }

            // Comprova que el següent pilot sigui el client B
            check(nextPilot?.sessionId == clientB)

            // Comprova que el token nou sigui diferent
            check(nextPilot.token != resultA.session.token)

            // Comprova que el nou token sigui vàlid
            check(
                queueManager.validateToken(
                    clientB,
                    nextPilot.token.toString()
                )
            )

            // Comprova que el simulador estigui a terra
            val finalHeight = withContext(Dispatchers.IO) {
                droneManager.sendCommand("height?")
            }

            check(finalHeight == "0cm")

            println("\nAltura final: $finalHeight")
            println("Nou pilot: ${nextPilot.username}")

            println("\nEstat final:")
            println(queueManager.getQueueState())

            println(
                "\nProva d'aterratge automàtic superada"
            )

        } finally {

            // Cancel·la la corrutina dels heartbeats
            heartbeatJob.cancelAndJoin()
        }

    } finally {

        // Atura el watchdog
        watchdog.stop()

        // Allibera els recursos encara que es cancel·li la prova
        withContext(NonCancellable + Dispatchers.IO) {
            droneManager.stop()
        }
    }
}