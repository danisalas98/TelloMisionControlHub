package drone

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException
import java.net.InetAddress
import model.Telemetria

class TelemetryReceiver(
    private val port: Int = 8890,
    private val host: String = "192.168.10.1"
) {
    private val address = InetAddress.getByName(host)
    private val socket = DatagramSocket(port) //Crea un socket UDP al port de telemetria

    init {
        socket.soTimeout = 5000
    }

    fun receiveTelemetry(): Telemetria? {
        val buffer = ByteArray(1024)
        val packet = DatagramPacket(buffer, buffer.size)

        return try {
            socket.receive(packet)

            // Comprova que la telemetria provingui del dron
            if (packet.address != address) {
                return null
            }

            // Converteix el paquet rebut en text
            val data = String(
                packet.data,
                packet.offset,
                packet.length,
                Charsets.UTF_8
            ).trim()

            // Interpreta les dades i retorna un objecte Telemetria
            TelemetryParser.parse(data)

        } catch (e: SocketTimeoutException) {
            null
        }
    }

    // Tanca el socket i allibera els recursos
    fun close() {
        socket.close()
    }
}