# Protocol de comunicació TCP

**Projecte:** Tello Mission Control Hub  
**Versió:** 1.2
**Estat:** Implementat i validat en mode simulat

## 1. Introducció

Aquest document defineix el protocol de comunicació entre
el client i el servidor Broker del projecte Tello Mission
Control Hub.

La comunicació es realitzarà mitjançant TCP protegit amb
TLS, utilitzant missatges JSON delimitats per salts de
línia (NDJSON).

L'objectiu és permetre una comunicació segura, ordenada
i fiable entre el client i el servidor.

## 2. Arquitectura de comunicació

El sistema està format per dos components principals:

- **Client Kotlin:** permet autenticar-se, sol·licitar
  un torn, enviar ordres i rebre telemetria.

- **Servidor Broker Kotlin:** gestiona els usuaris,
  la cua d'espera, els torns i la comunicació amb el dron.

El Broker serà l'únic component del sistema que enviarà
ordres directament al dron mitjançant UDP.

## 3. Característiques del protocol

| Element | Decisió |
|---|---|
| Transport | TCP |
| Seguretat | SSL/TLS |
| Format dels missatges | JSON |
| Delimitació | NDJSON |
| Codificació | UTF-8 |
| Port TCP | 9000 per defecte, configurable |
| Mida màxima del missatge | 8192 bytes |
| Autenticació | Usuari i contrasenya |
| Emmagatzematge de contrasenyes | SHA-256 + salt |
| Identificador de torn | UUID |
| Cua d'espera | FIFO |
| Temps màxim de torn | 60 segons |
| Interval de PING | 5 segons |
| Temps màxim sense PING | 15 segons |

## 4. Format dels missatges

Cada missatge estarà representat mitjançant un objecte
JSON i contindrà el camp obligatori `type`, que identifica
el tipus de missatge.

Els missatges se separaran mitjançant un salt de línia
(`\n`). Aquest format s'anomena NDJSON.

S'utilitzarà Gson per convertir els objectes Kotlin
a JSON i viceversa.

Els exemples es mostren amb indentació per facilitar-ne
la lectura, però cada missatge s'enviarà en una única línia.

El receptor controlarà la mida dels missatges durant
la lectura i tancarà la connexió si superen el límit permès.

## 5. Missatges del client al Broker

### AUTH

Permet iniciar sessió mitjançant les credencials
de l'usuari.

```json
{
    "type": "AUTH",
    "username": "usuari1",
    "password": "contrasenyaExemple"
}
```

### REQUEST_TURN

Sol·licita el control del dron o entrar a la cua FIFO.

```json
{
    "type": "REQUEST_TURN"
}
```

### COMMAND

Envia una ordre al dron. És necessari disposar
d'un token vàlid.

```json
{
    "type": "COMMAND",
    "token": "550e8400-e29b-41d4-a716-446655440000",
    "command": "takeoff"
}
```

### RELEASE_TURN

Sol·licita alliberar el torn de control.

```json
{
    "type": "RELEASE_TURN",
    "token": "550e8400-e29b-41d4-a716-446655440000"
}
```

### GET_STATUS

Consulta l'estat actual de la sessió de l'usuari.

```json
{
    "type": "GET_STATUS"
}
```

### PING

Comprova que la connexió continua activa.

```json
{
    "type": "PING"
}
```

### DISCONNECT

Sol·licita tancar la connexió correctament.

```json
{
    "type": "DISCONNECT"
}
```

## 6. Missatges del Broker al client

### AUTH_RESPONSE

Comunica el resultat de l'autenticació.

```json
{
    "type": "AUTH_RESPONSE",
    "success": true,
    "message": "Autenticació correcta"
}
```

Si les credencials són incorrectes, `success` serà false.

### QUEUE_UPDATE

Informa l'usuari de la seva posició a la cua.

S'enviarà quan entri a la cua i quan canviï la seva posició.

```json
{
    "type": "QUEUE_UPDATE",
    "position": 2,
    "message": "Estàs a la cua d'espera"
}
```

### TURN_GRANTED

Notifica que l'usuari ha obtingut el torn i proporciona
el token UUID.

```json
{
    "type": "TURN_GRANTED",
    "token": "550e8400-e29b-41d4-a716-446655440000",
    "expiresIn": 60
}
```

### TURN_RELEASED

Confirma que el torn s'ha alliberat voluntàriament
i que el token ha estat invalidat.

```json
{
    "type": "TURN_RELEASED",
    "success": true
}
```

### COMMAND_RESPONSE

Comunica el resultat d'una ordre enviada al dron.

```json
{
    "type": "COMMAND_RESPONSE",
    "success": true,
    "command": "takeoff",
    "message": "ok"
}
```

El camp `message` contindrà la resposta del dron.
Si l'ordre falla, `success` serà false.

Els errors de validació o comunicació es notificaran
mitjançant un missatge ERROR.

### STATUS_RESPONSE

Retorna informació sobre l'estat de la sessió.

```json
{
    "type": "STATUS_RESPONSE",
    "authenticated": true,
    "hasTurn": true,
    "queuePosition": 0
}
```

Valors de `queuePosition`:

- -1: No té torn ni es troba a la cua.
- 0: Disposa del torn de control.
- 1 o superior: Posició a la cua d'espera.

### PONG

Respon al missatge PING.

```json
{
    "type": "PONG"
}
```

### TOKEN_REVOKED

Notifica que el token ha estat revocat pel servidor.

```json
{
    "type": "TOKEN_REVOKED",
    "reason": "TIMEOUT"
}
```

Possibles motius:

- TIMEOUT: expiració dels 60 segons.
- DISCONNECTED: pèrdua de la connexió.
- DRONE_UNAVAILABLE: pèrdua de comunicació amb el dron.
- SERVER_SHUTDOWN: aturada del servidor.

El client haurà d'eliminar el token rebut anteriorment.

### ERROR

Comunica un error durant una operació.

```json
{
    "type": "ERROR",
    "code": "INVALID_TOKEN",
    "message": "El token proporcionat no és vàlid"
}
```

### TELEMETRY

Envia informació sobre l'estat del dron.

```json
{
    "type": "TELEMETRY",
    "data": {
        "bateria": 85,
        "altura": 50,
        "temperaturaMin": 20,
        "temperaturaMax": 25,
        "velocitatX": 10,
        "velocitatY": 0,
        "velocitatZ": 0
    }
}
```

Aquest missatge s'enviarà automàticament a tots els
clients autenticats mitjançant SharedFlow.

Els camps de telemetria coincideixen amb els definits
al fitxer `docs/openapi.yaml`.

### BYE

Confirma la desconnexió del client.

```json
{
    "type": "BYE"
}
```

Després d'enviar aquest missatge, el servidor
tancarà la connexió.

## 7. Autenticació i seguretat

El servidor validarà l'usuari i la contrasenya
contra un fitxer local.

Les contrasenyes s'emmagatzemaran mitjançant SHA-256
i una salt aleatòria diferent per a cada usuari.

La comunicació estarà protegida mitjançant
SSLServerSocket i SSLSocket.

El client haurà de validar el certificat i la identitat
del servidor abans d'enviar les credencials.

Excepte AUTH i DISCONNECT, totes les operacions
requereixen una connexió autenticada.

Les contrasenyes i els tokens no es mostraran als logs
ni es publicaran al repositori Git.

Per acceptar una ordre, el servidor comprovarà:

- Que l'usuari està autenticat.
- Que disposa del torn actiu.
- Que el token coincideix amb el del torn.
- Que el token pertany a la connexió de l'usuari.
- Que el token no ha caducat.
- Que l'ordre i els seus paràmetres són vàlids.

Si alguna comprovació falla, no s'enviarà l'ordre al dron.

## 8. Gestió de la cua FIFO

El servidor utilitzarà una cua FIFO (First In, First Out)
per gestionar els torns de control.

El primer usuari que entra a la cua serà el primer
a obtenir el torn.

La cua i el torn actiu estaran protegits mitjançant
un Mutex per evitar condicions de cursa entre corrutines.

Només podrà existir un pilot actiu simultàniament.

No es permetran usuaris duplicats a la cua ni diversos
torns per a un mateix usuari.

Quan finalitzi un torn:

1. S'invalidarà el token actual.
2. Es gestionarà l'aterratge si és necessari.
3. Es concedirà el torn següent quan sigui segur.
4. Es generarà un nou token UUID.
5. S'actualitzaran les posicions de la cua.

No es mantindrà bloquejat el Mutex durant les operacions
de xarxa que puguin provocar esperes.

## 9. Watchdog i aterratge de seguretat

El servidor disposarà d'una corrutina Watchdog
encarregada de supervisar els torns i les connexions.

Cada client enviarà un PING cada 5 segons.
Si el servidor no rep cap PING durant 15 segons,
considerarà que s'ha perdut la connexió.

Cada torn tindrà una durada màxima de 60 segons.

Els missatges PING no renovaran la durada del torn.

Quan el torn caduqui o el pilot es desconnecti:

- Es revocarà el token.
- Es bloquejaran les noves ordres del pilot.
- S'enviarà TOKEN_REVOKED si és possible.
- S'ordenarà l'aterratge del dron si és necessari.
- Es concedirà el torn següent quan sigui segur.

El servidor també supervisarà la comunicació UDP
amb el dron.

Si es perd la comunicació, es revocarà el torn
i s'intentarà gestionar l'aterratge si és possible.

Si no es pot confirmar que el dron està en un estat segur,
no es concediran nous torns.

## 10. Telemetria i concurrència

El Broker enviarà les ordres al dron mitjançant
el port UDP 8889 i rebrà la telemetria al port UDP 8890.

La telemetria es distribuirà a tots els clients
autenticats mitjançant SharedFlow, sense permetre que
un client lent bloquegi la resta.

La darrera lectura també estarà disponible a l'API REST:

GET /api/v1/telemetry

Si encara no hi ha telemetria disponible,
l'API retornarà el codi HTTP 503.

El servidor utilitzarà Kotlin Coroutines per gestionar
diversos clients simultàniament.

Cada connexió disposarà d'una tasca de lectura
i les escriptures es realitzaran de manera coordinada
per evitar que es barregin els missatges JSON.

Els missatges de telemetria i les notificacions
podran arribar de manera asíncrona.

Només es permetrà una sol·licitud ordinària pendent
de resposta per client, sense comptar PING i PONG.

Els missatges de control tindran prioritat sobre
la telemetria.

Les ordres UDP s'executaran de manera serialitzada,
amb un temps màxim d'espera de resposta.

El token es tornarà a validar abans d'enviar l'ordre,
coordinant l'enviament amb la revocació dels torns.

Les ordres de moviment no es repetiran automàticament
si no es rep una resposta del dron.

## 11. Gestió d'errors

| Codi | Significat |
|---|---|
| NOT_AUTHENTICATED | Usuari no autenticat |
| ALREADY_AUTHENTICATED | Connexió ja autenticada |
| INVALID_TOKEN | Token incorrecte o caducat |
| INVALID_COMMAND | Ordre incorrecta o no permesa |
| INVALID_MESSAGE | Missatge JSON incorrecte o desconegut |
| MESSAGE_TOO_LARGE | Missatge massa gran |
| ALREADY_QUEUED | Usuari ja present a la cua |
| ALREADY_PILOT | Usuari amb torn actiu |
| COMMAND_IN_PROGRESS | Ordre pendent de resposta |
| DRONE_TIMEOUT | El dron no respon |
| DRONE_UNAVAILABLE | Dron no disponible |
| INTERNAL_ERROR | Error intern del servidor |

Els errors d'un client no provocaran l'aturada
de tot el servidor.

## 12. Desconnexió

Quan un client es desconnecti voluntàriament
o perdi la connexió, el servidor haurà de:

- Eliminar-lo de la cua FIFO.
- Revocar el seu token si és el pilot actual.
- Gestionar l'aterratge si és necessari.
- Actualitzar les posicions de la cua.
- Cancel·lar les corrutines associades.
- Tancar el socket i alliberar els recursos.

En una desconnexió voluntària, el servidor enviarà
el missatge BYE abans de tancar el socket.

La neteja dels recursos no haurà de provocar
revocacions ni concessions de torn duplicades.
