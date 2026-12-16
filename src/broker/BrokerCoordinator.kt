    package broker

    import api.RestApiServer
    import concurrency.*
    import drone.DroneManager
    import kotlinx.coroutines.*
    import kotlinx.coroutines.channels.Channel
    import kotlinx.coroutines.sync.Mutex
    import kotlinx.coroutines.sync.withLock
    import model.*
    import java.util.UUID

    class BrokerCoordinator(
        private val drone: DroneManager = DroneManager(),
        restPort: Int = 8082,
        heartbeatTimeoutMs: Long = 15_000
    ) {

        // Mutex per controlar l'arrencada i l'aturada del Broker
        private val lifecycle = Mutex()

        // Mutex per protegir l'estat compartit del Broker
        private val state = Mutex()

        // Àmbit de corrutines del coordinador
        private val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default
        )

        // Gestors interns del Broker
        private val health = DroneHealthMonitor()
        private val beats = HeartbeatManager(heartbeatTimeoutMs)
        private val service = TelemetryService(drone, health)
        private val history = CommandHistoryManager()
        private val landing = EmergencyLandingManager(drone)

        // Flux de telemetria accessible des del servidor TCP
        val telemetry = service.telemetry

        // Indica si el Broker està funcionant
        @Volatile
        var isRunning = false
            private set

        // Cua de torns de vol
        // Comprova que el dron i el client continuïn disponibles
        private val queue = FlightQueueManager { id ->

            isRunning &&
                    health.isAvailable() &&
                    beats.isConnected(id)
        }

        // API REST amb les mateixes instàncies dels gestors
        private val rest = RestApiServer(
            queue,
            history,
            service,
            restPort
        )

        // Gestor de les comandes del dron
        private val commands = FlightCommandManager(
            drone,
            queue,
            history
        ) { session, reason ->

            // Gestiona les revocacions provocades per errors UDP
            state.withLock {

                if (isRunning) {
                    revoked(session, reason)
                }
            }
        }

        // Watchdog encarregat de supervisar el sistema
        private val watchdog = FlightWatchdog(
            queue,
            beats,
            health,
            ::removeClient,
            ::revoked
        )

        // Informació interna de cada client connectat
        private class Client(val name: String) {

            // Canal privat per enviar notificacions al client
            val events = Channel<BrokerEvent>(64)

            // Posició del client a la cua
            // -1: sense torn
            //  0: pilot actual
            //  1 o superior: en espera
            var position = -1
        }

        // Clients autenticats i connectats
        private val clients = mutableMapOf<UUID, Client>()

        // Sessió del pilot actual
        private var pilot: FlightSession? = null

        // Corrutina encarregada de l'aterratge
        private var landingJob: Job? = null

        // Indica si podem concedir un nou torn
        private var safe = true

        // Indica si el coordinador s'ha tancat definitivament
        private var closed = false

        // ==========================================
        // ARRANCADA DEL BROKER
        // ==========================================

        suspend fun start() = lifecycle.withLock {

            // Un coordinador tancat no es pot reutilitzar
            check(!closed) {
                "Cal crear un coordinador nou després del tancament"
            }

            // Evita iniciar el Broker dues vegades
            if (isRunning) {
                return@withLock
            }

            try {

                // Bloqueja els torns durant l'arrencada
                queue.markDroneUnavailable()

                // Detecta el dron o inicia el simulador
                withContext(Dispatchers.IO) {
                    drone.start()
                }

                // Inicia la recepció de telemetria
                service.start(scope)

                // Inicia l'API REST
                rest.start()

                isRunning = true

                // Inicia la supervisió periòdica
                watchdog.start(scope) {

                    state.withLock {

                        if (isRunning) {

                            // Comprova connexions i caducitat
                            watchdog.checkOnce()

                            // Intenta concedir el següent torn
                            promote()

                            // Actualitza les posicions dels clients
                            updatePositions()
                        }
                    }
                }

            } catch (e: Throwable) {

                // Allibera els recursos si falla l'arrencada
                shutdown()

                throw e
            }
        }

        // ==========================================
        // GESTIÓ DELS CLIENTS
        // ==========================================

        // Registra un client que ja s'ha autenticat
        suspend fun registerAuthenticated(
            name: String
        ): BrokerClient = state.withLock {

            check(isRunning)

            // Evita noms buits i connexions duplicades
            require(
                name.isNotBlank() &&
                        clients.values.none { it.name == name }
            )

            // Genera un identificador únic per a la connexió
            val id = UUID.randomUUID()

            val client = Client(name)

            // Registra el client al gestor de heartbeats
            beats.registerClient(id)

            // Guarda el client connectat
            clients[id] = client

            // Retorna l'identificador i el canal de notificacions
            BrokerClient(id, client.events)
        }

        // Actualitza el heartbeat del client
        suspend fun ping(id: UUID): Boolean {

            return isRunning && beats.heartbeat(id)
        }

        // Consulta la posició del client
        suspend fun status(id: UUID): Int? = state.withLock {

            if (isRunning && beats.isConnected(id)) {

                clients[id]?.position

            } else {

                null
            }
        }

        // ==========================================
        // GESTIÓ DELS TORNS
        // ==========================================

        // Permet que un client sol·liciti un torn
        suspend fun requestTurn(
            id: UUID
        ): TurnRequestResult? = state.withLock {

            // Comprova que el client existeixi
            val client = clients[id] ?: return@withLock null

            // Comprova que el client continuï connectat
            if (!isRunning || !beats.isConnected(id)) {
                return@withLock null
            }

            withContext(NonCancellable) {

                // Afegeix el client a la cua
                val result = queue.requestTurn(id, client.name)

                // Intenta concedir el torn si és possible
                val granted = promote()

                // Actualitza les posicions
                updatePositions()

                // Comprova si el torn s'ha concedit immediatament
                if (granted?.sessionId == id) {

                    TurnRequestResult.Granted(granted)

                } else {

                    result
                }
            }
        }

        // Executa una comanda autoritzada
        suspend fun command(
            id: UUID,
            token: String,
            command: String
        ): CommandResult {

            return commands.executeCommand(
                id,
                token,
                command
            )
        }

        // Permet alliberar voluntàriament el torn

        suspend fun releaseTurn(
            id: UUID,
            token: String
        ): Boolean = state.withLock {

            withContext(NonCancellable) {

                // Comprueba el token y libera el turno actual
                if (!queue.releaseTurn(id, token)) {
                    return@withContext false
                }

                // Notifica al piloto que ha liberado el turno
                notifyClient(id, BrokerEvent.Released)

                // Actualiza el piloto y comienza el aterrizaje
                beginLanding()

                // Actualiza las posiciones de la cola
                updatePositions()

                true
            }
        }


        // Gestiona la desconnexió d'un client
        suspend fun disconnect(id: UUID) =
            withContext(NonCancellable) {

                state.withLock {

                    if (clients.containsKey(id)) {

                        // Elimina el heartbeat del client
                        beats.removeClient(id)

                        // Elimina el client de la cua
                        val session = queue.disconnectClient(id)

                        // Si era el pilot, revoca el torn
                        if (session != null) {

                            revoked(
                                session,
                                RevocationReason.DISCONNECTED
                            )
                        }

                        // Elimina definitivament el client
                        removeClient(id)

                        updatePositions()
                    }
                }
            }

        // ==========================================
        // NOTIFICACIONS
        // ==========================================

        // Elimina un client i tanca el seu canal
        private fun removeClient(id: UUID) {

            val client = clients.remove(id) ?: return

            client.events.trySend(
                BrokerEvent.Disconnected
            )

            client.events.close()
        }

        // Envia una notificació a un client concret
        private fun notifyClient(
            id: UUID,
            event: BrokerEvent
        ) {

            val client = clients[id] ?: return

            // trySend evita bloquejar el Broker si el client és lent
            if (client.events.trySend(event).isFailure) {

                client.events.close()

                // Desconnecta el client si no pot rebre notificacions
                scope.launch {
                    disconnect(id)
                }
            }
        }

        // Gestiona la revocació d'un torn
        private fun revoked(
            session: FlightSession,
            reason: RevocationReason
        ) {

            // Notifica el motiu de la revocació
            notifyClient(
                session.sessionId,
                BrokerEvent.Revoked(reason)
            )

            // Evita que una revocació antiga afecti un altre pilot
            if (pilot?.token != session.token) {
                return
            }

            // Inicia l'aterratge de seguretat
            beginLanding()
        }

        // ==========================================
        // ATERRATGE DE SEGURETAT
        // ==========================================

        // Inicia un aterratge abans de concedir un nou torn
        private fun beginLanding() {

            // El pilot anterior ja no té el control
            pilot = null

            // Bloqueja la concessió de nous torns
            safe = false

            // Evita iniciar dos procediments alhora
            if (landingJob?.isCompleted == false) {
                return
            }

            // Executa l'aterratge en una corrutina independent
            landingJob = scope.launch {

                // Envia land i comprova l'altura
                val landed = landing.landSafely()

                var confirmed = false

                if (landed) {

                    // Guarda el moment posterior a l'aterratge
                    val landingTime = System.nanoTime()

                    // Espera una nova mostra de telemetria
                    confirmed = waitForGroundTelemetry(
                        landingTime
                    )
                }

                // Actualitza l'estat de seguretat

                state.withLock {
                    safe = confirmed

                    if (confirmed) {
                        println("Aterratge confirmat amb telemetria nova")

                        // El dron ja és segur: concedeix el torn següent
                        val nextSession = promote()

                        if (nextSession != null) {
                            println(
                                "Torn concedit a ${nextSession.username}"
                            )
                        } else {
                            println("No hi ha cap client esperant")
                        }

                        // Actualitza les posicions dels clients
                        updatePositions()

                    } else {
                        println(
                            "Torns bloquejats: aterratge sense confirmar"
                        )
                    }
                }

            }
        }

        // Espera una mostra nova que indiqui altura zero
        private suspend fun waitForGroundTelemetry(
            afterNanos: Long
        ): Boolean {

            // Moment màxim fins al qual esperarem
            val deadline =
                System.nanoTime() + 5_000_000_000L

            while (System.nanoTime() - deadline < 0) {

                // Consulta només mostres posteriors a l'aterratge
                val data = service.getFreshTelemetry(
                    afterNanos
                )

                // Comprova que el dron estigui a terra
                if (data?.altura == 0) {
                    return true
                }

                // Espera abans de tornar a comprovar-ho
                delay(100)
            }

            // No s'ha pogut confirmar l'aterratge
            return false
        }

        // ==========================================
        // CONCESSIÓ DEL SEGÜENT TORN
        // ==========================================

        private suspend fun promote(): FlightSession? {

            // No concedeix torns si l'estat no és segur
            if (!safe || pilot != null) {
                return null
            }

            // Espera que finalitzi l'aterratge
            if (landingJob?.isCompleted == false) {
                return null
            }

            // De moment, el control només està habilitat
            // per al simulador
            if (drone.mode != DroneMode.SIMULATED) {
                return null
            }

            // Comprova que el dron continuï disponible
            if (!health.isAvailable()) {
                return null
            }

            // Comprova que la telemetria sigui recent
            val data = service.getFreshTelemetry()
                ?: return null

            // Només concedeix un torn si el dron està a terra
            if (data.altura != 0) {
                return null
            }

            // Comprova si hi ha clients esperant
            if (queue.getQueueState().cua.isEmpty()) {
                return null
            }

            // Concedeix el torn al següent client de la cua
            val session = queue.markDroneAvailable()
                ?: return null

            // Guarda el pilot actual
            pilot = session

            // Envia el nou token únicament al pilot
            notifyClient(
                session.sessionId,
                BrokerEvent.Granted(session)
            )

            return session
        }

        // Actualitza les posicions dels clients
        private suspend fun updatePositions() {

            val current = queue.getQueueState()

            // Guarda el nom i la posició de cada client en espera
            val positions = current.cua
                .withIndex()
                .associate {
                    it.value to it.index + 1
                }

            for ((id, client) in clients) {

                val position = if (
                    current.pilotActual == client.name
                ) {

                    // Client que té el control
                    0

                } else {

                    // Client en espera o sense torn
                    positions[client.name] ?: -1
                }

                // Només envia una notificació si ha canviat
                if (client.position != position) {

                    client.position = position

                    notifyClient(
                        id,
                        BrokerEvent.QueueUpdate(position)
                    )
                }
            }
        }

        // ==========================================
        // TANCAMENT DEL BROKER
        // ==========================================

        // Atura el Broker de manera controlada
        suspend fun stop() = lifecycle.withLock {

            shutdown()
        }

        // Allibera tots els recursos del sistema
        private suspend fun shutdown() =
            withContext(NonCancellable + Dispatchers.IO) {

                // Evita executar el tancament dues vegades
                if (closed) {
                    return@withContext
                }

                closed = true

                state.withLock {

                    // Impedeix noves operacions
                    isRunning = false

                    // Atura el watchdog
                    watchdog.stop()

                    // Bloqueja els torns i invalida el token
                    queue.markDroneUnavailable()

                    // Revoca el pilot si encara existeix
                    pilot?.let {

                        revoked(
                            it,
                            RevocationReason.SERVER_SHUTDOWN
                        )
                    }

                    // Elimina totes les connexions
                    for (id in clients.keys.toList()) {

                        beats.removeClient(id)
                        queue.disconnectClient(id)
                        removeClient(id)
                    }
                }

                try {

                    // Espera que finalitzi l'aterratge
                    landingJob?.join()

                    // Atura l'API REST
                    rest.stop()

                } finally {

                    // Atura la recepció de telemetria
                    service.stop()

                    // Cancel·la les corrutines
                    scope.cancel()

                    // Tanca els sockets i el simulador
                    drone.stop()

                    // Espera que finalitzin les corrutines
                    scope.coroutineContext.job.join()
                }
            }
    }