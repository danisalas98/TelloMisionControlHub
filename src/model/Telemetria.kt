package model

data class Telemetria( //data class és per emmagatzemar dades
    val bateria: Int,
    val altura: Int,
    val temperaturaMin: Int,
    val temperaturaMax: Int,
    val velocitatX: Int,
    val velocitatY: Int,
    val velocitatZ: Int
)