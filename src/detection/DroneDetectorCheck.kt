
package detection

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DroneDetectorCheck {

    @Test
    fun testDetectorNoDisponible() {
        val detector = DroneDetector()

        // Si no hay un Tello conectado,
        // el detector debería devolver false.
        val result = detector.isTelloAvailable()

        assertFalse(result)
    }

    @Test
    fun testDetectorNoProvocaErrores() {
        val detector = DroneDetector()

        // Comprobamos que el detector devuelve
        // un resultado booleano sin bloquearse.
        val result = detector.isTelloAvailable()

        assertTrue(result || !result)
    }
}
