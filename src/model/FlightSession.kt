package model

import java.time.Instant
import java.util.UUID

// Representa el torn de vol d'un client
data class FlightSession(
    val sessionId: UUID,
    val username: String,
    val token: UUID,
    val expiresAt: Instant
)