package detection

import drone.DroneConnection

class DroneDetector {

    companion object {
        private const val TELLO_IP = "192.168.10.1"
        private const val TIMEOUT_MS = 2000
    }

    // Comprova si el dron respon a una comanda UDP
    fun isTelloAvailable(): Boolean {

        return try {
            val drone = DroneConnection(
                host = TELLO_IP,
                timeoutMs = TIMEOUT_MS
            )

            try {
                // Intenta activar el mode SDK del dron
                val response = drone.sendCommand("command")

                // Comprova si el dron ha respost correctament
                response == "ok"

            } finally {
                // Tanca el socket després de la comprovació
                drone.close()
            }

        } catch (e: Exception) {
            println("Error detectant el Tello: ${e.message}")
            false
        }
    }
}
