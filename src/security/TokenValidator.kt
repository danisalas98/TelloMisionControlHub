
package security

import java.time.Instant
import java.util.UUID

class TokenValidator {

    /**
     * Comprueba si un token es válido.
     *
     * @param token Token recibido del cliente.
     * @param activeToken Token que actualmente gestiona el Broker.
     * @param expiresAt Fecha y hora de expiración del turno.
     * @param now Hora actual (permite realizar pruebas).
     */
    fun isValid(
        token: String,
        activeToken: UUID?,
        expiresAt: Instant?,
        now: Instant = Instant.now()
    ): Boolean {

        // 1. Comprobar que existe un turno activo
        if (activeToken == null || expiresAt == null) {
            return false
        }

        // 2. Comprobar que el token recibido tiene formato UUID
        val receivedToken = try {
            UUID.fromString(token)
        } catch (e: IllegalArgumentException) {
            return false
        }

        // 3. Comprobar que coincide con el token activo
        if (receivedToken != activeToken) {
            return false
        }

        // 4. Comprobar que el turno no ha caducado
        if (!now.isBefore(expiresAt)) {
            return false
        }

        return true
    }
}
