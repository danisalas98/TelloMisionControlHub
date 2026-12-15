package drone

import detection.DroneDetector
import model.DroneMode
import model.Telemetria
import simulator.SimulatorManager
import kotlinx.coroutines.sync.Mutex

class DroneManager(private val simulatorOnly: Boolean = false) {

    private val detector = DroneDetector()
    private val simulatorManager = SimulatorManager()

    // Serialitza les comandes UDP i els aterratges de seguretat
    internal val commandMutex = Mutex()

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

            // Les proves poden ometre qualsevol contacte amb la xarxa del dron real.
            val forceSimulation = simulatorOnly || java.lang.Boolean.getBoolean("tello.simulatorOnly")
            if (!forceSimulation && detector.isTelloAvailable()) {

                println("Dron real detectat")

                selectedMode = DroneMode.REAL
                host = "192.168.10.1"

            } else {

                if (!forceSimulation) println("Dron real no disponible")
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

    // Envia una comanda UDP sense esperar la resposta
    internal fun sendPacket(command: String): String? {

        val connection = droneConnection
            ?: return "connection_error"

        return connection.sendPacket(command)
    }

    // Espera la resposta de la comanda enviada
    internal fun receiveResponse(): String {

        return droneConnection?.receiveResponse()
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
