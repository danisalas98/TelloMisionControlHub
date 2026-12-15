package concurrency

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.time.Instant

fun main() = runBlocking {

    // Crea el gestor de l'historial
    val historyManager = CommandHistoryManager()

    // ==========================================
    // PROVA 1: Historial inicial buit
    // ==========================================

    println("Historial inicial:")
    println(historyManager.getHistory())

    check(historyManager.getHistory().isEmpty())
    check(historyManager.getCommandCount() == 0)

    println("PROVA 1 SUPERADA")

    // ==========================================
    // PROVA 2: Registre de comandes
    // ==========================================

    println("\nRegistrant comandes...")

    val first = historyManager.addCommand(
        "Client A",
        "takeoff",
        "ok"
    )

    val second = historyManager.addCommand(
        "Client A",
        "battery?",
        "99"
    )

    val third = historyManager.addCommand(
        "Client A",
        "land",
        "ok"
    )

    // Comprova els identificadors
    check(first.id == 1L)
    check(second.id == 2L)
    check(third.id == 3L)

    // Comprova el nombre de registres
    check(historyManager.getCommandCount() == 3)

    // Obté l'historial complet
    val history = historyManager.getHistory()

    // Comprova l'ordre dels registres
    check(history == listOf(first, second, third))

    // Mostra els registres
    history.forEach { record ->

        println(record)

        // Comprova que la data tingui un format vàlid
        Instant.parse(record.dataHora)
    }

    println("PROVA 2 SUPERADA")

    // ==========================================
    // PROVA 3: Registre concurrent de comandes
    // ==========================================

    println("\nRegistrant 100 comandes concurrents...")

    // Crea 100 corrutines que registren comandes
    val jobs = (1..100).map { number ->

        async(Dispatchers.Default) {

            historyManager.addCommand(
                "Client $number",
                "battery?",
                "100"
            )
        }
    }

    // Espera que finalitzin totes les corrutines
    jobs.awaitAll()

    // Consulta l'historial final
    val finalHistory = historyManager.getHistory()

    // Obté tots els identificadors
    val ids = finalHistory.map { it.id }

    // Comprova el nombre total de registres
    check(finalHistory.size == 103)

    // Comprova que no hi hagi identificadors duplicats
    check(ids.toSet().size == 103)

    // Comprova que els identificadors siguin consecutius
    check(ids == (1L..103L).toList())

    println("Total de comandes: ${finalHistory.size}")
    println("Identificadors únics: ${ids.toSet().size}")
    println("Primer identificador: ${ids.first()}")
    println("Últim identificador: ${ids.last()}")

    // Comprova que la còpia anterior no hagi canviat
    check(history.size == 3)

    println("PROVA 3 SUPERADA")

    println("\nTotes les proves de l'historial superades")
}