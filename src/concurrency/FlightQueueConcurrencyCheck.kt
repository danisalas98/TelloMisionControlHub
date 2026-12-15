package concurrency

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import model.TurnRequestResult
import java.util.UUID

fun main() = runBlocking {

    // Crea el gestor de torns
    val manager = FlightQueueManager()

    // Nombre de clients que participaran en la prova
    val totalClients = 100

    // Senyal per iniciar les peticions conjuntament
    val startSignal = CompletableDeferred<Unit>()

    println("Creant $totalClients clients...")

    // Crea una corrutina per cada client
    val tasks = (1..totalClients).map { number ->

        async(Dispatchers.Default) {

            // Cada client té un identificador de sessió únic
            val sessionId = UUID.randomUUID()
            val username = "Client $number"

            // Espera el senyal d'inici
            startSignal.await()

            // Sol·licita un torn de vol
            manager.requestTurn(sessionId, username)
        }
    }

    println("Iniciant les peticions concurrents...")

    // Permet que totes les corrutines continuïn
    startSignal.complete(Unit)

    // Espera els resultats de totes les corrutines
    val results = tasks.awaitAll()

    // Compta els torns concedits
    val granted = results.count {
        it is TurnRequestResult.Granted
    }

    // Compta els clients que han entrat a la cua
    val queued = results.count {
        it is TurnRequestResult.Queued
    }

    // Consulta l'estat final del gestor
    val state = manager.getQueueState()

    println("\nResultats:")
    println("Total de clients: $totalClients")
    println("Torns concedits: $granted")
    println("Clients en espera: $queued")
    println("Pilot actual: ${state.pilotActual}")
    println("Mida de la cua: ${state.cua.size}")

    // Comprova que només hi hagi un pilot
    check(granted == 1) {
        "S'ha concedit un nombre incorrecte de torns"
    }

    // Comprova que la resta de clients estiguin esperant
    check(queued == totalClients - 1) {
        "Nombre incorrecte de clients en espera"
    }

    // Comprova la mida real de la cua
    check(state.cua.size == totalClients - 1)

    // Comprova que no hi hagi usuaris duplicats
    check(state.cua.distinct().size == state.cua.size)

    // Comprova que el pilot no estigui també a la cua
    check(state.pilotActual != null)
    check(state.pilotActual !in state.cua)

    println("\nTotes les proves de concurrència superades")
}