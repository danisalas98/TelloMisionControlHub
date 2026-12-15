package model

// Possibles resultats de l'execució d'una comanda
sealed class CommandResult {

    // El dron ha acceptat la comanda
    data class Success(
        val response: String
    ) : CommandResult()

    // El client no disposa d'un token vàlid
    data object InvalidToken : CommandResult()

    // La comanda no està permesa
    data object InvalidCommand : CommandResult()

    // S'ha perdut la comunicació amb el dron
    data class CommunicationError(
        val response: String
    ) : CommandResult()

    // El dron ha rebutjat la comanda
    data class DroneError(
        val response: String
    ) : CommandResult()
}