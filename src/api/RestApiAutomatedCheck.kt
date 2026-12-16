package api

import com.google.gson.JsonParser
import concurrency.CommandHistoryManager
import concurrency.DroneHealthMonitor
import concurrency.FlightCommandManager
import concurrency.FlightQueueManager
import concurrency.TelemetryService
import drone.DroneManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import model.CommandResult
import model.DroneMode
import model.TurnRequestResult
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

fun main() {
    runBlocking {

        // Port compartit entre el servidor i el client HTTP
        val port = 8082

        // Crea els gestors del sistema
        val droneManager = DroneManager()
        val queueManager = FlightQueueManager()
        val historyManager = CommandHistoryManager()
        val healthMonitor = DroneHealthMonitor()

        val telemetryService = TelemetryService(
            droneManager,
            healthMonitor
        )

        val commandManager = FlightCommandManager(
            droneManager,
            queueManager,
            historyManager
        )

        // Crea el servidor REST amb el port indicat
        val restApiServer = RestApiServer(
            queueManager,
            historyManager,
            telemetryService,
            port
        )

        // Crea un client HTTP reutilitzable
        val httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build()

        val baseUrl = "http://127.0.0.1:$port/api/v1"

        // Funció auxiliar per executar peticions HTTP
        suspend fun request(
            path: String,
            method: String = "GET"
        ): HttpResponse<String> = withContext(Dispatchers.IO) {

            val httpRequest = HttpRequest.newBuilder()
                .uri(URI.create("$baseUrl/$path"))
                .timeout(Duration.ofSeconds(5))
                .method(
                    method,
                    HttpRequest.BodyPublishers.noBody()
                )
                .build()

            httpClient.send(
                httpRequest,
                HttpResponse.BodyHandlers.ofString()
            )
        }

        try {

            // Inicia l'API abans d'iniciar el simulador
            restApiServer.start()

            // ==========================================
            // PROVA 1: Cua inicial buida
            // ==========================================

            println("\nPROVA 1: Cua inicial buida")

            val emptyQueue = request("queue")

            check(emptyQueue.statusCode() == 200)

            val queueJson = JsonParser
                .parseString(emptyQueue.body())
                .asJsonObject

            // Comprova que la propietat existeixi
            check(queueJson.has("pilotActual"))

            // Comprova que el pilot sigui null
            check(queueJson.get("pilotActual").isJsonNull)

            // Comprova que la cua estigui buida
            check(queueJson.getAsJsonArray("cua").size() == 0)

            println(emptyQueue.body())

            println("PROVA 1 SUPERADA")

            // ==========================================
            // PROVA 2: Historial inicial buit
            // ==========================================

            println("\nPROVA 2: Historial inicial buit")

            val emptyHistory = request("history")

            check(emptyHistory.statusCode() == 200)

            val historyJson = JsonParser
                .parseString(emptyHistory.body())
                .asJsonArray

            check(historyJson.size() == 0)

            println(emptyHistory.body())

            println("PROVA 2 SUPERADA")

            // ==========================================
            // PROVA 3: Telemetria no disponible
            // ==========================================

            println("\nPROVA 3: Telemetria no disponible")

            val unavailableTelemetry = request("telemetry")

            check(unavailableTelemetry.statusCode() == 503)

            val errorJson = JsonParser
                .parseString(unavailableTelemetry.body())
                .asJsonObject

            check(
                errorJson.get("error").asString ==
                        "Telemetria no disponible"
            )

            println("HTTP ${unavailableTelemetry.statusCode()}")
            println(unavailableTelemetry.body())

            println("PROVA 3 SUPERADA")

            // ==========================================
            // PROVA 4: Peticions incorrectes
            // ==========================================

            println("\nPROVA 4: Peticions incorrectes")

            val invalidMethod = request("queue", "POST")

            check(invalidMethod.statusCode() == 405)

            check(
                invalidMethod.headers()
                    .firstValue("Allow")
                    .orElse("") == "GET"
            )

            check(request("inexistent").statusCode() == 404)

            check(request("queue/prova").statusCode() == 404)

            println("Mètode no permès: 405")
            println("Ruta inexistent: 404")
            println("Ruta incorrecta: 404")

            println("PROVA 4 SUPERADA")

            // ==========================================
            // INICI DEL SIMULADOR
            // ==========================================

            println("\nIniciant el simulador...")

            withContext(Dispatchers.IO) {
                droneManager.start()
            }

            // Evita continuar la prova amb el dron físic
            check(droneManager.mode == DroneMode.SIMULATED)

            // Inicia la recepció de telemetria
            telemetryService.start(this)

            // Espera la primera telemetria vàlida
            withTimeout(10.seconds) {
                telemetryService.telemetry.first()
            }

            // Crea tres sessions de client
            val clientA = UUID.randomUUID()
            val clientB = UUID.randomUUID()
            val clientC = UUID.randomUUID()

            // Client A obté el primer torn
            val resultA = queueManager.requestTurn(
                clientA,
                "Client A"
            )

            check(resultA is TurnRequestResult.Granted)

            val tokenA = resultA.session.token.toString()

            // Clients B i C entren a la cua
            queueManager.requestTurn(clientB, "Client B")
            queueManager.requestTurn(clientC, "Client C")

            // Genera comandes reals per a l'historial
            check(
                commandManager.executeCommand(
                    clientA,
                    tokenA,
                    "battery?"
                ) == CommandResult.Success("100")
            )

            check(
                commandManager.executeCommand(
                    clientA,
                    tokenA,
                    "height?"
                ) == CommandResult.Success("0cm")
            )

            // ==========================================
            // PROVA 5: Cua amb clients
            // ==========================================

            println("\nPROVA 5: Cua amb clients")

            val queueResponse = request("queue")

            check(queueResponse.statusCode() == 200)

            val activeQueue = JsonParser
                .parseString(queueResponse.body())
                .asJsonObject

            check(
                activeQueue.get("pilotActual").asString ==
                        "Client A"
            )

            val queuedClients = activeQueue
                .getAsJsonArray("cua")
                .map { it.asString }

            check(
                queuedClients == listOf("Client B", "Client C")
            )

            println(queueResponse.body())

            println("PROVA 5 SUPERADA")

            // ==========================================
            // PROVA 6: Historial amb comandes
            // ==========================================

            println("\nPROVA 6: Historial amb comandes")

            val historyResponse = request("history")

            check(historyResponse.statusCode() == 200)

            val records = JsonParser
                .parseString(historyResponse.body())
                .asJsonArray

            check(records.size() == 2)

            val firstRecord = records[0].asJsonObject
            val secondRecord = records[1].asJsonObject

            // Comprova els identificadors
            check(firstRecord.get("id").asLong == 1L)
            check(secondRecord.get("id").asLong == 2L)

            // Comprova els usuaris
            check(
                firstRecord.get("usuari").asString == "Client A"
            )

            check(
                secondRecord.get("usuari").asString == "Client A"
            )

            // Comprova les comandes i respostes
            check(
                firstRecord.get("comanda").asString == "battery?"
            )

            check(
                firstRecord.get("resposta").asString == "100"
            )

            check(
                secondRecord.get("comanda").asString == "height?"
            )

            check(
                secondRecord.get("resposta").asString == "0cm"
            )

            // Valida el format de les dates
            Instant.parse(firstRecord.get("dataHora").asString)
            Instant.parse(secondRecord.get("dataHora").asString)

            println(historyResponse.body())

            println("PROVA 6 SUPERADA")

            // ==========================================
            // PROVA 7: Telemetria disponible
            // ==========================================

            println("\nPROVA 7: Telemetria disponible")

            val telemetryResponse = request("telemetry")

            check(telemetryResponse.statusCode() == 200)

            val telemetryJson = JsonParser
                .parseString(telemetryResponse.body())
                .asJsonObject

            // Comprova totes les propietats de telemetria
            check(telemetryJson.get("bateria").asInt == 100)
            check(telemetryJson.get("altura").asInt == 0)
            check(telemetryJson.get("temperaturaMin").asInt == 20)
            check(telemetryJson.get("temperaturaMax").asInt == 25)
            check(telemetryJson.get("velocitatX").asInt == 0)
            check(telemetryJson.get("velocitatY").asInt == 0)
            check(telemetryJson.get("velocitatZ").asInt == 0)

            println(telemetryResponse.body())

            println("PROVA 7 SUPERADA")

            // ==========================================
            // PROVA 8: Peticions concurrents
            // ==========================================

            println("\nPROVA 8: Peticions HTTP concurrents")

            val endpoints = listOf(
                "queue",
                "history",
                "telemetry"
            )

            // Crea 30 peticions de manera concurrent
            val jobs = (0..<30).map { number ->

                async(Dispatchers.IO) {

                    val endpoint = endpoints[
                        number % endpoints.size
                    ]

                    val response = request(endpoint)

                    // Comprova el codi HTTP
                    check(response.statusCode() == 200)

                    // Comprova que la resposta sigui JSON vàlid
                    JsonParser.parseString(response.body())

                    // Obté el tipus de contingut de la resposta
                    // Si és null, retorna una cadena buida
                    val contentType = response.headers()
                        .firstValue("Content-Type")
                        .orElse("")
                        .orEmpty()

                    // Comprova que el contingut sigui JSON
                    check(
                        contentType.startsWith("application/json")
                    )

                    // Comprova la política de memòria cau
                    check(
                        response.headers()
                            .firstValue("Cache-Control")
                            .orElse("") == "no-store"
                    )

                    response.statusCode()
                }
            }

            // Espera totes les respostes HTTP
            val results = withTimeout(30.seconds) {
                jobs.awaitAll()
            }

            check(results.size == 30)
            check(results.all { it == 200 })

            println("Peticions totals: ${results.size}")
            println("Peticions correctes: ${results.count { it == 200 }}")
            println("Peticions fallides: ${results.count { it != 200 }}")

            println("PROVA 8 SUPERADA")

            println(
                "\nTotes les proves automatitzades de l'API superades"
            )

        } finally {

            // Atura el servidor HTTP
            restApiServer.stop()

            // Atura la recepció de telemetria
            telemetryService.stop()

            // Allibera els recursos del dron
            withContext(NonCancellable + Dispatchers.IO) {

                try {
                    droneManager.stop()
                } finally {
                    httpClient.close()
                }
            }
        }
    }
}