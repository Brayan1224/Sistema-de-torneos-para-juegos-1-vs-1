# Diseño del Sistema de Torneos

## 1. Arquitectura general
```mermaid
flowchart LR
  subgraph Clientes
    C1[Cliente jugador A]
    C2[Cliente jugador B]
    M[Monitor ADMIN]
  end
  S[Servidor<br/>pool de hilos TLS + hilo UDP + hilo BD]
  DB[(PostgreSQL)]
  C1 <-- "TCP+TLS 1.3 :5000<br/>login, avisos, 'gane'" --> S
  C2 <-- "TCP+TLS 1.3 :5000" --> S
  M <-- "TCP+TLS 1.3 :5000<br/>login ADMIN, estadísticas" --> S
  C1 <-- "UDP :9999<br/>movimientos (ack+reintentos+token)" --> S
  C2 <-- "UDP :9999" --> S
  M <-- "UDP :9999<br/>telemetría 'estado'" --> S
  S -. "UDP multicast 228.5.6.7:9877<br/>anuncios 1-a-muchos" .-> C1
  S -.-> C2
  S -.-> M
  S -- "JDBC, transacciones" --> DB
```
**Justificación.** TLS (TCP) para lo que exige orden, fiabilidad y confidencialidad (credenciales, resultados).
UDP para los movimientos porque priorizan baja latencia; la fiabilidad se añade en la aplicación (ack/reintentos/orden)
solo donde hace falta. Multicast para un aviso global que llega a todos con un único envío.

**Concurrencia.** `accept()` corre en su propio hilo y delega cada cliente a un `ExecutorService` (pool de
`pool.hilos`), de modo que escuchar nuevas conexiones nunca se bloquea. UDP, multicast (receptor) y los reintentos
(`ScheduledExecutorService`) tienen hilos propios; las escrituras a BD van a un hilo único para conservar el orden
(torneo → partidas → resultados) sin bloquear el juego.

## 2. Protocolo (mensajes JSON, una línea por mensaje en TCP; un datagrama por mensaje en UDP)
**TCP/TLS (cliente → servidor):** `{"tipo":"registro","usuario","contrasenia","rol","codigoAdmin"}`,
`{"tipo":"login","usuario","contrasenia","cliente":"jugador|monitor"}` → `{"estado":"ok","rol","token"}`,
`{"tipo":"gane"}`, `{"tipo":"estadisticas"}`.
**TCP/TLS (servidor → cliente):** `inicio`, `partida`, `espera`, `eliminado`, `campeon`, `fin`, `estadisticas`.

**UDP (todo datagrama lleva `usuario` y `token`):**
| Tipo | Dirección | Campos | Respuesta |
|---|---|---|---|
| `registro` | cliente → servidor | `seq` | `ack{seq}` |
| `mov` | cliente → servidor | `seq, pieza, celda` | `ack{seq}`; reenvía al rival |
| `mov` | servidor → rival | `de, pieza, celda, ronda, fseq` | rival responde `ack{ronda,fseq}` |
| `estado` | monitor → servidor | `seq` (solo ADMIN) | `estado{seq, jugadores, torneoEnCurso, ronda, juego, partidasPendientes}` |

## 3. Secuencias
### 3.1 Login por TLS y token UDP
```mermaid
sequenceDiagram
  participant C as Cliente
  participant S as Servidor
  participant DB as PostgreSQL
  C->>S: Handshake TLS 1.3 (certificado del servidor, verificado con truststore)
  C->>S: {"tipo":"login", usuario, contrasenia}
  S->>DB: SELECT ... WHERE username=? (PBKDF2)
  DB-->>S: id, rol
  S-->>C: {"estado":"ok","rol","token"}
  C->>S: UDP registro{usuario, token, seq}
  S-->>C: UDP ack{seq}
```
### 3.2 Movimiento por UDP con confirmación (tolerante a pérdidas)
```mermaid
sequenceDiagram
  participant A as Jugador A
  participant S as Servidor
  participant B as Jugador B
  A->>S: mov{seq=n,pieza,celda,token}
  Note over A: sin ack en udp.timeoutMs → reintenta (hasta udp.reintentos)
  S-->>A: ack{n}
  Note over S: si seq ≤ último → duplicado: solo ack
  S->>B: mov{de=A,ronda,fseq=k,pieza,celda}
  Note over S: reintenta hasta recibir ack del rival
  B-->>S: ack{ronda,fseq=k}
  Note over B: fseq < esperado → duplicado; fseq > esperado → espera; aplica en orden
```
### 3.3 Multicast
```mermaid
sequenceDiagram
  participant S as Servidor
  participant G as Grupo 228.5.6.7:9877
  participant C as Clientes / Monitor
  C->>G: joinGroup(grupo, interfaz)
  S->>G: datagrama con el anuncio (TTL=multicast.ttl)
  G-->>C: entrega a todos los suscritos
  C->>G: leaveGroup (al cerrar la ventana)
```
### 3.4 Telemetría del Monitor (UDP con timeout y reintento)
```mermaid
sequenceDiagram
  participant M as Monitor
  participant S as Servidor
  loop cada 2 s
    M->>S: estado{seq, token}
    alt llega respuesta antes de udp.timeoutMs
      S-->>M: estado{...}
    else SocketTimeoutException
      M->>S: estado{seq} (reintento, máx. udp.reintentos)
    end
  end
```

## 4. Base de datos (PostgreSQL)
```mermaid
erDiagram
  usuarios ||--o{ partida_jugadores : participa
  partidas ||--|{ partida_jugadores : tiene
  torneos ||--o{ partidas : contiene
  usuarios ||--o{ torneos : "campeón"
  usuarios { int id_usuario PK
             string username UK
             string password_hash
             string rol
             bool en_linea }
  torneos { int id_torneo PK
            string nombre
            string tipo_juego
            int num_jugadores
            string estado
            int id_campeon FK }
  partidas { int id_partida PK
             string codigo_sala UK
             int id_torneo FK
             int ronda
             string estado
             int id_ganador FK
             string motivo_fin }
  partida_jugadores { int id_partida PK
                      int id_usuario PK
                      int puntaje
                      string resultado }
```
(Esquema según `BDTorneos.sql` final del proyecto; las estadísticas salen de la vista `vista_estadisticas_jugadores`.)

**Transacciones:** `crearPartidaConJugadores` (partida + 2 jugadores) y `finalizarPartida` (resultado de la
partida + puntajes) usan `setAutoCommit(false)`, `commit` y `rollback` ante cualquier `SQLException`.

## 5. Manejo de errores de red
| Situación | Dónde | Tratamiento |
|---|---|---|
| Certificado no confiable / protocolo no permitido | cliente, monitor, servidor | `SSLException` → mensaje "Fallo de seguridad TLS"; el servidor lo registra |
| Servidor sin respuesta | cliente | `connect(timeout)` y `setSoTimeout` → `SocketTimeoutException` → mensaje al usuario |
| Cliente que no hace login | servidor | `setSoTimeout` previo al login → se libera el hilo |
| Datagrama perdido | UDP | ack + reintentos; si se agotan, aviso en pantalla |
| Datagrama duplicado / desordenado | UDP | `seq`/`fseq`: se confirma, se descarta o se ordena |
| Datagrama sin token válido | servidor | se descarta y se registra |
| Caída de un jugador en partida | servidor | su rival avanza por desconexión |
| Caída de la BD | servidor | `GestorBD` devuelve valor de error y el servidor sigue funcionando |
