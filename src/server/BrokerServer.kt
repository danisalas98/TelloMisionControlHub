package server

import java.net.InetSocketAddress
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import java.net.SocketException
import broker.BrokerCoordinator

class BrokerServer(
    private val sslContext: SSLContext,
    private val coordinator: BrokerCoordinator,
    private val port: Int = 9000
) {

    @Volatile
    private var serverSocket: SSLServerSocket? = null

    fun start() {

        val socket = sslContext.serverSocketFactory
            .createServerSocket() as SSLServerSocket

        serverSocket = socket
        check(coordinator.isRunning)
        socket.bind(InetSocketAddress(port))

        socket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")

        println("Broker iniciado en puerto $port")

        while (!socket.isClosed) {

            val clientSocket = try {
                socket.accept() as javax.net.ssl.SSLSocket
            } catch (e: SocketException) {

                // Finalitza el bucle si el servidor s'ha tancat
                if (socket.isClosed) {
                    break
                }

                throw e
            }

            println("Nuevo cliente conectado")

            Thread {
                try {
                    clientSocket.use { client ->
                        client.startHandshake()

                        println("Conexión TLS establecida")
                    }
                } catch (e: Exception) {
                    println("Error en conexión de cliente: ${e.message}")
                }
            }.start()
        }
    }

    fun stop() {
        serverSocket?.close()
        println("Broker detenido")
    }
}
