package concurrency

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import model.RegistreComanda
import java.time.Instant

class CommandHistoryManager {

    // Protegeix l'accés concurrent a l'historial
    private val mutex = Mutex()

    // Emmagatzema els registres de les comandes
    private val history = mutableListOf<RegistreComanda>()

    // Identificador que s'assignarà al següent registre
    private var nextId = 1L

    // Registra una comanda i la resposta rebuda
    suspend fun addCommand(
        username: String,
        command: String,
        response: String
    ): RegistreComanda = mutex.withLock {

        // Crea un registre amb un identificador únic
        val record = RegistreComanda(
            id = nextId,
            usuari = username,
            comanda = command,
            dataHora = Instant.now().toString(),
            resposta = response
        )

        // Incrementa l'identificador per al següent registre
        nextId++

        // Afegeix la comanda a l'historial
        history.add(record)

        // Retorna el registre creat
        record
    }

    // Retorna una còpia de l'historial de comandes
    suspend fun getHistory(): List<RegistreComanda> =
        mutex.withLock {

            history.toList()
        }

    // Retorna el nombre de comandes registrades
    suspend fun getCommandCount(): Int =
        mutex.withLock {

            history.size
        }
}