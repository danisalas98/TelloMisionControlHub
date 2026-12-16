package broker

import com.google.gson.JsonParser
import drone.DroneManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import model.CommandResult
import model.RevocationReason
import model.TurnRequestResult
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// Espera una notificació del tipus indicat
private suspend inline fun <reified T : BrokerEvent>
        BrokerClient.next(): T = withTimeout(12_000L) {

    var event = events.receive()

    // Ignora les notificacions d'altres tipus
    while (event !is T) {
        event = events.receive()
    }

    event
}

// Executa una consulta HTTP a l'API REST
private fun get(path: String): String {

    val request = HttpRequest.newBuilder(
        URI.create(
            "http://127.0.0.1:8082/api/v1/$path"
        )
    )
        .timeout(Duration.ofSeconds(5))
        .build()

    // Tanca automàticament el client HTTP
    return HttpClient.newHttpClient().use { client ->

        val response = client.send(
            request,
            HttpResponse.BodyHandlers.ofString()
        )

        check(response.statusCode() == 200)

        response.body()
    }
}

fun main() {

    runBlocking {

        // ==========================================
        // PROVA 1: ARRANCADA PARCIAL
        // ==========================================

        println("\nPROVA 1: Arrencada parcial")

        // Ocupa el port HTTP abans d'iniciar el Broker
        ServerSocket(
            8082,
            1,
            InetAddress.getByName("127.0.0.1")
        ).use {

            val failed = BrokerCoordinator(
                DroneManager(simulatorOnly = true)
            )

            try {

                // L'arrencada ha de fallar perquè
                // el port HTTP està ocupat
                val result = runCatching {
                    failed.start()
                }

                check(
                    result.exceptionOrNull()
                            is java.net.BindException
                )

                check(!failed.isRunning)

            } finally {

                failed.stop()
            }
        }

        println("PROVA 1 SUPERADA")

        // ==========================================
        // INICI DEL BROKER
        // ==========================================

        val broker = BrokerCoordinator(
            DroneManager(simulatorOnly = true)
        )

        try {

            broker.start()

            // Comprova que una segona arrencada
            // no creï recursos duplicats
            broker.start()

            // Espera que arribi telemetria vàlida
            withTimeout(10_000L) {
                broker.telemetry.first {
                    it.altura == 0
                }
            }

            // Registra tres clients autenticats
            val a = broker.registerAuthenticated("Anna")
            val b = broker.registerAuthenticated("Biel")
            val c = broker.registerAuthenticated("Carla")

            // ==========================================
            // PROVA 2: CUA FIFO I PERMISOS
            // ==========================================

            println("\nPROVA 2: Cua FIFO i permisos")

            // Anna obté el primer torn
            check(
                broker.requestTurn(a.id)
                        is TurnRequestResult.Granted
            )

            // Rep el token mitjançant una notificació
            val token = a.next<BrokerEvent.Granted>()
                .session.token.toString()

            // Biel entra a la cua
            check(
                broker.requestTurn(b.id) ==
                        TurnRequestResult.Queued(1)
            )

            // No permet afegir Biel dues vegades
            check(
                broker.requestTurn(b.id) ==
                        TurnRequestResult.AlreadyQueued
            )

            // Carla entra a la segona posició
            check(
                broker.requestTurn(c.id) ==
                        TurnRequestResult.Queued(2)
            )

            // Biel no pot utilitzar el token d'Anna
            check(
                broker.command(
                    b.id,
                    token,
                    "takeoff"
                ) == CommandResult.InvalidToken
            )

            // Anna no pot enviar comandes incorrectes
            check(
                broker.command(
                    a.id,
                    token,
                    "ordre"
                ) == CommandResult.InvalidCommand
            )

            println("PROVA 2 SUPERADA")

            // ==========================================
            // PROVA 3: COMANDES, TELEMETRIA I REST
            // ==========================================

            println("\nPROVA 3: Comandes i API REST")

            // Anna enlaira el simulador
            check(
                broker.command(
                    a.id,
                    token,
                    "takeoff"
                ) == CommandResult.Success("ok")
            )

            // Espera que la telemetria indiqui
            // que el simulador està volant
            withTimeout(6_000L) {
                broker.telemetry.first {
                    it.altura > 0
                }
            }

            // Consulta l'estat de la cua mitjançant HTTP
            val queueJson = JsonParser
                .parseString(get("queue"))
                .asJsonObject

            check(
                queueJson.get("pilotActual").asString ==
                        "Anna"
            )

            val waiting = queueJson
                .getAsJsonArray("cua")
                .map { it.asString }

            check(waiting == listOf("Biel", "Carla"))

            // Consulta l'historial mitjançant HTTP
            val historyJson = JsonParser
                .parseString(get("history"))
                .asJsonArray

            check(historyJson.size() == 1)

            check(
                historyJson[0]
                    .asJsonObject
                    .get("comanda")
                    .asString == "takeoff"
            )

            // Consulta la telemetria mitjançant HTTP
            val telemetryJson = JsonParser
                .parseString(get("telemetry"))
                .asJsonObject

            check(
                telemetryJson.get("altura").asInt > 0
            )

            println("PROVA 3 SUPERADA")

            // ==========================================
            // PROVA 4: ALLIBERAMENT CONCURRENT
            // ==========================================

            println("\nPROVA 4: Alliberament concurrent")

            // Crea dotze peticions d'alliberament
            // del mateix torn
            val releases = List(12) {

                async(Dispatchers.Default) {

                    broker.releaseTurn(
                        a.id,
                        token
                    )
                }

            }.awaitAll()

            // Només una petició pot tenir èxit
            check(releases.count { it } == 1)

            println("Alliberaments correctes: 1")

            // El token anterior ha de ser invàlid
            check(
                broker.command(
                    a.id,
                    token,
                    "takeoff"
                ) == CommandResult.InvalidToken
            )

            println("Token anterior revocat correctament")

            println("PROVA 4 SUPERADA")

            // ==========================================
            // PROVA 5: ATERRATGE ABANS DEL SEGÜENT TORN
            // ==========================================

            println("\nPROVA 5: Aterratge de seguretat")

            // Espera que Biel rebi el torn
            val next = b.next<BrokerEvent.Granted>()
                .session

            // Comprova que el token sigui diferent
            check(next.token.toString() != token)

            // Comprova que el torn pertanyi a Biel
            check(next.sessionId == b.id)

            // Comprova l'altura mitjançant la telemetria
            val data = broker.telemetry.replayCache
                .lastOrNull()

            check(data?.altura == 0)

            // Comprova també l'altura mitjançant UDP
            check(
                broker.command(
                    b.id,
                    next.token.toString(),
                    "height?"
                ) == CommandResult.Success("0cm")
            )

            // Comprova l'altura mitjançant l'API REST
            val groundTelemetry = JsonParser
                .parseString(get("telemetry"))
                .asJsonObject

            check(
                groundTelemetry.get("altura").asInt == 0
            )

            check(broker.status(c.id) == 1)

            println("Nou pilot: Biel")
            println("Altura UDP: 0cm")
            println("Altura telemetria: 0cm")
            println("Altura API REST: 0cm")

            println("PROVA 5 SUPERADA")

            // ==========================================
            // PROVA 6: DESCONNEXIÓ I ATURADA
            // ==========================================

            println("\nPROVA 6: Desconnexió i aturada")

            // Desconnecta el pilot actual
            broker.disconnect(b.id)

            // Comprova que es pugui repetir
            // la desconnexió sense errors
            broker.disconnect(b.id)

            // Carla ha de rebre el següent torn
            c.next<BrokerEvent.Granted>()

            check(broker.status(c.id) == 0)

            // Biel ja no pot enviar heartbeats
            check(!broker.ping(b.id))

            // Atura tot el sistema
            broker.stop()

            // Carla ha de rebre una notificació de revocació
            val revoked = c.next<BrokerEvent.Revoked>()

            check(
                revoked.reason ==
                        RevocationReason.SERVER_SHUTDOWN
            )

            check(!broker.isRunning)

            println("PROVA 6 SUPERADA")

        } finally {

            broker.stop()
        }

        // ==========================================
        // PROVA 7: PÈRDUA DE HEARTBEAT
        // ==========================================

        println("\nPROVA 7: Pèrdua de heartbeat")

        val drone = DroneManager(
            simulatorOnly = true
        )

        // Redueix el temps de heartbeat només
        // per no haver d'esperar quinze segons
        val timed = BrokerCoordinator(
            drone,
            heartbeatTimeoutMs = 2500
        )

        try {

            timed.start()

            withTimeout(10_000L) {
                timed.telemetry.first()
            }

            val a = timed.registerAuthenticated("A")
            val b = timed.registerAuthenticated("B")

            // A obté el torn
            timed.requestTurn(a.id)

            a.next<BrokerEvent.Granted>()

            // B entra a la cua
            timed.requestTurn(b.id)

            // Només B envia heartbeats periòdicament
            val keepAlive = launch {

                while (timed.ping(b.id)) {
                    delay(250)
                }
            }

            try {

                // A ha de perdre el torn
                val revoked = a.next<BrokerEvent.Revoked>()

                check(
                    revoked.reason ==
                            RevocationReason.DISCONNECTED
                )

                // B rep un nou token
                val token = b.next<BrokerEvent.Granted>()
                    .session.token.toString()

                check(timed.status(a.id) == null)

                println("PROVA 7 SUPERADA")

                // ==========================================
                // PROVA 8: PÈRDUA DE COMUNICACIÓ UDP
                // ==========================================

                println("\nPROVA 8: Pèrdua de comunicació UDP")

                val c = timed.registerAuthenticated("C")

                timed.requestTurn(c.id)

                // Atura el simulador per provocar
                // una pèrdua de comunicació
                drone.stop()

                // El pilot ha de perdre el torn
                val droneError =
                    b.next<BrokerEvent.Revoked>()

                check(
                    droneError.reason ==
                            RevocationReason.DRONE_UNAVAILABLE
                )

                // El token anterior ha de ser invàlid
                check(
                    timed.command(
                        b.id,
                        token,
                        "battery?"
                    ) == CommandResult.InvalidToken
                )

                // Manté C connectat mentre comprovem
                // que no se li concedeixi cap torn
                repeat(6) {

                    check(timed.ping(c.id))

                    check(timed.status(c.id) == 1)

                    check(timed.status(b.id) == -1)

                    delay(250)
                }

                println("Token anterior invalidat")
                println("Nous torns bloquejats")

                println("PROVA 8 SUPERADA")

            } finally {

                keepAlive.cancelAndJoin()
            }

        } finally {

            timed.stop()
        }

        println(
            "\nTotes les proves d'integració del Broker superades"
        )
    }
}