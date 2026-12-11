
import security.TlsConfig
import server.BrokerServer

fun main() {

    val brokerPassword = System.getenv("BROKER_KEYSTORE_PASSWORD")
        ?: error("Falta la contraseña del Broker")

    val serverContext = TlsConfig.createServerContext(
        "certs/broker-keystore.p12",
        brokerPassword.toCharArray()
    )

    val brokerServer = BrokerServer(
        sslContext = serverContext,
        port = 9000
    )

    brokerServer.start()
}
