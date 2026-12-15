package api

import com.google.gson.GsonBuilder
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import concurrency.CommandHistoryManager
import concurrency.FlightQueueManager
import concurrency.TelemetryService
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class RestApiServer(
    private val queueManager: FlightQueueManager,
    private val historyManager: CommandHistoryManager,
    private val telemetryService: TelemetryService,
    private val port: Int = 8082
) {

    // Converteix els objectes Kotlin a JSON
    // Inclou també les propietats amb valor null
    private val gson = GsonBuilder()
        .serializeNulls()
        .create()

    // Referència al servidor HTTP
    private var server: HttpServer? = null

    // Gestor dels fils que atenen les peticions HTTP
    private var executor: ExecutorService? = null

    // Inicia el servidor REST
    @Synchronized
    fun start() {

        // Evita iniciar diversos servidors
        if (server != null) {
            return
        }

        // Crea el servidor HTTP al port indicat
        val httpServer = HttpServer.create(
            InetSocketAddress("127.0.0.1", port),
            0
        )

        // Permet atendre diverses peticions simultànies
        val threadPool = Executors.newFixedThreadPool(4)

        try {

            httpServer.executor = threadPool

            // Endpoint per consultar la cua de vol
            httpServer.createContext("/api/v1/queue") { exchange ->

                handleGet(exchange, "/api/v1/queue") {

                    val state = runBlocking {
                        queueManager.getQueueState()
                    }

                    sendJson(exchange, 200, state)
                }
            }

            // Endpoint per consultar l'historial
            httpServer.createContext("/api/v1/history") { exchange ->

                handleGet(exchange, "/api/v1/history") {

                    val history = runBlocking {
                        historyManager.getHistory()
                    }

                    sendJson(exchange, 200, history)
                }
            }

            // Endpoint per consultar l'última telemetria
            httpServer.createContext("/api/v1/telemetry") { exchange ->

                handleGet(exchange, "/api/v1/telemetry") {

                    val telemetry =
                        telemetryService.getLatestTelemetry()

                    if (telemetry == null) {

                        sendJson(
                            exchange,
                            503,
                            mapOf(
                                "error" to "Telemetria no disponible"
                            )
                        )

                    } else {

                        sendJson(exchange, 200, telemetry)
                    }
                }
            }

            // Gestiona les rutes inexistents
            httpServer.createContext("/") { exchange ->

                try {

                    sendJson(
                        exchange,
                        404,
                        mapOf("error" to "Ruta no trobada")
                    )

                } finally {

                    exchange.close()
                }
            }

            // Inicia el servidor
            httpServer.start()

            server = httpServer
            executor = threadPool

            println(
                "API REST iniciada a http://localhost:$port"
            )

        } catch (e: Exception) {

            // Allibera els recursos si falla l'arrencada
            httpServer.stop(0)
            threadPool.shutdownNow()

            throw e
        }
    }

    // Gestiona les peticions GET dels endpoints
    private fun handleGet(
        exchange: HttpExchange,
        expectedPath: String,
        action: () -> Unit
    ) {

        try {

            // Comprova que la ruta sigui exactament la correcta
            if (exchange.requestURI.path != expectedPath) {

                sendJson(
                    exchange,
                    404,
                    mapOf("error" to "Ruta no trobada")
                )

                return
            }

            // Només permet el mètode GET
            if (exchange.requestMethod != "GET") {

                exchange.responseHeaders.set("Allow", "GET")

                sendJson(
                    exchange,
                    405,
                    mapOf("error" to "Metode no permes")
                )

                return
            }

            // Executa la funcionalitat de l'endpoint
            action()

        } catch (e: Exception) {

            println(
                "Error processant peticio HTTP: ${e.message}"
            )

            // Només envia un error si encara no hi ha resposta
            if (exchange.responseCode == -1) {

                sendJson(
                    exchange,
                    500,
                    mapOf("error" to "Error intern del servidor")
                )
            }

        } finally {

            // Tanca sempre l'intercanvi HTTP
            exchange.close()
        }
    }

    // Envia una resposta HTTP en format JSON
    private fun sendJson(
        exchange: HttpExchange,
        statusCode: Int,
        data: Any
    ) {

        // Converteix les dades a JSON
        val json = gson.toJson(data)

        // Converteix el text a bytes UTF-8
        val bytes = json.toByteArray(Charsets.UTF_8)

        // Indica el format de la resposta
        exchange.responseHeaders.set(
            "Content-Type",
            "application/json; charset=UTF-8"
        )

        // Evita emmagatzemar dades de vol a la memòria cau HTTP
        exchange.responseHeaders.set(
            "Cache-Control",
            "no-store"
        )

        // Envia el codi HTTP i la longitud de la resposta
        exchange.sendResponseHeaders(
            statusCode,
            bytes.size.toLong()
        )

        // Escriu el contingut JSON
        exchange.responseBody.use { output ->

            output.write(bytes)
        }
    }

    // Atura el servidor HTTP
    @Synchronized
    fun stop() {

        val httpServer = server ?: return

        // Atura el servidor
        httpServer.stop(0)

        // Atura els fils de les peticions HTTP
        executor?.shutdownNow()

        server = null
        executor = null

        println("API REST aturada")
    }
}