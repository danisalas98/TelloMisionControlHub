package drone

import model.Telemetria

object TelemetryParser {

    fun parse(data: String): Telemetria? {

        // Mapa per emmagatzemar els camps i els seus valors
        val values = mutableMapOf<String, String>()

        // Separa els diferents camps de la telemetria
        val fields = data.split(";")

        for (field in fields) {

            // Separa el nom del camp i el seu valor
            val parts = field.split(":", limit = 2)

            if (parts.size == 2) {
                values[parts[0].trim()] = parts[1].trim()
            }
        }

        // Obté els valors necessaris i els converteix a enters
        val bateria = values["bat"]?.toIntOrNull() ?: return null
        val altura = values["h"]?.toIntOrNull() ?: return null
        val temperaturaMin = values["templ"]?.toIntOrNull() ?: return null
        val temperaturaMax = values["temph"]?.toIntOrNull() ?: return null
        val velocitatX = values["vgx"]?.toIntOrNull() ?: return null
        val velocitatY = values["vgy"]?.toIntOrNull() ?: return null
        val velocitatZ = values["vgz"]?.toIntOrNull() ?: return null

        // Comprova que el percentatge de bateria sigui vàlid
        if (bateria !in 0..100) {
            return null
        }

        // Crea l'objecte amb les dades interpretades
        return Telemetria(
            bateria,
            altura,
            temperaturaMin,
            temperaturaMax,
            velocitatX,
            velocitatY,
            velocitatZ
        )
    }
}