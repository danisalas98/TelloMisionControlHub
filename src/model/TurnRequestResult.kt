package model

//classe que permet definir un conjunt controlat de subtipus
sealed class TurnRequestResult {

    data class Granted(
        val session: FlightSession
    ) : TurnRequestResult()

    data class Queued(
        val position: Int
    ) : TurnRequestResult()

    data object AlreadyQueued : TurnRequestResult()

    data object AlreadyPilot : TurnRequestResult()
}