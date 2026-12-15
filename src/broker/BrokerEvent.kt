package broker

import model.FlightSession
import model.RevocationReason
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.UUID

// El servidor TCP crea la connexió només després de validar les credencials.
class BrokerClient internal constructor(
    val id: UUID,
    val events: ReceiveChannel<BrokerEvent>
)

sealed interface BrokerEvent {
    data class QueueUpdate(val position: Int) : BrokerEvent
    class Granted(val session: FlightSession) : BrokerEvent
    data class Revoked(val reason: RevocationReason) : BrokerEvent
    data object Released : BrokerEvent
    data object Disconnected : BrokerEvent
}
