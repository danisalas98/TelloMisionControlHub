package client

import com.google.gson.JsonObject
import java.util.Scanner

class ClientMenu(
    private val client: TcpClient
) {

    private val scanner = Scanner(System.`in`)

    // Token que recibimos cuando conseguimos el turno
    private var token: String? = null

    // Inicia el menú principal
    fun start() {

        try {
            println("\n===== Tello Mission Control Hub =====")

            // Primero solicitamos las credenciales
            if (!authenticate()) {
                println("No se ha podido iniciar sesión")
                return
            }

            var option: String

            do {
                println("\n========== MENÚ CLIENTE ==========")
                println("1. Solicitar turno")
                println("2. Enviar comando")
                println("3. Consultar estado")
                println("4. Liberar turno")
                println("5. Desconectar")
                print("Selecciona una opción: ")

                option = scanner.nextLine()

                when (option) {

                    "1" -> requestTurn()

                    "2" -> sendCommand()

                    "3" -> getStatus()

                    "4" -> releaseTurn()

                    "5" -> disconnect()

                    else -> println("Opción no válida")
                }

            } while (option != "5" && client.isConnected())

        } finally {
            client.close()
        }
    }

    // Envía las credenciales al Broker
    private fun authenticate(): Boolean {

        print("Usuario: ")
        val username = scanner.nextLine()

        print("Contraseña: ")
        val password = scanner.nextLine()

        val message = JsonObject()

        message.addProperty("type", "AUTH")
        message.addProperty("username", username)
        message.addProperty("password", password)

        client.send(message)

        val response = waitForResponse(
            setOf("AUTH_RESPONSE", "ERROR")
        )

        if (response == null) {
            return false
        }

        val success = response
            .get("success")
            ?.asBoolean ?: false

        println(response.get("message")?.asString ?: "Sin respuesta")

        // Activa los PING automáticos para que el Broker no nos desconecte
        if (success) client.markAuthenticated()

        return success
    }

    // Solicita un turno de vuelo
    private fun requestTurn() {

        val message = JsonObject()
        message.addProperty("type", "REQUEST_TURN")

        client.send(message)

        val response = waitForResponse(
            setOf("TURN_GRANTED", "QUEUE_UPDATE", "ERROR")
        )

        if (response == null) return

        when (response.get("type").asString) {

            "TURN_GRANTED" -> {
                token = response.get("token").asString
                println("¡Turno concedido!")
                println("Token recibido correctamente")
            }

            "QUEUE_UPDATE" -> {
                val position = response.get("position").asInt
                println("Posición en la cola: $position")
            }

            "ERROR" -> showError(response)
        }
    }

    // Envía una orden al dron
    private fun sendCommand() {

        val currentToken = token

        if (currentToken == null) {
            println("No tienes un turno activo")
            return
        }

        println("\nComandos disponibles:")
        println("takeoff")
        println("land")
        println("up")
        println("down")
        println("left")
        println("right")
        println("forward")
        println("back")
        println("stop")

        print("Introduce el comando: ")
        val command = scanner.nextLine()

        val message = JsonObject()

        message.addProperty("type", "COMMAND")
        message.addProperty("token", currentToken)
        message.addProperty("command", command)

        client.send(message)

        val response = waitForResponse(
            setOf("COMMAND_RESPONSE", "ERROR")
        )

        if (response != null) {
            println(response)
            showError(response)
        }
    }

    // Consulta el estado de la sesión
    private fun getStatus() {

        val message = JsonObject()
        message.addProperty("type", "GET_STATUS")

        client.send(message)

        val response = waitForResponse(
            setOf("STATUS_RESPONSE", "ERROR")
        )

        if (response != null) {
            println("Estado recibido: $response")
        }
    }

    // Libera el turno de vuelo
    private fun releaseTurn() {

        val currentToken = token

        if (currentToken == null) {
            println("No tienes ningún turno que liberar")
            return
        }

        val message = JsonObject()

        message.addProperty("type", "RELEASE_TURN")
        message.addProperty("token", currentToken)

        client.send(message)

        val response = waitForResponse(
            setOf("TURN_RELEASED", "ERROR")
        )

        if (response != null) {

            println("Respuesta: $response")

            if (response.get("success")?.asBoolean == true) {
                token = null
                println("Turno liberado correctamente")
            } else {
                showError(response)
            }
        }
    }

    // Espera una respuesta concreta sin perder notificaciones
    private fun waitForResponse(
        expectedTypes: Set<String>
    ): JsonObject? {

        while (client.isConnected()) {

            val response = client.receive(15000) ?: return null

            val type = response.get("type")?.asString ?: ""

            if (type in expectedTypes) {
                return response
            }

            when (type) {

                "PONG" -> println("Heartbeat recibido")

                "TOKEN_REVOKED" -> {
                    token = null
                    println("¡Tu turno ha sido revocado!")
                    println(response)
                }

                "QUEUE_UPDATE" -> {
                    println("Actualización de cola: $response")
                }

                "TELEMETRY" -> {
                    println("Telemetría: $response")
                }

                "ERROR" -> {
                    showError(response)
                }

                "CLIENT_ERROR" -> {
                    println("Error de conexión: $response")
                    return null
                }

                else -> println("Notificación recibida: $response")
            }
        }

        return null
    }

    private fun showError(response: JsonObject) {

        if (response.get("type")?.asString == "ERROR") {
            println(
                "Error: ${response.get("code")?.asString} - " +
                        "${response.get("message")?.asString}"
            )
        }
    }

    // Desconexión voluntaria
    private fun disconnect() {

        val message = JsonObject()
        message.addProperty("type", "DISCONNECT")

        client.send(message)

        val response = client.receive(3000)

        println("Respuesta de desconexión: $response")

        token = null
    }
}