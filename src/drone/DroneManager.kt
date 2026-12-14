package drone

import detection.DroneDetector
import model.DroneMode
import model.Telemetria
import simulator.SimulatorManager

class DroneManager {

    private val detector = DroneDetector()
    private val simulatorManager = SimulatorManager()

    @Volatile
    private var droneConnection: DroneConnection? = null
    @Volatile
    private var telemetryReceiver: TelemetryReceiver? = null

    // Mode de funcionament actual
    @Volatile
    var mode: DroneMode? = null
        private set

    @Synchronized
    fun start() {

        // Evita inicialitzar el sistema dues vegades
        if (mode != null) {
            return
        }

        println("Detectant el dron Tello...")

        try {
            val selectedMode: DroneMode
            val host: String

            if (detector.isTelloAvailable()) {

                println("Dron real detectat")

                selectedMode = DroneMode.REAL
                host = "192.168.10.1"

            } else {

                println("Dron real no disponible")
                println("Iniciant el simulador...")

                simulatorManager.start()

                if (!simulatorManager.waitUntilReady()) {
                    error("No s'ha pogut iniciar el simulador")
                }

                selectedMode = DroneMode.SIMULATED
                host = "127.0.0.1"
            }

            // Inicialitza els canals UDP
            droneConnection = DroneConnection(host)
            telemetryReceiver = TelemetryReceiver(host = host)

            // Activa el mode SDK
            val response = droneConnection!!.sendCommand("command")

            if (response != "ok") {
                error("No s'ha pogut activar el mode SDK")
            }

            mode = selectedMode

            println("Sistema iniciat en mode $mode")

        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    // Envia una comanda al dispositiu seleccionat
    fun sendCommand(command: String): String {
        return droneConnection?.sendCommand(command)
            ?: "connection_error"
    }

    // Rep la telemetria del dispositiu seleccionat
    fun receiveTelemetry(): Telemetria? {
        return telemetryReceiver?.receiveTelemetry()
    }

    @Synchronized
    fun stop() {

        // Evita repetir el tancament si no hi ha recursos actius
        if (droneConnection == null &&
            telemetryReceiver == null &&
            !simulatorManager.isRunning()
        ) {
            mode = null
            return
        }

        // Tanca les connexions UDP
        telemetryReceiver?.close()
        droneConnection?.close()

        telemetryReceiver = null
        droneConnection = null
        mode = null

        // Atura el procés fill
        simulatorManager.stop()

        println("Sistema de gestió del dron aturat")
    }
}