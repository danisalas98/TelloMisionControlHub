package security

import com.google.gson.JsonParser
import java.nio.file.Files

fun main() {

    // Crea un fitxer temporal per fer les proves
    val file = Files.createTempFile(
        "tello-users-test",
        ".json"
    ).toFile()

    try {

        // Inicialitza el fitxer amb un JSON buit
        file.writeText("{}")

        val store = UserStore(file)

        // PROVA 1: Registre d'usuaris

        println("PROVA 1: Registre d'usuaris")

        check(store.register("Anna", "Prova1234"))
        check(store.register("Biel", "Prova1234"))

        println("PROVA 1 SUPERADA")


        // PROVA 2: Usuaris duplicats

        println("\nPROVA 2: Usuaris duplicats")

        check(!store.register("Anna", "Prova5678"))

        println("PROVA 2 SUPERADA")


        // PROVA 3: Autenticació

        println("\nPROVA 3: Autenticació")

        // Contrasenya correcta
        check(store.authenticate("Anna", "Prova1234"))

        // Contrasenya incorrecta
        check(!store.authenticate("Anna", "Incorrecta"))

        // Usuari inexistent
        check(!store.authenticate("Marc", "Prova1234"))

        println("PROVA 3 SUPERADA")


        // PROVA 4: Persistència de les dades

        println("\nPROVA 4: Persistència")

        // Crea un altre gestor que llegeix el mateix fitxer
        val newStore = UserStore(file)

        check(newStore.authenticate("Anna", "Prova1234"))

        println("PROVA 4 SUPERADA")


        // PROVA 5: Seguretat de les contrasenyes

        println("\nPROVA 5: Salt i hash")

        // Llegeix el contingut del fitxer JSON
        val json = JsonParser
            .parseString(file.readText())
            .asJsonObject

        val anna = json.getAsJsonObject("Anna")
        val biel = json.getAsJsonObject("Biel")

        // La mateixa contrasenya ha de tenir salts diferents
        check(
            anna.get("salt").asString !=
                    biel.get("salt").asString
        )

        // Els hashes també han de ser diferents
        check(
            anna.get("hash").asString !=
                    biel.get("hash").asString
        )

        // La contrasenya original no ha d'estar guardada
        check(!file.readText().contains("Prova1234"))

        println("PROVA 5 SUPERADA")

        println("\nTotes les proves d'usuaris superades")

    } finally {

        // Elimina el fitxer temporal després de les proves
        file.delete()
    }
}