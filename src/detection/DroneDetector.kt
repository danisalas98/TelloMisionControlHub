
package detection

import java.net.InetAddress

class DroneDetector {

    companion object {
        private const val TELLO_IP = "192.168.10.1"
        private const val TIMEOUT_MS = 2000
    }

    /**
     * Comprueba si el dron Tello parece estar disponible
     * en la red.
     */
    fun isTelloAvailable(): Boolean {

        return try {

            val address = InetAddress.getByName(TELLO_IP)

            address.isReachable(TIMEOUT_MS)

        } catch (e: Exception) {

            println("Error detectando el Tello: ${e.message}")

            false
        }
    }
}
