package model

// Representa una comanda registrada a l'historial del Broker
data class RegistreComanda(

    // Identificador únic del registre
    val id: Long,

    // Nom de l'usuari que ha executat la comanda
    val usuari: String,

    // Comanda enviada al dron
    val comanda: String,

    // Data i hora de la comanda en format ISO 8601
    val dataHora: String,

    // Resposta rebuda del dispositiu
    val resposta: String
)