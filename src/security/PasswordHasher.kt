
package security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class PasswordHasher {

    companion object {
        private const val SALT_LENGTH = 16
        private const val HASH_ALGORITHM = "SHA-256"
    }

    private val secureRandom = SecureRandom()

    // Genera un salt aleatorio para cada contraseña
    private fun generateSalt(): ByteArray {
        val salt = ByteArray(SALT_LENGTH)
        secureRandom.nextBytes(salt)
        return salt
    }

    // Calcula el hash SHA-256 de la contraseña y el salt
    private fun calculateHash(
        password: String,
        salt: ByteArray
    ): ByteArray {

        val digest = MessageDigest.getInstance(HASH_ALGORITHM)

        digest.update(salt)

        return digest.digest(password.toByteArray(Charsets.UTF_8))
    }

    // Genera y devuelve el salt y el hash de una contraseña
    fun hashPassword(password: String): PasswordData {

        val salt = generateSalt()
        val hash = calculateHash(password, salt)

        return PasswordData(
            salt = Base64.getEncoder().encodeToString(salt),
            hash = Base64.getEncoder().encodeToString(hash)
        )
    }

    // Comprueba si una contraseña coincide con el hash almacenado
    fun verifyPassword(
        password: String,
        storedData: PasswordData
    ): Boolean {

        return try {

            val salt = Base64.getDecoder().decode(storedData.salt)
            val storedHash = Base64.getDecoder().decode(storedData.hash)

            val calculatedHash = calculateHash(password, salt)

            MessageDigest.isEqual(storedHash, calculatedHash)

        } catch (e: IllegalArgumentException) {
            false
        }
    }
}

// Datos que tendremos que guardar para cada usuario
data class PasswordData(
    val salt: String,
    val hash: String
)
