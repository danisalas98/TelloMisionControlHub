package server

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.Strictness
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

// Error produït durant la lectura d'un missatge
class ProtocolException(
    val code: String,
    message: String
) : Exception(message)

class JsonProtocol(
    private val input: InputStream,
    private val output: OutputStream
) {

    private val gson = GsonBuilder()
        .setStrictness(Strictness.STRICT)
        .create()

    companion object {

        // Mida màxima d'un missatge JSON
        private const val MAX_MESSAGE_SIZE = 8192
    }

    // Llegeix un missatge fins al salt de línia
    fun readMessage(): JsonObject? {

        val buffer = ByteArrayOutputStream()

        while (true) {

            val byte = input.read()

            // Comprova si s'ha tancat la connexió
            if (byte == -1) {

                if (buffer.size() == 0) {
                    return null
                }

                throw ProtocolException(
                    "INVALID_MESSAGE",
                    "Missatge incomplet"
                )
            }

            // El salt de línia indica el final del JSON
            if (byte == 10) {
                break
            }

            // Controla la mida abans de guardar més dades
            if (buffer.size() >= MAX_MESSAGE_SIZE) {

                throw ProtocolException(
                    "MESSAGE_TOO_LARGE",
                    "El missatge supera els 8192 bytes"
                )
            }

            buffer.write(byte)
        }

        try {

            // Converteix els bytes a text UTF-8
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)

            val text = decoder.decode(
                ByteBuffer.wrap(buffer.toByteArray())
            ).toString()

            // Converteix el text a un objecte JSON
            return gson.fromJson(
                text,
                JsonObject::class.java
            ) ?: throw ProtocolException(
                "INVALID_MESSAGE",
                "Missatge buit"
            )

        } catch (e: Exception) {

            throw ProtocolException(
                "INVALID_MESSAGE",
                "El missatge JSON no és vàlid"
            )
        }
    }

    // Envia un missatge JSON al client
    fun writeMessage(message: JsonObject) {

        val text = gson.toJson(message) + "\n"

        output.write(text.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    // Obté un camp de text del missatge
    fun getString(
        message: JsonObject,
        field: String
    ): String? {

        val value = message.get(field) ?: return null

        if (
            !value.isJsonPrimitive ||
            !value.asJsonPrimitive.isString
        ) {
            return null
        }

        return value.asString
    }

    // Crea un missatge JSON amb el camp type
    fun createMessage(
        type: String,
        vararg fields: Pair<String, Any>
    ): JsonObject {

        val message = JsonObject()

        message.addProperty("type", type)

        for ((name, value) in fields) {

            message.add(
                name,
                gson.toJsonTree(value)
            )
        }

        return message
    }
}