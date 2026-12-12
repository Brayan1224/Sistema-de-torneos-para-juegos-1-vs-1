# Sistema de Torneos (Damas / Ajedrez) — Proyecto Final PR

Aplicación cliente-servidor distribuida en Java con **TCP + SSL/TLS**, **UDP unicast**, **UDP multicast**,
**PostgreSQL** y concurrencia con hilos/pools. Torneos de eliminación directa entre jugadores conectados.

## Qué usa cada tecnología

| Canal | Puerto | Para qué | Detalle |
|---|---|---|---|
| **TCP + TLS 1.3** (`SSLServerSocket`/`SSLSocket`) | 5000 | registro, login, avisos del torneo, "¡Gané!", estadísticas | JKS keystore/truststore, cipher suites AES-GCM, verificación de host, UTF-8 |
| **UDP unicast** (`DatagramSocket`) | 9999 | movimientos de piezas y telemetría del monitor | `seq` + **ack + reintentos**, `setSoTimeout`, `setLength`, duplicados descartados, orden garantizado, **token** de autenticación |
| **UDP multicast** (`MulticastSocket`) | 228.5.6.7:9877 | anuncios globales del torneo | `joinGroup`/`leaveGroup`, TTL e interfaz configurables |
| **PostgreSQL** (JDBC) | 5433 | usuarios, torneos, partidas, estadísticas | `PreparedStatement`, transacciones con `commit`/`rollback`, PBKDF2 para contraseñas |

**Dos tipos de cliente distintos:** `Cliente` (jugador, con tablero) y `Monitor` (administración: telemetría UDP,
anuncios multicast y estadísticas; solo cuentas con rol **ADMIN**).

## Requisitos
- **JDK 21 o superior** (`java -version`, `javac -version`)
- **PostgreSQL** (por defecto en `localhost:5433`, base `competenciatorneos`)
- Librerías (ya incluidas en `lib/`): Gson 2.10.1, PostgreSQL JDBC 42.7.2

## Estructura
```
src/        código fuente (Servidor, Cliente, Monitor, Config, SeguridadTLS, GestorBD, tableros...)
config/     red.properties (puertos, hosts, TLS, tiempos, BD), keystore.jks, truststore.jks, servidor.crt
scripts/    compilar / servidor / cliente / monitor / generar_certificados / probar  (.sh y .bat)
lib/        gson y driver JDBC de PostgreSQL
test/       PruebaIntegral.java (prueba automática de extremo a extremo)
doc/        DISENO.md (arquitectura, secuencias, protocolo, BD) y evidencias/ (logs de pruebas)
pom.xml     alternativa con Maven (el código está en src/)
```

## 1. Base de datos
1. Crea el esquema ejecutando tu script `BDTorneos.sql` (colócalo en `scripts/`):
   ```
   psql -p 5433 -U postgres -f scripts/BDTorneos.sql
   ```
2. Si tu PostgreSQL usa otro puerto, usuario o contraseña, edita `bd.*` en `config/red.properties`
   **o** usa variables de entorno: `BD_URL`, `BD_USUARIO`, `BD_PASSWORD`.

## 2. Compilar
```
Linux/macOS:  bash scripts/compilar.sh
Windows:      scripts\compilar.bat
```
(Con Maven: `mvn compile`.)

## 3. Orden de arranque (¡el servidor SIEMPRE primero!)
| Paso | Linux/macOS | Windows |
|---|---|---|
| 1. Servidor | `bash scripts/servidor.sh` | `scripts\servidor.bat` |
| 2. Jugadores (≥ 2, una ventana cada uno) | `bash scripts/cliente.sh` | `scripts\cliente.bat` |
| 3. Monitor (opcional) | `bash scripts/monitor.sh` | `scripts\monitor.bat` |

Todos se ejecutan desde cualquier carpeta; usan `config/` y `lib/` de la raíz del proyecto.

### Uso
1. En el **Cliente**, "Crear cuenta" y registra al menos 2 jugadores (rol JUGADOR) y inicia sesión con cada uno.
2. Para una cuenta **ADMIN** (necesaria para el Monitor) elige rol ADMIN; el programa pide el
   *código de administrador* (por defecto `ADMIN-2026`, cámbialo en `admin.codigo`).
3. En el **Servidor** elige el juego y pulsa **Iniciar torneo** (se habilita con ≥ 2 jugadores).
4. Cada pareja juega en su tablero; el primero que pulse **¡Gané!** avanza. Al quedar uno, es el campeón.
5. El **Monitor** (login con cuenta ADMIN) muestra jugadores, ronda, juego y enlace UDP cada 2 s,
   los anuncios por multicast y las estadísticas.

## 4. Varias computadoras
1. En el servidor: `bash scripts/generar_certificados.sh 192.168.1.20` (IP real del servidor, para que el
   certificado sea válido para esa IP).
2. En cada cliente copia el proyecto con **solo** `config/truststore.jks` y `config/red.properties`
   (no copies `keystore.jks`: contiene la clave privada) y pon `servidor.host=192.168.1.20`.
3. Abre en el firewall del servidor: TCP 5000 y UDP 9999. Multicast: ajusta `multicast.interfaz`
   (`bash scripts/interfaces.sh` lista los nombres) y `multicast.ttl` si hay routers entre equipos.
4. Si solo quieres probar sin regenerar el certificado: `tls.verificarHost=false` (no recomendado).

## 5. Configuración (`config/red.properties`)
Cada clave puede sobreescribirse con variable de entorno (mayúsculas y `_`: `servidor.host` → `SERVIDOR_HOST`)
o con `-Dclave=valor`. Claves principales: `servidor.host`, `puerto.tls`, `puerto.udp`, `multicast.*`,
`tls.*`, `udp.timeoutMs`, `udp.reintentos`, `pool.hilos`, `bd.*`, `admin.codigo`.

## 6. Pruebas
**Automática** (servidor + 2 clientes + monitor reales, BD real, 30 % de pérdida UDP simulada):
```
bash scripts/probar.sh 0.3        # en Linux sin pantalla usa xvfb-run automáticamente
```
Verifica: registro, rechazo de ADMIN sin código, login incorrecto, monitor solo para ADMIN, TLS 1.2 rechazado,
certificado no confiable rechazado, UDP con token falso ignorado, 8 movimientos recibidos completos y en orden
pese a la pérdida, telemetría y multicast en el monitor, y torneo/partidas guardados en la BD.
El log de una corrida está en `doc/evidencias/`.

**Manuales** (para capturas del documento):
| Caso | Cómo | Resultado esperado |
|---|---|---|
| Cifrado TLS | Wireshark en `lo`/interfaz, filtro `tcp.port==5000` | Solo "Application Data" cifrado, sin JSON legible |
| UDP sin cifrar | filtro `udp.port==9999` | JSON de movimientos con `seq`/`ack` |
| Multicast | filtro `ip.dst==228.5.6.7` | Anuncios del torneo a todos a la vez |
| Pérdida de datagramas | poner `udp.perdidaSimulada=0.3` y jugar | los movimientos llegan igual (ver "sin ack... intento n" en consola) |
| Certificado inválido | cambiar `truststore.jks` por otro | cliente: "Fallo de seguridad TLS" |
| Servidor caído | cerrar el servidor | clientes: "Se perdió la conexión" / "No se pudo conectar" |
| Desconexión en partida | cerrar un cliente a mitad de ronda | su rival avanza por abandono |
| Concurrencia | 6+ clientes a la vez | el servidor atiende a todos sin congelarse |

## 7. Seguridad (resumen)
- Canal de autenticación/control: TLS 1.3, AES-GCM; el cliente solo confía en el certificado del servidor (truststore).
- Contraseñas: PBKDF2-HMAC-SHA256 con sal aleatoria (120 000 iteraciones), comparación en tiempo constante.
- UDP no es cifrado (es tráfico de baja latencia), pero **cada datagrama se autentica con un token secreto** entregado por TLS
  y el cliente solo acepta datagramas que vengan del servidor.
- Autorización: el Monitor y la telemetría `estado` exigen rol ADMIN; las cuentas ADMIN exigen `admin.codigo`.
- Consultas SQL siempre parametrizadas. Los `.jks` del repositorio son **de prueba**; regenera con `scripts/generar_certificados.*`.

Más detalle (diagramas y protocolo): `doc/DISENO.md`.
