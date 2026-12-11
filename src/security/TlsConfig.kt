
package security

import java.io.FileInputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.SSLContext

object TlsConfig {

    // Configuración TLS para el Broker
    fun createServerContext(
        keyStorePath: String,
        keyStorePassword: CharArray
    ): SSLContext {

        val keyStore = KeyStore.getInstance("PKCS12")

        FileInputStream(keyStorePath).use { input ->
            keyStore.load(input, keyStorePassword)
        }

        val keyManagerFactory = KeyManagerFactory.getInstance(
            KeyManagerFactory.getDefaultAlgorithm()
        )

        keyManagerFactory.init(keyStore, keyStorePassword)

        val sslContext = SSLContext.getInstance("TLS")

        sslContext.init(
            keyManagerFactory.keyManagers,
            null,
            SecureRandom()
        )

        return sslContext
    }

    // Configuración TLS para el Client
    fun createClientContext(
        trustStorePath: String,
        trustStorePassword: CharArray
    ): SSLContext {

        val trustStore = KeyStore.getInstance("PKCS12")

        FileInputStream(trustStorePath).use { input ->
            trustStore.load(input, trustStorePassword)
        }

        val trustManagerFactory = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm()
        )

        trustManagerFactory.init(trustStore)

        val sslContext = SSLContext.getInstance("TLS")

        sslContext.init(
            null,
            trustManagerFactory.trustManagers,
            SecureRandom()
        )

        return sslContext
    }
}
