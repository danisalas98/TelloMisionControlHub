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

    // Adreça IP del dispositiu
    private val address = InetAddress.getByName(host)

    // Socket UDP per enviar comandes i rebre respostes
    private val socket = DatagramSocket()

    init {

        // Limita la comunicació a l'adreça i port del dron
        socket.connect(address, port)

        // Estableix el temps màxim d'espera d'una resposta
        socket.soTimeout = timeoutMs
    }

    // Envia un paquet UDP sense esperar la resposta
    internal fun sendPacket(command: String): String? {

        // Comprova que el socket estigui disponible
        if (socket.isClosed) {
            return "connection_error"
        }

        return try {

            // Converteix la comanda en un array de bytes
            val data = command.toByteArray(Charsets.UTF_8)

            // Crea el paquet UDP
            val packet = DatagramPacket(
                data,
                data.size,
                address,
                port
            )

            // Envia el paquet al dispositiu
            socket.send(packet)

            // Null indica que no hi ha hagut cap error d'enviament
            null

        } catch (e: PortUnreachableException) {

            socket.close()
            "unreachable"

        } catch (e: IOException) {

            socket.close()
            "connection_error"
        }
    }

    // Espera i retorna la resposta del dispositiu
    internal fun receiveResponse(): String {

        // Comprova que el socket estigui disponible
        if (socket.isClosed) {
            return "connection_error"
        }

        return try {

            // Reserva espai per emmagatzemar la resposta
            val buffer = ByteArray(1024)

            // Crea el paquet que rebrà les dades
            val packet = DatagramPacket(
                buffer,
                buffer.size
            )

            // Espera la resposta UDP
            socket.receive(packet)

            // Converteix les dades rebudes en text
            String(
                packet.data,
                packet.offset,
                packet.length,
                Charsets.UTF_8
            ).trim()

        } catch (e: SocketTimeoutException) {

            // Tanca el socket per evitar respostes antigues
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

    // Envia una comanda i espera la resposta
    // Manté la compatibilitat amb el codi anterior
    @Synchronized
    fun sendCommand(command: String): String {

        // Intenta enviar el paquet
        val error = sendPacket(command)

        // Si hi ha hagut un error, el retorna directament
        if (error != null) {
            return error
        }

        // Si l'enviament ha funcionat, espera la resposta
        return receiveResponse()
    }

    // Tanca el socket UDP
    fun close() {
        socket.close()
    }
}