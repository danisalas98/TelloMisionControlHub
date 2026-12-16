package client

import com.google.gson.JsonObject
import java.util.Scanner

class ClientMenu(
    private val client: TcpClient
) {

    private val scanner = Scanner(System.`in`)
    private var token: String? = null

    fun start() {
        try {
            println("\n===== Tello Mission Control Hub =====")

            if (!authenticate()) {
                println("No s'ha pogut iniciar sessió")
                return
            }

            var option: String
            do {
                processPendingNotifications()

                println("\n========== MENÚ CLIENT ==========")
                println("1. Sol·licitar torn")
                println("2. Enviar comanda")
                println("3. Consultar estat")
                println("4. Alliberar torn")
                println("5. Desconnectar")
                print("Selecciona una opció: ")

                option = scanner.nextLine().trim()
                when (option) {
                    "1" -> requestTurn()
                    "2" -> sendCommand()
                    "3" -> getStatus()
                    "4" -> releaseTurn()
                    "5" -> disconnect()
                    else -> println("Opció no vàlida")
                }
            } while (option != "5" && client.isConnected())
        } finally {
            client.close()
        }
    }

    private fun authenticate(): Boolean {
        print("Usuari: ")
        val username = scanner.nextLine().trim()
        print("Contrasenya: ")
        val password = scanner.nextLine()

        val message = JsonObject().apply {
            addProperty("type", "AUTH")
            addProperty("username", username)
            addProperty("password", password)
        }
        client.send(message)

        val response = waitForResponse(setOf("AUTH_RESPONSE", "ERROR")) ?: return false
        val success = response.get("success")?.asBoolean ?: false
        println(response.get("message")?.asString ?: "Sense resposta")

        if (success) {
            client.markAuthenticated()
        }

        return success
    }

    private fun requestTurn() {
        client.send(JsonObject().apply { addProperty("type", "REQUEST_TURN") })
        val response = waitForResponse(setOf("TURN_GRANTED", "QUEUE_UPDATE", "ERROR"))
        if (response != null && response.get("type")?.asString != "TURN_GRANTED") {
            processNotification(response)
        }
    }

    private fun sendCommand() {
        processPendingNotifications()
        val currentToken = token
        if (currentToken == null) {
            println("Encara no tens un torn actiu. Sol·licita'l o espera que et sigui concedit.")
            return
        }

        println("Comandes: takeoff, land, stop, battery?, height?, up 20..500, down 20..500,")
        println("          left 20..500, right 20..500, forward 20..500, back 20..500")
        print("Introdueix la comanda: ")
        val command = scanner.nextLine().trim()

        client.send(JsonObject().apply {
            addProperty("type", "COMMAND")
            addProperty("token", currentToken)
            addProperty("command", command)
        })

        val response = waitForResponse(setOf("COMMAND_RESPONSE", "ERROR"))
        if (response != null) {
            if (response.get("type")?.asString == "COMMAND_RESPONSE") {
                println("Resultat: ${response.get("message")?.asString}")
                if (response.get("success")?.asBoolean == false) showError(response)
            } else {
                showError(response)
            }
        }
    }

    private fun getStatus() {
        client.send(JsonObject().apply { addProperty("type", "GET_STATUS") })
        val response = waitForResponse(setOf("STATUS_RESPONSE", "ERROR"))
        if (response != null) println("Estat: $response")
    }

    private fun releaseTurn() {
        val currentToken = token
        if (currentToken == null) {
            println("No tens cap torn per alliberar")
            return
        }

        client.send(JsonObject().apply {
            addProperty("type", "RELEASE_TURN")
            addProperty("token", currentToken)
        })

        val response = waitForResponse(setOf("TURN_RELEASED", "ERROR"))
        if (response != null) {
            if (response.get("type")?.asString == "TURN_RELEASED" &&
                response.get("success")?.asBoolean == true
            ) {
                token = null
                println("Torn alliberat. El dron completarà l'aterratge abans del següent torn.")
            } else {
                showError(response)
            }
        }
    }

    /** Espera una resposta sense perdre les notificacions asíncrones. */
    private fun waitForResponse(
        expectedTypes: Set<String>,
        timeoutMs: Long = 15000
    ): JsonObject? {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000

        while (client.isConnected()) {
            val remainingMs = (deadline - System.nanoTime()) / 1_000_000
            if (remainingMs <= 0) return null

            val response = client.receive(minOf(remainingMs, 1000)) ?: continue
            val type = response.get("type")?.asString ?: ""

            if (type == "TURN_GRANTED") {
                processNotification(response)
                if (type in expectedTypes) return response
                continue
            }

            if (type in expectedTypes) return response
            processNotification(response)
        }
        return null
    }

    /** Processa notificacions que poden arribar mentre el menú espera l'usuari. */
    private fun processPendingNotifications() {
        while (true) {
            val message = client.receive(0) ?: return
            processNotification(message)
        }
    }

    private fun processNotification(response: JsonObject) {
        when (response.get("type")?.asString) {
            "TURN_GRANTED" -> {
                token = response.get("token")?.asString
                println("Torn concedit. Token rebut correctament.")
            }
            "TOKEN_REVOKED" -> {
                token = null
                println("El torn ha estat revocat: ${response.get("reason")?.asString}")
            }
            "QUEUE_UPDATE" -> {
                val position = response.get("position")?.asInt
                if (position != null) println("Posició a la cua: $position")
            }
            "TELEMETRY" -> {
                // La telemetria es rep en segon pla; no omplim la consola contínuament.
            }
            "PONG" -> Unit
            "ERROR" -> showError(response)
            "CLIENT_ERROR" -> println("Error de connexió: ${response.get("message")?.asString}")
            "TURN_RELEASED" -> {
                if (response.get("success")?.asBoolean == true) token = null
            }
            "BYE" -> println("Servidor ha confirmat la desconnexió")
            else -> println("Notificació: $response")
        }
    }

    private fun showError(response: JsonObject) {
        if (response.get("type")?.asString == "ERROR") {
            println(
                "Error ${response.get("code")?.asString}: " +
                    (response.get("message")?.asString ?: "Error desconegut")
            )
        }
    }

    private fun disconnect() {
        if (!client.isConnected()) return
        client.send(JsonObject().apply { addProperty("type", "DISCONNECT") })
        val response = client.receive(3000)
        println("Resposta de desconnexió: $response")
        token = null
    }
}