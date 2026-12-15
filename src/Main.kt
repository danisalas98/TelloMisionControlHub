import drone.DroneManager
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

    // Crea el gestor del dron
    val droneManager = DroneManager()

    // Crea el servidor Broker
    val brokerServer = BrokerServer(
        sslContext = serverContext,
        droneManager = droneManager,
        port = 9000
    )

    // Registra el tancament controlat del sistema
    Runtime.getRuntime().addShutdownHook(
        Thread {
            println("Aturant el sistema...")

            brokerServer.stop()
            droneManager.stop()
        }
    )

    try {
        // Detecta el dron i inicia el dispositiu corresponent
        droneManager.start()

        // Inicia el servidor TCP segur
        brokerServer.start()

    } finally {
        brokerServer.stop()
        droneManager.stop()
    }
}