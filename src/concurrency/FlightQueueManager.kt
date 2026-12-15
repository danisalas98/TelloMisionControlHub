package concurrency

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import model.EstatCua
import model.FlightSession
import model.TurnRequestResult
import security.TokenValidator
import java.time.Instant
import java.util.UUID

class FlightQueueManager(
    private val canControl: (UUID) -> Boolean = { true }
) {

    // Protegeix les dades compartides entre les corrutines
    private val mutex = Mutex()

    // Validador dels tokens de vol
    private val tokenValidator = TokenValidator()

    // Cua FIFO de clients que esperen un torn
    // Cada parella conté l'identificador de sessió i el nom d'usuari
    private val queue = ArrayDeque<Pair<UUID, String>>()

    // Sessió de vol del pilot actual
    private var activeSession: FlightSession? = null

    // Indica si el dron està disponible per concedir nous torns
    private var droneAvailable = true

    companion object {
        // Durada màxima d'un torn de vol en segons
        private const val TURN_DURATION_SECONDS = 60L
    }

    // Gestiona la sol·licitud d'un torn de vol
    suspend fun requestTurn(
        sessionId: UUID,
        username: String
    ): TurnRequestResult = mutex.withLock {

        // Comprova si el client ja té el control del dron
        if (activeSession?.sessionId == sessionId ||
            activeSession?.username == username
        ) {
            return@withLock TurnRequestResult.AlreadyPilot
        }

        // Comprova si el client ja està a la cua d'espera
        if (queue.any {
                it.first == sessionId || it.second == username
            }
        ) {
            return@withLock TurnRequestResult.AlreadyQueued
        }

        // Concedeix el torn si no hi ha pilot,
        // la cua està buida i el dron està disponible
        if (activeSession == null &&
            queue.isEmpty() &&
            droneAvailable && canControl(sessionId)
        ) {
            val session = FlightSession(
                sessionId = sessionId,
                username = username,
                token = UUID.randomUUID(),
                expiresAt = Instant.now()
                    .plusSeconds(TURN_DURATION_SECONDS)
            )

            // Guarda la nova sessió de vol activa
            activeSession = session

            return@withLock TurnRequestResult.Granted(session)
        }

        // Afegeix el client al final de la cua FIFO
        queue.addLast(Pair(sessionId, username))

        // Retorna la posició del client a la cua
        TurnRequestResult.Queued(queue.size)
    }

    // Retorna l'estat públic de la cua de torns
    suspend fun getQueueState(): EstatCua = mutex.withLock {

        EstatCua(
            pilotActual = activeSession?.username,

            // Obté únicament els noms dels usuaris en espera
            cua = queue.map { it.second }
        )
    }

    // Comprova internament si un client té un token vàlid
    // Aquesta funció s'ha de cridar amb el Mutex adquirit
    private fun isTokenValid(
        sessionId: UUID,
        token: String
    ): Boolean {

        // Si no hi ha cap sessió activa, el token no és vàlid
        val session = activeSession ?: return false

        // Comprova que el token pertanyi a la sessió del client
        if (session.sessionId != sessionId || !canControl(sessionId)) {
            return false
        }

        // Comprova el token UUID i la seva data de caducitat
        return tokenValidator.isValid(
            token,
            session.token,
            session.expiresAt
        )
    }

    // Permet consultar si un client està autoritzat
    suspend fun validateToken(
        sessionId: UUID,
        token: String
    ): Boolean = mutex.withLock {

        isTokenValid(sessionId, token)
    }

    // Executa una operació si el token continua sent vàlid
    internal suspend fun executeIfAuthorized(
        sessionId: UUID,
        token: String,
        action: (FlightSession) -> Unit
    ): Boolean = mutex.withLock {

        // Comprova que el client continuï autoritzat
        if (!isTokenValid(sessionId, token)) {
            return@withLock false
        }

        // Obté la sessió de vol activa
        val session = activeSession ?: return@withLock false

        // Executa l'operació proporcionant la sessió
        action(session)

        true
    }

    // Allibera voluntàriament el torn del pilot actual
    suspend fun releaseTurn(
        sessionId: UUID,
        token: String
    ): Boolean = mutex.withLock {

        // Rebutja la petició si el client no està autoritzat
        if (!isTokenValid(sessionId, token)) {
            return@withLock false
        }

        // Revoca el torn i invalida el token
        revokeActiveSession()

        true
    }

    // Revoca el torn actual si ha arribat a la data de caducitat
    suspend fun expireTurn(
        now: Instant = Instant.now()
    ): FlightSession? = mutex.withLock {

        // Comprova si existeix una sessió activa
        val session = activeSession ?: return@withLock null

        // Si encara no ha caducat, manté el torn actual
        if (now.isBefore(session.expiresAt)) {
            return@withLock null
        }

        // Revoca el torn caducat i retorna la sessió anterior
        revokeActiveSession()
    }

    // Gestiona la desconnexió d'un client
    suspend fun disconnectClient(
        sessionId: UUID
    ): FlightSession? = mutex.withLock {

        // Elimina el client de la cua si estava esperant
        queue.removeAll { it.first == sessionId }

        // Comprova si existeix un pilot actiu
        val session = activeSession ?: return@withLock null

        // Si el client desconnectat no és el pilot,
        // no cal revocar el torn actual
        if (session.sessionId != sessionId) {
            return@withLock null
        }

        // Revoca el torn del pilot desconnectat
        revokeActiveSession()
    }

    // Revoca internament la sessió de vol activa
    // Aquesta funció s'ha de cridar amb el Mutex adquirit
    private fun revokeActiveSession(): FlightSession? {

        // Guarda la sessió abans d'eliminar-la
        val session = activeSession ?: return null

        // Elimina la sessió activa i invalida el token anterior
        activeSession = null

        // Bloqueja nous torns fins que el dron sigui segur
        droneAvailable = false

        // Retorna la sessió que s'ha revocat
        return session
    }

    // Concedeix el torn al primer client de la cua FIFO
    // Aquesta funció s'ha de cridar amb el Mutex adquirit
    private fun grantNextTurn(): FlightSession? {

        // Comprova que es pugui concedir un nou torn
        if (activeSession != null ||
            !droneAvailable ||
            queue.isEmpty()
        ) {
            return null
        }

        // Extreu el primer client de la cua FIFO
        if (!canControl(queue.first().first)) {
            droneAvailable = false
            return null
        }
        val nextClient = queue.removeFirst()

        // Crea una nova sessió amb un token i una caducitat nous
        val session = FlightSession(
            sessionId = nextClient.first,
            username = nextClient.second,
            token = UUID.randomUUID(),
            expiresAt = Instant.now()
                .plusSeconds(TURN_DURATION_SECONDS)
        )

        // Assigna el control del dron al nou pilot
        activeSession = session

        return session
    }

    // Bloqueja els nous torns quan el dron no està disponible
    suspend fun markDroneUnavailable(): FlightSession? =
        mutex.withLock {

            // Impedeix concedir nous torns
            droneAvailable = false

            // Revoca el pilot actual si existeix
            revokeActiveSession()
        }

    // Indica que el dron torna a estar en condicions segures
    // i permet concedir el torn al següent client de la cua
    suspend fun markDroneAvailable(): FlightSession? =
        mutex.withLock {

            droneAvailable = true

            grantNextTurn()
        }
}