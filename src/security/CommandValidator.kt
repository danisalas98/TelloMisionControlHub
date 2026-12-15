package security

class CommandValidator {

    // Comandes que permet el simulador actual
    private val allowedCommands = setOf(
        "takeoff",
        "land",
        "battery?",
        "height?"
    )

    // Comprova si una comanda està permesa
    fun isValid(command: String): Boolean {

        return command in allowedCommands
    }
}