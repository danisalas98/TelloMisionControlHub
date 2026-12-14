package detection

fun main() {
    val detector = DroneDetector()

    println("Detectant el dron Tello...")

    if (detector.isTelloAvailable()) {
        println("Dron real detectat")
    } else {
        println("Dron real no disponible")
        println("Cal iniciar el simulador")
    }
}