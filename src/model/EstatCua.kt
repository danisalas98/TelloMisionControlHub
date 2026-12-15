package model

// Representa l'estat públic de la cua de torns
data class EstatCua(
    val pilotActual: String?,
    val cua: List<String>
)