package server

import com.google.gson.JsonObject
import security.TlsConfig
import java.io.Closeable
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

// Client senzill per fer proves del servidor
private class TestClient(
    context: SSLContext
) : Closeable {

    // Connexió segura amb el Broker
    private val socket = context.socketFactory
        .createSocket("localhost", 9000) as SSLSocket

    private val protocol: JsonProtocol
    private val output: java.io.OutputStream

    init {

        // Temps màxim d'espera d'una resposta
        socket.soTimeout = 10_000

        // Comprova la identitat del servidor
        val parameters = socket.sslParameters
        parameters.endpointIdentificationAlgorithm = "HTTPS"
        socket.sslParameters = parameters

        // Estableix la connexió TLS
        socket.startHandshake()

        output = socket.getOutputStream().buffered()

        protocol = JsonProtocol(
            socket.getInputStream().buffered(),
            output
        )
    }

    // Envia un missatge JSON al servidor
    fun send(
        type: String,
        vararg fields: Pair<String, Any>
    ) {

        val message = protocol.createMessage(
            type,
            *fields
        )

        protocol.writeMessage(message)
    }

    // Envia text directament per provar missatges incorrectes
    fun sendRaw(text: String) {

        output.write(
            (text + "\n").toByteArray(Charsets.UTF_8)
        )

        output.flush()
    }

    // Espera un missatge del tipus indicat
    fun receive(
        type: String,
        condition: (JsonObject) -> Boolean = { true }
    ): JsonObject {

        val start = System.nanoTime()

        while (System.nanoTime() - start < 12_000_000_000L) {

            val message = protocol.readMessage()
                ?: error("El servidor ha tancat la connexió")

            // Ignora la telemetria i altres notificacions
            // que no corresponen a la prova actual
            if (
                message.get("type").asString == type &&
                condition(message)
            ) {
                return message
            }
        }

        error("No s'ha rebut el missatge $type")
    }

    // Comprova que el servidor retorni l'error esperat
    fun checkError(code: String) {

        val response = receive("ERROR")

        check(response.get("code").asString == code)
    }

    // Manté activa la connexió
    fun ping() {

        send("PING")
        receive("PONG")
    }

    // Tanca el socket
    override fun close() {

        socket.close()
    }
}

fun main() {

    // Obté les contrasenyes de les variables d'entorn
    val trustPassword =
        System.getenv("CLIENT_TRUSTSTORE_PASSWORD")
            ?: error("Falta la contrasenya del truststore")

    val annaPassword =
        System.getenv("TEST_ANNA_PASSWORD")
            ?: error("Falta la contrasenya de prova d'Anna")

    val bielPassword =
        System.getenv("TEST_BIEL_PASSWORD")
            ?: error("Falta la contrasenya de prova de Biel")

    // Configura el context TLS del client
    val context = TlsConfig.createClientContext(
        "certs/client-truststore.p12",
        trustPassword.toCharArray()
    )

    // Connecta el primer client
    TestClient(context).use { anna ->

        println("PROVA 1: Connexió TLS")
        println("PROVA 1 SUPERADA")


        // PROVA 2: Operacions sense autenticació

        println("\nPROVA 2: Client no autenticat")

        anna.send("REQUEST_TURN")
        anna.checkError("NOT_AUTHENTICATED")

        println("PROVA 2 SUPERADA")


        // PROVA 3: Autenticació incorrecta

        println("\nPROVA 3: Credencials incorrectes")

        anna.send(
            "AUTH",
            "username" to "Anna",
            "password" to "Incorrecta"
        )

        val incorrectAuth = anna.receive("AUTH_RESPONSE")

        check(!incorrectAuth.get("success").asBoolean)

        println("PROVA 3 SUPERADA")


        // PROVA 4: Autenticació correcta

        println("\nPROVA 4: Autenticació correcta")

        anna.send(
            "AUTH",
            "username" to "Anna",
            "password" to annaPassword
        )

        val correctAuth = anna.receive("AUTH_RESPONSE")

        check(correctAuth.get("success").asBoolean)

        println("PROVA 4 SUPERADA")


        // Connecta el segon client
        TestClient(context).use { biel ->

            // PROVA 5: Dos clients simultanis

            println("\nPROVA 5: Dos clients simultanis")

            biel.send(
                "AUTH",
                "username" to "Biel",
                "password" to bielPassword
            )

            val response = biel.receive("AUTH_RESPONSE")

            check(response.get("success").asBoolean)

            println("PROVA 5 SUPERADA")


            // PROVA 6: Telemetria compartida

            println("\nPROVA 6: Recepció de telemetria")

            val telemetryA = anna.receive("TELEMETRY")
            val telemetryB = biel.receive("TELEMETRY")

            check(telemetryA.has("data"))
            check(telemetryB.has("data"))

            println("Anna i Biel reben telemetria")
            println("PROVA 6 SUPERADA")

            anna.ping()
            biel.ping()


            // PROVA 7: Concessió del torn

            println("\nPROVA 7: Sol·licitud de torn")

            anna.send("REQUEST_TURN")

            val granted = anna.receive("TURN_GRANTED")

            val tokenAnna = granted.get("token").asString

            // Comprova que el token sigui un UUID
            check(
                UUID.fromString(tokenAnna).toString() ==
                        tokenAnna
            )

            check(granted.get("expiresIn").asInt == 60)

            println("Anna ha obtingut el torn")
            println("PROVA 7 SUPERADA")


            // PROVA 8: Cua FIFO

            println("\nPROVA 8: Cua FIFO")

            biel.send("REQUEST_TURN")

            biel.receive("QUEUE_UPDATE") {
                it.get("position").asInt == 1
            }

            // Comprova que no pugui entrar dues vegades
            biel.send("REQUEST_TURN")
            biel.checkError("ALREADY_QUEUED")

            println("Biel es troba a la primera posició")
            println("PROVA 8 SUPERADA")


            // PROVA 9: Tokens incorrectes

            println("\nPROVA 9: Validació dels tokens")

            // Biel intenta utilitzar el token d'Anna
            biel.send(
                "COMMAND",
                "token" to tokenAnna,
                "command" to "takeoff"
            )

            biel.checkError("INVALID_TOKEN")

            // Anna intenta utilitzar un token inventat
            anna.send(
                "COMMAND",
                "token" to UUID.randomUUID().toString(),
                "command" to "takeoff"
            )

            anna.checkError("INVALID_TOKEN")

            // Anna intenta utilitzar un token malformat
            anna.send(
                "COMMAND",
                "token" to "token-incorrecte",
                "command" to "takeoff"
            )

            anna.checkError("INVALID_TOKEN")

            println("PROVA 9 SUPERADA")


            // PROVA 10: Comanda incorrecta

            println("\nPROVA 10: Comanda no permesa")

            anna.send(
                "COMMAND",
                "token" to tokenAnna,
                "command" to "ordre_incorrecta"
            )

            anna.checkError("INVALID_COMMAND")

            println("PROVA 10 SUPERADA")

            anna.ping()
            biel.ping()


            // PROVA 11: Enlairament del simulador

            println("\nPROVA 11: Enlairament")

            anna.send(
                "COMMAND",
                "token" to tokenAnna,
                "command" to "takeoff"
            )

            val takeoff = anna.receive("COMMAND_RESPONSE")

            check(takeoff.get("success").asBoolean)

            check(
                takeoff.get("message").asString == "ok"
            )

            // Espera que la telemetria indiqui que està volant
            anna.receive("TELEMETRY") {

                it.getAsJsonObject("data")
                    .get("altura").asInt > 0
            }

            println("Simulador enlairat correctament")
            println("PROVA 11 SUPERADA")

            anna.ping()
            biel.ping()


            // PROVA 12: Alliberament i aterratge

            println("\nPROVA 12: Alliberament del torn")

            anna.send(
                "RELEASE_TURN",
                "token" to tokenAnna
            )

            val released = anna.receive("TURN_RELEASED")

            check(released.get("success").asBoolean)

            // Comprova que el token anterior sigui invàlid
            anna.send(
                "COMMAND",
                "token" to tokenAnna,
                "command" to "takeoff"
            )

            anna.checkError("INVALID_TOKEN")

            println("Token d'Anna invalidat")
            println("PROVA 12 SUPERADA")


            // PROVA 13: Concessió del torn següent

            println("\nPROVA 13: Nou pilot")

            val newTurn = biel.receive("TURN_GRANTED")

            val tokenBiel = newTurn.get("token").asString

            check(tokenAnna != tokenBiel)

            // Comprova l'altura del simulador
            biel.send(
                "COMMAND",
                "token" to tokenBiel,
                "command" to "height?"
            )

            val height = biel.receive("COMMAND_RESPONSE")

            check(height.get("success").asBoolean)
            check(height.get("message").asString == "0cm")

            println("Biel ha obtingut el torn")
            println("Altura del simulador: 0 cm")
            println("PROVA 13 SUPERADA")


            // PROVA 14: Heartbeats i estat

            println("\nPROVA 14: Heartbeats i estat")

            anna.ping()
            biel.ping()

            biel.send("GET_STATUS")

            val status = biel.receive("STATUS_RESPONSE")

            check(status.get("authenticated").asBoolean)
            check(status.get("hasTurn").asBoolean)
            check(status.get("queuePosition").asInt == 0)

            println("PING i PONG correctes")
            println("PROVA 14 SUPERADA")


            // PROVA 15: JSON incorrecte

            println("\nPROVA 15: JSON incorrecte")

            anna.sendRaw("aixo no es un JSON")

            anna.checkError("INVALID_MESSAGE")

            // Comprova que la connexió continuï activa
            anna.ping()

            println("PROVA 15 SUPERADA")


            // PROVA 16: Desconnexió controlada

            println("\nPROVA 16: Desconnexió")

            anna.send("DISCONNECT")
            anna.receive("BYE")

            biel.send("DISCONNECT")
            biel.receive("BYE")

            println("PROVA 16 SUPERADA")
        }
    }


    // PROVA 17: Límit de mida dels missatges

    println("\nPROVA 17: Missatge massa gran")

    TestClient(context).use { client ->

        // Envia un missatge superior als 8192 bytes
        client.sendRaw("a".repeat(8193))

        client.checkError("MESSAGE_TOO_LARGE")
    }

    println("PROVA 17 SUPERADA")

    println("\nTotes les proves TCP TLS superades")
}