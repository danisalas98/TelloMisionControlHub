package security

fun main() {

    val userStore = UserStore()

    // Demana el nom de l'usuari
    print("Nom d'usuari: ")
    val username = readln().trim()

    val console = System.console()

    // Demana la contrasenya
    val password = if (console != null) {

        // Si tenim una consola, amaga la contrasenya
        String(console.readPassword("Contrasenya: "))

    } else {

        // IntelliJ no sempre disposa d'una consola real
        println("La contrasenya serà visible a IntelliJ.")
        print("Contrasenya: ")
        readln()
    }

    // Intenta registrar l'usuari
    if (userStore.register(username, password)) {

        println("Usuari registrat correctament")

    } else {

        println("No s'ha pogut registrar l'usuari")
        println("Comprova el nom i la contrasenya")
    }
}