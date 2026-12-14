package drone

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.PortUnreachableException
import java.net.SocketTimeoutException

class DroneConnection(
    private val host: String = "192.168.10.1",
    private val port: Int = 8889,
    private val timeoutMs: Int = 5000
) {
    // Converteix l'adreça de text en un objecte InetAddress
    private val address = InetAddress.getByName(host)

    // Crea un socket UDP amb un port local automàtic
    private val socket = DatagramSocket()

    init {
        // Limita la comunicació a l'adreça i port del dron
        socket.connect(address, port)

        // Estableix el temps màxim d'espera d'una resposta
        socket.soTimeout = timeoutMs
    }

    // Evita executar diverses comandes simultàniament
    @Synchronized
    fun sendCommand(command: String): String {

        if (socket.isClosed) {
            return "connection_error"
        }

        return try {
            // Converteix la comanda en bytes
            val data = command.toByteArray(Charsets.UTF_8)

            // Crea i envia el paquet UDP
            val sendPacket = DatagramPacket(
                data,
                data.size,
                address,
                port
            )

            socket.send(sendPacket)

            // Prepara un buffer per rebre la resposta
            val buffer = ByteArray(1024)
            val receivePacket = DatagramPacket(buffer, buffer.size)

            socket.receive(receivePacket)

            // Converteix la resposta en text
            String(
                receivePacket.data,
                receivePacket.offset,
                receivePacket.length,
                Charsets.UTF_8
            ).trim()

        } catch (e: SocketTimeoutException) {
            socket.close()
            "timeout"

        } catch (e: PortUnreachableException) {
            socket.close()
            "unreachable"

        } catch (e: IOException) {
            socket.close()
            "connection_error"
        }
    }

    // Tanca el socket i allibera els recursos
    fun close() {
        socket.close()
    }
}