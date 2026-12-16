package server

import broker.BrokerCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import security.PasswordData
import java.net.InetSocketAddress
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Servidor TCP/TLS. Cada connexió es delega a ClientHandler,
 * que gestiona autenticació, protocol, notificacions i telemetria.
 */
class BrokerServer(
    private val sslContext: SSLContext,
    private val coordinator: BrokerCoordinator,
    private val port: Int = 9000,
    private val users: Map<String, PasswordData>
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = ConcurrentHashMap.newKeySet<SSLSocket>()
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var serverSocket: SSLServerSocket? = null

    fun start() {
        check(coordinator.isRunning) {
            "El coordinador ha d'estar iniciat abans del servidor TCP"
        }
        check(!stopped.get()) { "El servidor ja està aturat" }

        val listener = sslContext.serverSocketFactory
            .createServerSocket() as SSLServerSocket

        listener.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
        listener.bind(InetSocketAddress(port))
        serverSocket = listener

        println("Broker TCP/TLS iniciat al port $port")

        try {
            while (!listener.isClosed) {
                val client = try {
                    listener.accept() as SSLSocket
                } catch (e: SocketException) {
                    if (listener.isClosed) break
                    throw e
                }

                if (stopped.get() || clients.size >= 64) {
                    runCatching { client.close() }
                    continue
                }

                client.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                clients.add(client)

                scope.launch {
                    try {
                        ClientHandler(client, coordinator, users).handle()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        println("Connexió TCP finalitzada amb error")
                    } finally {
                        clients.remove(client)
                        runCatching { client.close() }
                    }
                }
            }
        } finally {
            stop()
        }
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return

        runCatching { serverSocket?.close() }
        clients.toList().forEach { client ->
            runCatching { client.close() }
        }
        clients.clear()
        scope.cancel()
        println("Broker TCP/TLS aturat")
    }
}
