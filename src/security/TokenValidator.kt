package security

import java.time.Instant
import java.util.UUID

class TokenValidator {

    // Comprova si el token rebut és vàlid
    fun isValid(
        token: String,
        activeToken: UUID?,
        expiresAt: Instant?,
        now: Instant = Instant.now()
    ): Boolean {

        // Comprova que existeixi un torn actiu
        if (activeToken == null || expiresAt == null) {
            return false
        }

        // Intenta convertir el token rebut a UUID
        val receivedToken = try {
            UUID.fromString(token)
        } catch (e: IllegalArgumentException) {
            return false
        }

        // Comprova que el format de l'UUID sigui correcte
        if (!receivedToken.toString().equals(token, ignoreCase = true)) {
            return false
        }

        // Comprova que el token coincideixi amb el del pilot
        if (receivedToken != activeToken) {
            return false
        }

        // Comprova que el torn no hagi caducat
        if (!now.isBefore(expiresAt)) {
            return false
        }

        return true
    }
}