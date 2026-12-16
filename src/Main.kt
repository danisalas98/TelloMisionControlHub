
import broker.BrokerCoordinator
import kotlinx.coroutines.runBlocking
import security.TlsConfig
import security.PasswordHasher
import server.BrokerServer

fun main() {

    val brokerPassword = System.getenv("BROKER_KEYSTORE_PASSWORD")
        ?: error("Falta BROKER_KEYSTORE_PASSWORD")

    val username = System.getenv("BROKER_USERNAME")
        ?: error("Falta BROKER_USERNAME")

    val userPassword = System.getenv("BROKER_USER_PASSWORD")
        ?: error("Falta BROKER_USER_PASSWORD")

    // Configuración TLS del servidor
    val serverContext = TlsConfig.createServerContext(
        "certs/broker-keystore.p12",
        brokerPassword.toCharArray()
    )

    // Generamos los hashes de las contraseñas
    val passwordHasher = PasswordHasher()

    val users = mutableMapOf(
        username to passwordHasher.hashPassword(userPassword)
    )

    // Segundo usuario opcional
    val username2 = System.getenv("BROKER_USERNAME_2")
    val password2 = System.getenv("BROKER_USER_PASSWORD_2")

    if (username2 != null && password2 != null) {

        require(username2 != username) {
            "Los nombres de usuario deben ser diferentes"
        }

        users[username2] = passwordHasher.hashPassword(password2)

        println("Segundo usuario registrado: $username2")

    } else if (username2 != null || password2 != null) {

        error("Debes configurar el nombre y la contraseña del segundo usuario")
    }

    println("Usuarios registrados: ${users.keys}")

    val coordinator = BrokerCoordinator()

    val brokerServer = BrokerServer(
        sslContext = serverContext,
        coordinator = coordinator,
        port = 9000,
        users = users
    )

    fun shutdown() {
        try {
            brokerServer.stop()
        } finally {
            runBlocking {
                coordinator.stop()
            }
        }
    }

    Runtime.getRuntime().addShutdownHook(
        Thread {
            println("Aturant el sistema...")
            shutdown()
        }
    )

    try {
        runBlocking {
            coordinator.start()
        }

        brokerServer.start()

    } finally {
        shutdown()
    }
}
