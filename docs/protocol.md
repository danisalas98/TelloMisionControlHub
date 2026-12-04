# Protocolo de comunicación TCP

**Proyecto:** Tello Mission Control Hub  
**Versión:** 1.0  
**Estado:** Diseño

## 1. Introducción

Este documento define el protocolo de comunicación entre el cliente y el servidor Broker del proyecto Tello Mission Control Hub.

La comunicación se realizará mediante TCP protegido con TLS, utilizando mensajes JSON delimitados por saltos de línea (NDJSON).

El objetivo es establecer unas reglas comunes para que el cliente y el Broker puedan intercambiar información de forma segura, ordenada y fiable.

## 2. Arquitectura de comunicación

El sistema está compuesto por dos componentes principales:

- **Cliente Kotlin:** permite a los usuarios autenticarse, solicitar el control del dron y enviar órdenes.
- **Servidor Broker Kotlin:** gestiona los usuarios, la cola de espera, los turnos de control y la comunicación con el dron.

La comunicación entre ambos componentes utilizará TCP + TLS.

El Broker será el único componente autorizado para enviar comandos al dron mediante UDP.

## 3. Características del protocolo

| Elemento | Decisión |
|---|---|
| Transporte | TCP |
| Seguridad | TLS con certificado del servidor |
| Formato de mensajes | JSON |
| Delimitación | NDJSON |
| Puerto TCP | Configurable |
| Autenticación | Usuario y contraseña |
| Identificador de turno | UUID |
| Cola de espera | FIFO |
| Tiempo máximo de turno | 60 segundos |

## 4. Formato de los mensajes

Cada mensaje intercambiado entre cliente y Broker estará representado mediante un objeto JSON.

Los mensajes se delimitarán utilizando un salto de línea (`\n`), de manera que cada línea represente un mensaje independiente.

Este mecanismo se denomina NDJSON.

El cliente y el Broker utilizarán Gson para serializar y deserializar los mensajes.


<!-- "AUTH" Permite al usuario iniciar sesión mediante sus credenciales. -->
```json
{
    "type": "AUTH",
    "username": "usuario1",
    "password": "contraseña"
}
```

<!-- "REQUEST_TURN" Solicita entrar en la cola FIFO para obtener el control del dron. -->
```json
{
    "type": "REQUEST_TURN"
}
```

<!-- "COMMAND" Permite enviar una orden al dron. Será necesario disponer de un token válido. -->
```json
{
  "type": "COMMAND",
  "token": "550e8400-e29b-41d4-a716-446655440000",
  "command": "takeoff"
}
```

<!-- "RELEASE_TURN" Solicita liberar el turno de control. -->
```json
{
  "type": "RELEASE_TURN",
  "token": "550e8400-e29b-41d4-a716-446655440000"
}
```

<!-- "GET_STATUS" Solicita información sobre el estado de la sesión. -->
```json
{
  "type": "GET_STATUS"
}
```

<!-- "PING" Comprueba que la conexión continúa activa. -->
```json
{
  "type": "PING"
}
```


<!--Estas serian las respuestas del broker al cliente -->

<!-- "AUTH_RESPONSE" Comunica el resultado de la autenticación del usuario. -->
```json
{
    "type": "AUTH_RESPONSE",
    "success": true,
    "message": "Autenticacion correcta"
}
```

<!-- "QUEUE_UPDATE" Informa al usuario de su posición actual en la cola FIFO. -->
```json
{
    "type": "QUEUE_UPDATE",
    "position": 2,
    "message": "Estas en la cola de espera"
}
```

<!-- "TURN_GRANTED" Notifica que el usuario ha obtenido el turno y proporciona el token UUID. -->
```json
{
    "type": "TURN_GRANTED",
    "token": "550e8400-e29b-41d4-a716-446655440000",
    "expiresIn": 60
}
```

<!-- "TURN_RELEASED" Confirma que el turno de control ha sido liberado correctamente. -->
```json
{
    "type": "TURN_RELEASED",
    "success": true
}
```

<!-- "COMMAND_RESPONSE" Comunica el resultado del procesamiento de una orden enviada al dron. -->
```json
{
    "type": "COMMAND_RESPONSE",
    "success": true,
    "command": "takeoff",
    "message": "ok"
}
```

<!-- "STATUS_RESPONSE" Devuelve información sobre el estado actual de la sesión del usuario. -->
```json
{
    "type": "STATUS_RESPONSE",
    "authenticated": true,
    "hasTurn": true,
    "queuePosition": 0
}
```


<!-- "PONG" Responde al mensaje PING para confirmar que la conexión continúa activa. -->
```json
{
    "type": "PONG"
}
```

<!-- "TOKEN_REVOKED" Notifica que el token de control ha sido revocado por el Broker. -->
```json
{
    "type": "TOKEN_REVOKED",
    "reason": "Timeout de 60 segundos"
}
```

<!-- "ERROR" Comunica un error durante la comunicación o el procesamiento de una solicitud. -->
```json
{
    "type": "ERROR",
    "code": "INVALID_TOKEN",
    "message": "El token proporcionado no es valido"
}
```

