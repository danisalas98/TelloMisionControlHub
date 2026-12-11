package simulator

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

fun main() = runBlocking {
    val address = InetAddress.getByName("127.0.0.1")
    val port = 8889

    val socket = DatagramSocket(port, address)
    val telemetrySocket = DatagramSocket()

    // Estat inicial del dron simulat
    var sdkMode = false
    var isFlying = false
    var battery = 100
    var height = 0

    // Protegeix l'estat compartit del dron
    val mutex = Mutex()

    println("Simulador Tello iniciat")

    // Corrutina encarregada d'enviar telemetria
    val telemetryJob = launch(Dispatchers.IO) {
        while (isActive) {

            val telemetry = mutex.withLock {
                if (sdkMode) {
                    "vgx:0;vgy:0;vgz:0;" +
                            "templ:20;temph:25;" +
                            "h:$height;bat:$battery;"
                } else {
                    null
                }
            }

            if (telemetry != null) {
                val data = telemetry.toByteArray(Charsets.UTF_8)

                val packet = DatagramPacket(
                    data,
                    data.size,
                    address,
                    8890
                )

                telemetrySocket.send(packet)
            }

            delay(1000)
        }
    }

    try {
        while (isActive) {
            val buffer = ByteArray(1024)
            val receivePacket = DatagramPacket(buffer, buffer.size)

            // Espera una comanda del client
            socket.receive(receivePacket)

            val command = String(
                receivePacket.data,
                receivePacket.offset,
                receivePacket.length,
                Charsets.UTF_8
            ).trim()

            println("Comanda rebuda: $command")

            // Processa la comanda protegint l'estat compartit
            val response = mutex.withLock {
                when {
                    command == "command" -> {
                        sdkMode = true
                        "ok"
                    }

                    !sdkMode -> "error"

                    command == "battery?" -> battery.toString()

                    command == "height?" -> "${height}cm"

                    command == "takeoff" -> {
                        if (isFlying || battery <= 0) {
                            "error"
                        } else {
                            isFlying = true
                            height = 50
                            battery -= 1
                            "ok"
                        }
                    }

                    command == "land" -> {
                        if (!isFlying) {
                            "error"
                        } else {
                            isFlying = false
                            height = 0
                            battery = (battery - 1).coerceAtLeast(0)
                            "ok"
                        }
                    }

                    else -> "error"
                }
            }

            val data = response.toByteArray(Charsets.UTF_8)

            val sendPacket = DatagramPacket(
                data,
                data.size,
                receivePacket.address,
                receivePacket.port
            )

            socket.send(sendPacket)
        }
    } finally {
        telemetryJob.cancel()
        telemetrySocket.close()
        socket.close()
    }
}