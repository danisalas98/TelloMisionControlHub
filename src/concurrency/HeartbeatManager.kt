package concurrency

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.TimeUnit

class HeartbeatManager(
    private val timeoutMs: Long = 15_000L
) {

    // Protegeix les dades compartides entre corrutines
    private val mutex = Mutex()

    // Emmagatzema l'últim heartbeat de cada client
    private val clients = java.util.concurrent.ConcurrentHashMap<UUID, Long>()

    // Converteix el temps màxim d'espera a nanosegons
    private val timeoutNanos =
        TimeUnit.MILLISECONDS.toNanos(timeoutMs)

    init {
        // Comprova que el timeout sigui positiu
        require(timeoutMs > 0) {
            "El timeout ha de ser superior a zero"
        }
    }

    // Registra un client després de l'autenticació
    suspend fun registerClient(
        sessionId: UUID
    ): Unit = mutex.withLock {

        clients.putIfAbsent(
            sessionId,
            System.nanoTime()
        )
    }

    // Actualitza l'últim heartbeat rebut d'un client
    // Consulta sense suspensió per validar el client just abans de l'enviament UDP.
    fun isConnected(sessionId: UUID): Boolean {
        val last = clients[sessionId] ?: return false
        return System.nanoTime() - last < timeoutNanos
    }

    suspend fun heartbeat(
        sessionId: UUID
    ): Boolean = mutex.withLock {

        // Obté l'últim heartbeat del client
        val lastHeartbeat = clients[sessionId]
            ?: return@withLock false

        val now = System.nanoTime()

        // Rebutja el heartbeat si el client ja ha caducat
        if (now - lastHeartbeat >= timeoutNanos) {
            return@withLock false
        }

        // Actualitza el moment de l'últim heartbeat
        clients[sessionId] = now

        true
    }

    // Elimina un client quan es desconnecta
    suspend fun removeClient(
        sessionId: UUID
    ): Unit = mutex.withLock {

        clients.remove(sessionId)
    }

    // Detecta i elimina els clients que han superat el timeout
    suspend fun getExpiredClients(): List<UUID> =
        mutex.withLock {

            val now = System.nanoTime()

            // Busca els clients que fa massa temps
            // que no envien cap heartbeat
            val expiredClients = clients.filter { (_, lastHeartbeat) ->

                now - lastHeartbeat >= timeoutNanos

            }.keys.toList()

            // Elimina els clients caducats del registre
            expiredClients.forEach { sessionId ->
                clients.remove(sessionId)
            }

            // Retorna els identificadors dels clients caducats
            expiredClients
        }

    // Retorna el nombre de clients registrats
    suspend fun getConnectedCount(): Int =
        mutex.withLock {

            clients.size
        }
}