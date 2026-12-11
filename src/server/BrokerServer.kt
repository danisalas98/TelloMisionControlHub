
package server

import java.net.InetSocketAddress
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket

class BrokerServer(
    private val sslContext: SSLContext,
    private val port: Int = 9000
) {

    private var serverSocket: SSLServerSocket? = null

    fun start() {

        val socket = sslContext.serverSocketFactory
            .createServerSocket() as SSLServerSocket

        socket.bind(InetSocketAddress(port))

        socket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")

        serverSocket = socket

        println("Broker iniciado en puerto $port")

        while (!socket.isClosed) {

            val clientSocket = socket.accept() as javax.net.ssl.SSLSocket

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
