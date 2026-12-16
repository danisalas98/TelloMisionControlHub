
package security

class CommandValidator {

    private val allowedCommands = setOf(
        "takeoff",
        "land",
        "stop",
        "battery?",
        "height?"
    )

    private val movementPattern =
        Regex("^(up|down|left|right|forward|back) (\\d{1,3})$")

    fun isValid(command: String): Boolean {

        val cleanCommand = command.trim().lowercase()

        if (cleanCommand in allowedCommands) {
            return true
        }

        val match = movementPattern.matchEntire(cleanCommand)
            ?: return false

        val distance = match.groupValues[2].toInt()

        return distance in 20..500
    }
}
