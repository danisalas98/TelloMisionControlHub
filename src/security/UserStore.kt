package security

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File

class UserStore(
    private val file: File = File("users.json")
) {

    private val hasher = PasswordHasher()

    // Objecte per convertir les dades a JSON
    private val gson = GsonBuilder()
        .setPrettyPrinting()
        .create()

    // Guarda els noms dels usuaris amb el seu salt i hash
    private val users = mutableMapOf<String, PasswordData>()

    // Carrega els usuaris quan es crea l'objecte
    init {
        load()
    }

    // Carrega els usuaris del fitxer JSON
    private fun load() {

        if (!file.exists()) {
            return
        }

        val type = object :
            TypeToken<Map<String, PasswordData>>() {}.type

        val savedUsers = file.reader(Charsets.UTF_8).use {
            gson.fromJson<Map<String, PasswordData>>(it, type)
        }

        if (savedUsers != null) {
            users.putAll(savedUsers)
        }
    }

    // Guarda els usuaris al fitxer JSON
    private fun save() {

        file.writeText(
            gson.toJson(users),
            Charsets.UTF_8
        )
    }

    // Registra un usuari nou
    @Synchronized
    fun register(
        username: String,
        password: String
    ): Boolean {

        // Comprova que les dades siguin vàlides
        if (
            username.isBlank() ||
            username.length > 50 ||
            password.length < 8 ||
            password.length > 128
        ) {
            return false
        }

        // Comprova que l'usuari no existeixi
        if (users.containsKey(username)) {
            return false
        }

        // Genera el salt i el hash de la contrasenya
        val passwordData = hasher.hashPassword(password)

        users[username] = passwordData

        try {

            // Guarda els canvis al fitxer
            save()

        } catch (e: Exception) {

            // Si falla, elimina l'usuari del mapa
            users.remove(username)
            throw e
        }

        return true
    }

    // Comprova si l'usuari i la contrasenya són correctes
    @Synchronized
    fun authenticate(
        username: String,
        password: String
    ): Boolean {

        // Busca l'usuari
        val passwordData = users[username]
            ?: return false

        // Comprova la contrasenya amb el hash guardat
        return hasher.verifyPassword(
            password,
            passwordData
        )
    }
}