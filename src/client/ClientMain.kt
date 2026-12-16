
package client

import security.TlsConfig

fun main() {

    try {

        // Datos de conexión
        val host = System.getenv("BROKER_HOST") ?: "localhost"

        val port = System.getenv("BROKER_PORT")
            ?.toIntOrNull() ?: 9000

        // Contraseña del truststore
        val trustStorePassword =
            System.getenv("CLIENT_TRUSTSTORE_PASSWORD")
                ?: error("Falta CLIENT_TRUSTSTORE_PASSWORD")

        // Configuración TLS del cliente
        val sslContext = TlsConfig.createClientContext(
            "certs/client-truststore.p12",
            trustStorePassword.toCharArray()
        )

        // Creamos el cliente TCP
        val client = TcpClient(
            sslContext = sslContext,
            host = host,
            port = port
        )

        // Establecemos la conexión
        client.connect()

        // Iniciamos el menú
        val menu = ClientMenu(client)

        menu.start()

    } catch (e: Exception) {

        println("No se pudo iniciar el cliente: ${e.message}")
    }
}
