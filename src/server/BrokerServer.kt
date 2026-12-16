package server

import broker.BrokerCoordinator
import kotlinx.coroutines.*
import security.UserStore
import java.net.InetSocketAddress
import java.net.SocketException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

class BrokerServer(
    private val sslContext: SSLContext,
    private val coordinator: BrokerCoordinator,
    private val port: Int = 9000,
    private val userStore: UserStore = UserStore()
) {

    // Àmbit de corrutines del servidor
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO
    )

    // Socket principal del servidor
    @Volatile
    private var serverSocket: SSLServerSocket? = null

    // Guarda els sockets dels clients connectats
    private val clients = mutableSetOf<SSLSocket>()

    // Objecte utilitzat per sincronitzar l'accés als sockets
    private val lock = Any()

    // Indica si el servidor s'ha aturat
    private var stopped = false

    // Inicia el servidor TCP TLS
    fun start() {

        check(coordinator.isRunning) {
            "El coordinador no està iniciat"
        }

        val socket = sslContext.serverSocketFactory
            .createServerSocket() as SSLServerSocket

        try {

            synchronized(lock) {

                check(!stopped)
                check(serverSocket == null)

                serverSocket = socket

                // Configura les versions de TLS permeses
                socket.enabledProtocols = arrayOf(
                    "TLSv1.3",
                    "TLSv1.2"
                )

                // Obre el port del servidor
                socket.bind(
                    InetSocketAddress(port)
                )
            }

            println(
                "Broker TCP TLS iniciat al port $port"
            )

            // Accepta connexions fins que s'atura el servidor
            while (!socket.isClosed) {

                val clientSocket = try {

                    socket.accept() as SSLSocket

                } catch (e: SocketException) {

                    if (socket.isClosed) {
                        break
                    }

                    throw e
                }

                // Registra el socket del client
                val accepted = synchronized(lock) {

                    if (stopped || clients.size >= 64) {

                        false

                    } else {

                        clients.add(clientSocket)

                        true
                    }
                }

                if (!accepted) {

                    clientSocket.close()
                    continue
                }

                println("Nou client connectat")

                // Cada client té la seva pròpia corrutina
                scope.launch {

                    try {

                        val handler = ClientHandler(
                            clientSocket,
                            coordinator,
                            userStore
                        )

                        handler.handle()

                    } catch (e: CancellationException) {

                        throw e

                    } catch (e: Exception) {

                        println(
                            "Error gestionant un client"
                        )

                    } finally {

                        // Tanca el socket del client
                        runCatching {
                            clientSocket.close()
                        }

                        // Elimina el client de la llista
                        synchronized(lock) {

                            clients.remove(clientSocket)
                        }

                        println("Client desconnectat")
                    }
                }
            }

        } finally {

            stop()
        }
    }

    // Atura el servidor i les connexions dels clients
    fun stop() {

        synchronized(lock) {

            // Evita aturar el servidor dues vegades
            if (stopped) {
                return
            }

            stopped = true

            // Tanca el socket principal
            runCatching {
                serverSocket?.close()
            }

            // Tanca totes les connexions actives
            for (client in clients) {

                runCatching {
                    client.close()
                }
            }

            clients.clear()
        }

        // Cancel·la les corrutines del servidor
        scope.cancel()

        println("Broker TCP TLS aturat")
    }
}