package model

// Motius pels quals es pot revocar un torn de vol
enum class RevocationReason {
    TIMEOUT,
    DISCONNECTED,
    DRONE_UNAVAILABLE,
    SERVER_SHUTDOWN
}