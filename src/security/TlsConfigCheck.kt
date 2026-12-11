
package security

fun main() {
    try {
        val brokerPassword = System.getenv("BROKER_KEYSTORE_PASSWORD")
            ?: error("Falta la contraseña del Broker")

        val clientPassword = System.getenv("CLIENT_TRUSTSTORE_PASSWORD")
            ?: error("Falta la contraseña del Client")

        val serverContext = TlsConfig.createServerContext(
            "certs/broker-keystore.p12",
            brokerPassword.toCharArray()
        )

        val clientContext = TlsConfig.createClientContext(
            "certs/client-truststore.p12",
            clientPassword.toCharArray()
        )

        println("Broker TLS: OK")
        println("Client TLS: OK")
        println("Protocolo del servidor: ${serverContext.protocol}")
        println("Protocolo del cliente: ${clientContext.protocol}")

    } catch (e: Exception) {
        println("Error al comprobar TLS: ${e.message}")
        e.printStackTrace()
    }
}
