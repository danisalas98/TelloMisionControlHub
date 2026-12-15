import broker.BrokerCoordinator
import kotlinx.coroutines.runBlocking
import security.TlsConfig
import server.BrokerServer

fun main() {

    // Obté la contrasenya del magatzem de claus
    val brokerPassword = System.getenv("BROKER_KEYSTORE_PASSWORD")
        ?: error("Falta la contrasenya del Broker")

    // Configura el context TLS
    val serverContext = TlsConfig.createServerContext(
        "certs/broker-keystore.p12",
        brokerPassword.toCharArray()
    )

    // Crea el coordinador central
    val coordinator = BrokerCoordinator()

    // Crea el servidor Broker
    val brokerServer = BrokerServer(
        sslContext = serverContext,
        coordinator = coordinator,
        port = 9000
    )

    fun shutdown() {
        try {
            brokerServer.stop()
        } finally {
            runBlocking { coordinator.stop() }
        }
    }

    // Registra el tancament controlat del sistema
    Runtime.getRuntime().addShutdownHook(
        Thread {
            println("Aturant el sistema...")

            shutdown()
        }
    )

    try {
        // Detecta el dron i inicia el dispositiu corresponent
        runBlocking { coordinator.start() }

        // Inicia el servidor TCP segur
        brokerServer.start()

    } finally {
        shutdown()
    }
}
