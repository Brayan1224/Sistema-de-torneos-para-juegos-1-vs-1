/*Este es el servidor principal, se ocupa para todas las comunicaciones entre clientes
 * y el manejo de usuarios. Tiene una ventana donde aparecen los jugadores conectados,
 * un selector de juego, un botón para iniciar el torneo y una bitácora.
 *
 * Torneo: eliminación directa. Se empareja a los jugadores por rondas y en cada
 * partida gana el primero que presiona "¡Gané!" en su cliente. Si sobra un jugador
 * en una ronda (número impar) pasa directo a la siguiente. Termina cuando queda
 * un solo jugador: el campeón.
 *
 * Juegos: Damas y Ajedrez (se elige en la ventana antes de iniciar).
 *
 * Protocolos:
 *  - SSL/TLS (puerto 5000): registro, login, avisos del torneo, "¡Gané!" y estadísticas.
 *  - UDP unicast (puerto 9999): los movimientos de las piezas. Cada cliente se los manda
 *    al servidor y el servidor se los reenvía al rival de esa partida.
 *  - UDP multicast (grupo 228.5.6.7:9877): anuncios del torneo para todos los jugadores.
 *  - PostgreSQL (GestorBD): usuarios, torneos, partidas, resultados y estadísticas.*/


import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSocket;

public class Servidor extends JFrame {
    public static final int PUERTO = 5000;
    public static final int PUERTO_UDP = 9999;
    public static final String IP_GRUPO = "228.5.6.7";
    public static final int PUERTO_MULTICAST = 9877;


    //mínimo de jugadores conectados para poder iniciar (ponle 2 cuando ya no estés probando solo)
    public static final int MIN_JUGADORES = 2;

    //juegos que se pueden elegir
    private static final String[] JUEGOS = {"Damas", "Ajedrez"};

    //---- base de datos ----
    //Todo lo que se guarda en la BD se manda a este hilo para no frenar el torneo ni el candado;
    //al ser un solo hilo, las operaciones se hacen en el mismo orden en que se pidieron
    //(primero se crea el torneo, luego sus partidas, luego se guardan los resultados).
    private final ExecutorService hiloBD = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hilo-bd");
        t.setDaemon(true);
        return t;
    });
    //id de cada jugador con sesión abierta (id_usuario de la BD)
    private final Map<String, Integer> idsUsuarios = new ConcurrentHashMap<>();
    //id del torneo actual en la BD (-1 si no se pudo crear); lo asigna el hilo de la BD
    private volatile int idTorneoActual = -1;
    //la partida de la BD que corresponde a cada jugador que está jugando (los dos rivales apuntan a la misma)
    private final Map<String, PartidaBD> partidasActivas = new HashMap<>();

    private static class PartidaBD {
        volatile int id = -1; //lo asigna el hilo de la BD cuando la crea
    }

    //jugadores con la sesión abierta
    private final Map<String, PrintWriter> conectados = new ConcurrentHashMap<>();

    //dirección UDP desde donde escribe cada jugador (se aprende con sus paquetes)
    private final Map<String, SocketAddress> direccionesUDP = new ConcurrentHashMap<>();
    private volatile DatagramSocket socketUDP;

    //---- estado del torneo (todo se toca dentro de synchronized(conectados)) ----
    private boolean torneoEnCurso = false;
    private int ronda = 0;
    private String juegoActual = JUEGOS[0];
    //quién juega contra quién en las partidas que siguen sin resultado
    private final Map<String, String> rivales = new HashMap<>();
    //jugadores que ya ganaron su partida de la ronda actual (o pasaron directo)
    private final List<String> ganadoresRonda = new ArrayList<>();

    //elementos de la ventana
    private final DefaultListModel<String> modeloJugadores = new DefaultListModel<>();
    private final JList<String> listaJugadores = new JList<>(modeloJugadores);
    private final JLabel etiquetaEstado = new JLabel("Iniciando servidor...");
    private final JLabel etiquetaContador = new JLabel();
    private final JComboBox<String> comboJuego = new JComboBox<>(JUEGOS);
    private final JButton botonIniciar = new JButton("Iniciar torneo");
    private final JTextArea bitacora = new JTextArea(8, 30);

    public Servidor() {
        super("Servidor");

        //si el servidor se cerró mal la vez pasada, nadie puede seguir "en línea"
        hiloBD.execute(GestorBD::resetearEnLinea);

        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));

        //parte de arriba: título y estado del servidor
        JPanel arriba = new JPanel(new BorderLayout(0, 2));
        JLabel titulo = new JLabel("Sala de jugadores");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 22f));
        etiquetaEstado.setForeground(Color.GRAY);
        arriba.add(titulo, BorderLayout.NORTH);
        arriba.add(etiquetaEstado, BorderLayout.SOUTH);

        //centro: lista de jugadores conectados y bitácora del torneo
        JPanel centro = new JPanel(new BorderLayout(0, 6));
        centro.add(etiquetaContador, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(listaJugadores);
        scroll.setPreferredSize(new java.awt.Dimension(320, 140));
        centro.add(scroll, BorderLayout.CENTER);

        bitacora.setEditable(false);
        bitacora.setLineWrap(true);
        bitacora.setWrapStyleWord(true);
        JScrollPane scrollBitacora = new JScrollPane(bitacora);
        scrollBitacora.setPreferredSize(new java.awt.Dimension(320, 140));
        centro.add(scrollBitacora, BorderLayout.SOUTH);

        //abajo: selector de juego y botón para iniciar
        JPanel selectorJuego = new JPanel(new BorderLayout(8, 0));
        selectorJuego.add(new JLabel("Juego:"), BorderLayout.WEST);
        selectorJuego.add(comboJuego, BorderLayout.CENTER);

        botonIniciar.setFont(botonIniciar.getFont().deriveFont(Font.BOLD, 15f));
        botonIniciar.addActionListener(e -> iniciarTorneo());

        JPanel abajo = new JPanel(new BorderLayout(0, 8));
        abajo.add(selectorJuego, BorderLayout.NORTH);
        abajo.add(botonIniciar, BorderLayout.SOUTH);

        panel.add(arriba, BorderLayout.NORTH);
        panel.add(centro, BorderLayout.CENTER);
        panel.add(abajo, BorderLayout.SOUTH);

        actualizarContador();

        setContentPane(panel);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        pack();
        setLocationRelativeTo(null); //centrar la ventana

        //el servidor escucha en otros hilos para no congelar la ventana
        Thread hiloServidor = new Thread(this::escucharClientes);
        hiloServidor.start();

        Thread hiloUDP = new Thread(this::escucharUDP);
        hiloUDP.start();
    }

    //Acepta clientes mediante canal cifrado SSL/TLS
    private void escucharClientes() {
        System.out.println("SSL/TLS: Servidor encargado de la sesión y registro de los usuarios");

        // Configuración del KeyStore (igual que en PRServerSeguro)
        System.setProperty("javax.net.ssl.keyStore", "keystore.jks");
        System.setProperty("javax.net.ssl.keyStorePassword", "123456");

        try {
            SSLServerSocketFactory ssf = (SSLServerSocketFactory) SSLServerSocketFactory.getDefault();
            try (SSLServerSocket serverSocket = (SSLServerSocket) ssf.createServerSocket(PUERTO)) {
                System.out.println("SSL/TLS: Socket seguro creado en el puerto " + PUERTO);
                SwingUtilities.invokeLater(() -> etiquetaEstado.setText("Escuchando (SSL/TLS) en puerto " + PUERTO));

                while (true) {
                    SSLSocket clientSocket = (SSLSocket) serverSocket.accept();
                    Thread hilo = new Thread(new ManejadorCliente(clientSocket));
                    hilo.start();
                }
            }
        } catch (IOException e) {
            System.err.println("SSL/TLS: Error del servidor: " + e.getMessage());
            System.err.println("Verifica que exista el archivo keystore.jks en la raíz del proyecto.");
            SwingUtilities.invokeLater(() -> etiquetaEstado.setText("Error SSL: " + e.getMessage()));
        }
    }

    // ------------------------------------------------------------------
    //  UDP: movimientos de las piezas
    // ------------------------------------------------------------------

    //Recibe los datagramas de todos los clientes y se los reenvía a su rival
    private void escucharUDP() {
        System.out.println("UDP: Servidor encargado de los movimientos");

        try (DatagramSocket socket = new DatagramSocket(PUERTO_UDP)) {
            socketUDP = socket;
            System.out.println("UDP: Socket creado en el puerto " + PUERTO_UDP);

            byte[] buffer = new byte[1024];
            while (true) {
                DatagramPacket datagrama = new DatagramPacket(buffer, buffer.length);
                socket.receive(datagrama);

                String texto = new String(datagrama.getData(), 0, datagrama.getLength(),
                        StandardCharsets.UTF_8);
                procesarUDP(texto, datagrama.getSocketAddress());
            }
        } catch (IOException e) {
            System.err.println("UDP: Error del servidor: " + e.getMessage());
            //avisar también en la ventana, porque sin UDP no se verían los movimientos
            registrar("ERROR UDP en el puerto " + PUERTO_UDP + ": " + e.getMessage()
                    + " (¿hay otro Servidor abierto o algo usando ese puerto?)");
        } finally {
            socketUDP = null;
        }
    }

    //Mensajes UDP: "registro" (solo avisa su dirección) y "mov" (movimiento de una pieza)
    private void procesarUDP(String texto, SocketAddress origen) {
        try {
            JsonObject datos = JsonParser.parseString(texto).getAsJsonObject();
            String tipo = datos.get("tipo").getAsString();
            String usuario = datos.get("usuario").getAsString();

            //solo se atiende a jugadores con la sesión abierta
            if (!conectados.containsKey(usuario)) {
                return;
            }
            direccionesUDP.put(usuario, origen);

            if (tipo.equals("mov")) {
                String rival;
                synchronized (conectados) {
                    rival = rivales.get(usuario);
                }
                if (rival != null) {
                    //se reenvía tal cual al rival de esa partida
                    enviarUDP(texto, direccionesUDP.get(rival));
                }
            }
        } catch (RuntimeException e) {
            //JSON inválido o faltaron campos: se ignora el datagrama
            System.err.println("UDP: Datagrama inválido desde " + origen);
        }
    }

    private void enviarUDP(String texto, SocketAddress destino) {
        DatagramSocket socket = socketUDP;
        if (socket == null || destino == null) {
            return;
        }
        byte[] datos = texto.getBytes(StandardCharsets.UTF_8);
        try {
            socket.send(new DatagramPacket(datos, datos.length, destino));
        } catch (IOException e) {
            System.err.println("UDP: No se pudo reenviar: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    //  Torneo
    // ------------------------------------------------------------------

    //Arma un mensaje JSON sencillo para los clientes
    private JsonObject mensaje(String tipo, String texto) {
        JsonObject m = new JsonObject();
        m.addProperty("tipo", tipo);
        m.addProperty("mensaje", texto);
        return m;
    }

    //Manda un mensaje a un jugador (si sigue conectado)
    private void enviar(String usuario, JsonObject m) {
        PrintWriter out = conectados.get(usuario);
        if (out != null) {
            out.println(m.toString());
        }
    }

    //Escribe en la consola, en la etiqueta de estado, en la bitácora y lo envía por Multicast
    private void registrar(String texto) {
        System.out.println("TORNEO: " + texto);
        SwingUtilities.invokeLater(() -> {
            etiquetaEstado.setText(texto);
            bitacora.append(texto + "\n");
            bitacora.setCaretPosition(bitacora.getDocument().getLength());
        });

        if (!texto.startsWith("ERROR UDP")) {
            difundirMulticast(texto);
        }
    }

    //Solo para la ventana y la consola del servidor (no se anuncia a los jugadores)
    private void registrarLocal(String texto) {
        System.out.println(texto);
        SwingUtilities.invokeLater(() -> {
            bitacora.append(texto + "\n");
            bitacora.setCaretPosition(bitacora.getDocument().getLength());
        });
    }

    //Envía un datagrama al grupo Multicast (mismo formato que PR_MulticastServer)
    private void difundirMulticast(String anuncio) {
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress grupo = InetAddress.getByName(IP_GRUPO);
            byte[] buffer = anuncio.getBytes(StandardCharsets.UTF_8);

            DatagramPacket paquete = new DatagramPacket(buffer, buffer.length, grupo, PUERTO_MULTICAST);
            socket.send(paquete);
        } catch (IOException e) {
            System.err.println("MULTICAST: Error al enviar anuncio: " + e.getMessage());
        }
    }

    //Botón "Iniciar torneo": toma a todos los conectados y arranca la ronda 1
    private void iniciarTorneo() {
        synchronized (conectados) {
            if (torneoEnCurso || conectados.size() < MIN_JUGADORES) {
                return;
            }

            List<String> participantes = new ArrayList<>(conectados.keySet());
            Collections.shuffle(participantes); //emparejamiento al azar

            torneoEnCurso = true;
            ronda = 0;
            juegoActual = (String) comboJuego.getSelectedItem();

            for (String jugador : participantes) {
                JsonObject aviso = mensaje("inicio", "¡El torneo ha comenzado! Juego: " + juegoActual);
                aviso.addProperty("juego", juegoActual);
                enviar(jugador, aviso);
            }
            registrar("Torneo de " + juegoActual + " iniciado con " + participantes.size() + " jugadores");

            //guardar el torneo en la BD
            final String nombreTorneo = "Torneo de " + juegoActual + " "
                    + new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date());
            final String tipoJuegoBD = juegoActual.toUpperCase(Locale.ROOT); //DAMAS o AJEDREZ
            final int totalJugadores = participantes.size();
            idTorneoActual = -1;
            hiloBD.execute(() -> idTorneoActual = GestorBD.crearTorneo(nombreTorneo, tipoJuegoBD, totalJugadores));

            iniciarRonda(participantes);
        }
        actualizarContador(); //el botón se bloquea mientras dura el torneo
    }

    //Empareja a los jugadores y les avisa contra quién les toca (se llama con el candado puesto)
    private void iniciarRonda(List<String> jugadores) {
        ronda++;
        ganadoresRonda.clear();
        rivales.clear();

        if (jugadores.isEmpty()) {
            terminarTorneoSinCampeon();
            return;
        }
        if (jugadores.size() == 1) {
            declararCampeon(jugadores.get(0));
            return;
        }

        registrar("--- Ronda " + ronda + " (" + jugadores.size() + " jugadores) ---");

        for (int i = 0; i + 1 < jugadores.size(); i += 2) {
            String a = jugadores.get(i);
            String b = jugadores.get(i + 1);
            rivales.put(a, b);
            rivales.put(b, a);
            enviarPartida(a, b, 0); //el primero juega con el lado 0 (blancas)
            enviarPartida(b, a, 1); //el segundo con el lado 1 (negras)
            registrar("Ronda " + ronda + ": " + a + " vs " + b);
            crearPartidaBD(a, b, ronda, i / 2 + 1);
        }

        //si son impares, el último pasa directo a la siguiente ronda
        if (jugadores.size() % 2 == 1) {
            String libre = jugadores.get(jugadores.size() - 1);
            ganadoresRonda.add(libre);
            enviar(libre, mensaje("espera",
                    "Ronda " + ronda + ": pasas directo a la siguiente ronda. Espera a los demás..."));
            registrar("Ronda " + ronda + ": " + libre + " pasa directo");
        }
    }

    private void enviarPartida(String jugador, String rival, int lado) {
        JsonObject m = mensaje("partida",
                "Ronda " + ronda + ": te toca contra " + rival + " (" + juegoActual + ")");
        m.addProperty("ronda", ronda);
        m.addProperty("rival", rival);
        m.addProperty("juego", juegoActual);
        m.addProperty("lado", lado);
        enviar(jugador, m);
    }

    //Un jugador presionó "¡Gané!" (gana el primero que lo presione en cada partida)
    private void registrarVictoria(String usuario) {
        synchronized (conectados) {
            if (!torneoEnCurso) {
                return;
            }
            String rival = rivales.remove(usuario);
            if (rival == null) {
                return; //no tenía partida pendiente (o su rival ya había ganado)
            }
            rivales.remove(rival);
            ganadoresRonda.add(usuario);
            guardarResultadoBD(usuario, rival, "VICTORIA");

            enviar(rival, mensaje("eliminado", "Quedaste eliminado: " + usuario + " ganó la partida"));
            enviar(usuario, mensaje("espera", "¡Ganaste la partida! Espera a que terminen los demás..."));
            registrar("Ronda " + ronda + ": ganó " + usuario + " (eliminado: " + rival + ")");

            revisarRonda();
        }
    }

    //Si ya no quedan partidas pendientes, pasa a la siguiente ronda (se llama con el candado puesto)
    private void revisarRonda() {
        if (rivales.isEmpty()) {
            iniciarRonda(new ArrayList<>(ganadoresRonda));
        }
    }

    //Si alguien se desconecta en pleno torneo no se debe trabar (se llama con el candado puesto)
    private void manejarDesconexion(String usuario) {
        if (!torneoEnCurso) {
            return;
        }
        String rival = rivales.remove(usuario);
        if (rival != null) {
            //estaba en una partida: su rival gana por default
            rivales.remove(rival);
            ganadoresRonda.add(rival);
            guardarResultadoBD(rival, usuario, "DESCONEXION");
            enviar(rival, mensaje("espera", usuario + " se desconectó, avanzas. Espera a los demás..."));
            registrar("Ronda " + ronda + ": " + usuario + " se desconectó, avanza " + rival);
            revisarRonda();
        } else if (ganadoresRonda.remove(usuario)) {
            //ya había ganado y estaba esperando
            registrar(usuario + " se desconectó esperando la siguiente ronda");
            revisarRonda();
        }
    }

    private void declararCampeon(String campeon) {
        finalizarTorneoBD(campeon);
        enviar(campeon, mensaje("campeon", "¡Eres el campeón del torneo! 🏆"));
        for (String otro : conectados.keySet()) {
            if (!otro.equals(campeon)) {
                enviar(otro, mensaje("fin", "El torneo terminó. El campeón es " + campeon));
            }
        }
        registrar("¡CAMPEÓN: " + campeon + "!");
        terminarTorneo();
    }

    private void terminarTorneoSinCampeon() {
        finalizarTorneoBD(null);
        registrar("El torneo terminó sin campeón (todos se desconectaron)");
        terminarTorneo();
    }

    private void terminarTorneo() {
        torneoEnCurso = false;
        rivales.clear();
        ganadoresRonda.clear();
        partidasActivas.clear();
        SwingUtilities.invokeLater(this::actualizarContador);
    }

    // ------------------------------------------------------------------
    //  Base de datos (siempre en el hilo hiloBD)
    // ------------------------------------------------------------------

    //Crea en la BD la partida de un duelo y registra a sus dos jugadores (se llama con el candado puesto)
    private void crearPartidaBD(String a, String b, int rondaActual, int numero) {
        final PartidaBD partida = new PartidaBD();
        partidasActivas.put(a, partida);
        partidasActivas.put(b, partida);

        final Integer idA = idsUsuarios.get(a);
        final Integer idB = idsUsuarios.get(b);
        hiloBD.execute(() -> {
            int idTorneo = idTorneoActual; //ya lo asignó la tarea que creó el torneo
            if (idTorneo < 0 || idA == null || idB == null) {
                return; //la BD falló antes: el torneo sigue, pero sin guardarse
            }
            String codigo = "T" + idTorneo + "-R" + rondaActual + "-" + numero;
            partida.id = GestorBD.crearPartida(codigo, idTorneo, rondaActual);
            if (partida.id > 0) {
                GestorBD.unirJugadoresPartida(partida.id, idA, idB);
            }
        });
    }

    //Guarda quién ganó la partida (se llama con el candado puesto)
    private void guardarResultadoBD(String ganador, String perdedor, String motivo) {
        final PartidaBD partida = partidasActivas.remove(ganador);
        partidasActivas.remove(perdedor);
        final Integer idGanador = idsUsuarios.get(ganador);
        final Integer idPerdedor = idsUsuarios.get(perdedor);
        if (partida == null || idGanador == null || idPerdedor == null) {
            return;
        }
        hiloBD.execute(() -> {
            if (partida.id > 0) {
                GestorBD.finalizarPartida(partida.id, idGanador, idPerdedor, 1, 0, motivo);
            }
        });
    }

    //Cierra el torneo en la BD (campeon == null si se canceló)
    private void finalizarTorneoBD(String campeon) {
        final Integer idCampeon = (campeon == null) ? null : idsUsuarios.get(campeon);
        hiloBD.execute(() -> {
            int idTorneo = idTorneoActual;
            if (idTorneo > 0) {
                GestorBD.finalizarTorneo(idTorneo, idCampeon);
            }
        });
    }

    //Le manda al jugador la tabla de estadísticas de la BD
    private void enviarEstadisticas(PrintWriter out) {
        List<String[]> filas = GestorBD.obtenerEstadisticas();
        if (filas == null) {
            out.println(mensaje("estadisticas", "No se pudieron consultar las estadísticas").toString());
            return;
        }

        JsonObject m = mensaje("estadisticas", "Estadísticas de los jugadores");
        JsonArray columnas = new JsonArray();
        for (String c : new String[]{"Jugador", "Partidas", "Victorias", "Derrotas", "Puntos", "Torneos ganados"}) {
            columnas.add(c);
        }
        JsonArray datos = new JsonArray();
        for (String[] fila : filas) {
            JsonArray f = new JsonArray();
            for (String valor : fila) {
                f.add(valor);
            }
            datos.add(f);
        }
        m.add("columnas", columnas);
        m.add("filas", datos);
        out.println(m.toString());
    }

    // ------------------------------------------------------------------
    //  Lista de jugadores en la ventana
    // ------------------------------------------------------------------

    //Actualizan la lista de la ventana (siempre desde el hilo de Swing)
    private void jugadorEntro(String usuario) {
        SwingUtilities.invokeLater(() -> {
            modeloJugadores.addElement(usuario);
            actualizarContador();
        });
    }

    private void jugadorSalio(String usuario) {
        SwingUtilities.invokeLater(() -> {
            modeloJugadores.removeElement(usuario);
            actualizarContador();
        });
    }

    //Muestra cuántos hay y deja presionar "Iniciar" solo si ya son suficientes y no hay torneo activo
    //(siempre se llama desde el hilo de Swing)
    private void actualizarContador() {
        int total = modeloJugadores.size();
        boolean enCurso;
        synchronized (conectados) {
            enCurso = torneoEnCurso;
        }
        etiquetaContador.setText("Jugadores conectados: " + total
                + (enCurso ? "  (torneo en curso)" : ""));
        botonIniciar.setEnabled(!enCurso && total >= MIN_JUGADORES);
        comboJuego.setEnabled(!enCurso); //no se cambia de juego a la mitad del torneo
    }

    //Se encarga de atender a un solo cliente
    private class ManejadorCliente implements Runnable {
        private final Socket clientSocket;

        public ManejadorCliente(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        @Override
        public void run() {
            String clientIP = clientSocket.getInetAddress().getHostAddress();
            System.out.println("TCP: Cliente conectado desde la IP " + clientIP);

            String usuarioSesion = null;
            Integer idUsuarioSesion = null;

            try (
                    Socket socket = clientSocket;
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream())
                    );
                    PrintWriter out = new PrintWriter(socket.getOutputStream(), true)
            ) {
                // Ciclo previo a iniciar sesión: atiende "registro" y "login" en JSON
                String peticion;
                while (usuarioSesion == null && (peticion = in.readLine()) != null) {
                    System.out.println("TCP: Cliente " + clientIP + " mandó " + peticion);
                    JsonObject respuesta = new JsonObject();

                    try {
                        JsonObject datos = JsonParser.parseString(peticion).getAsJsonObject();
                        // Si Cliente.java aún no envía "tipo" en el login, asume "login" por defecto
                        String tipo = datos.has("tipo") ? datos.get("tipo").getAsString() : "login";

                        // --- CASO 1: REGISTRO DE NUEVO USUARIO ---
                        if ("registro".equals(tipo)) {
                            String usuario = datos.get("usuario").getAsString().trim();
                            String contrasenia = datos.get("contrasenia").getAsString();
                            String rol = datos.has("rol") ? datos.get("rol").getAsString() : "JUGADOR";

                            String resultadoBD = GestorBD.registrarUsuarioDetallado(usuario, contrasenia, rol);

                            if ("OK".equals(resultadoBD)) {
                                respuesta.addProperty("estado", "ok");
                                respuesta.addProperty("mensaje", "Cuenta creada correctamente");
                            } else if ("INVALIDO".equals(resultadoBD)) {
                                respuesta.addProperty("estado", "error");
                                respuesta.addProperty("mensaje", "Datos de registro inválidos");
                            } else if ("DUPLICADO".equals(resultadoBD)) {
                                respuesta.addProperty("estado", "error");
                                respuesta.addProperty("mensaje", "Ese nombre de usuario ya está en uso");
                            } else {
                                respuesta.addProperty("estado", "error");
                                respuesta.addProperty("mensaje", "Error al registrar usuario en la BD");
                            }
                            out.println(respuesta.toString());
                            continue; // Permanece a la espera por si ahora intenta iniciar sesión
                        }

                        // --- CASO 2: INICIO DE SESIÓN (VALIDANDO CONTRA POSTGRESQL) ---
                        String usuario = datos.get("usuario").getAsString().trim();
                        String contrasenia = datos.get("contrasenia").getAsString();

                        String sesionBD = GestorBD.validarCredenciales(usuario, contrasenia);

                        synchronized (conectados) {
                            if (GestorBD.ERROR_BD.equals(sesionBD)) {
                                respuesta.addProperty("estado", "error");
                                respuesta.addProperty("mensaje", "No se pudo consultar la base de datos");
                            } else if (sesionBD == null) {
                                respuesta.addProperty("estado", "error");
                                respuesta.addProperty("mensaje", "Usuario o contraseña incorrectos");
                            } else if (conectados.containsKey(usuario)) {
                                respuesta.addProperty("estado", "error");
                                respuesta.addProperty("mensaje", "Ese usuario ya tiene la sesión abierta");
                            } else {
                                String[] partes = sesionBD.split(":");
                                final int idNuevo = Integer.parseInt(partes[0]);
                                idUsuarioSesion = idNuevo;
                                String rol = partes[1];
                                idsUsuarios.put(usuario, idNuevo);
                                hiloBD.execute(() -> GestorBD.marcarEnLinea(idNuevo, true));

                                respuesta.addProperty("estado", "ok");
                                respuesta.addProperty("mensaje", "Sesión iniciada correctamente");
                                respuesta.addProperty("rol", rol);
                                conectados.put(usuario, out);
                                usuarioSesion = usuario;
                            }
                            out.println(respuesta.toString());

                            if (usuarioSesion != null && torneoEnCurso) {
                                out.println(mensaje("espera",
                                        "Hay un torneo en curso, espera al siguiente").toString());
                            }
                        }
                    } catch (JsonSyntaxException | IllegalStateException | NullPointerException e) {
                        respuesta.addProperty("estado", "error");
                        respuesta.addProperty("mensaje", "Petición inválida");
                        out.println(respuesta.toString());
                    }
                }

                // --- SESIÓN ACTIVA: ESCUCHA ACCIONES DEL JUEGO ---
                if (usuarioSesion != null) {
                    jugadorEntro(usuarioSesion);

                    String linea;
                    while ((linea = in.readLine()) != null) {
                        try {
                            JsonObject msg = JsonParser.parseString(linea).getAsJsonObject();
                            String tipo = msg.get("tipo").getAsString();
                            if (tipo.equals("gane")) {
                                registrarVictoria(usuarioSesion);
                            } else if (tipo.equals("estadisticas")) {
                                enviarEstadisticas(out);
                            }
                        } catch (JsonSyntaxException | IllegalStateException | NullPointerException e) {
                            System.err.println("TCP: Mensaje inválido de " + usuarioSesion);
                        }
                    }
                }
            } catch (IOException e) {
                System.err.println("TCP: Error con el cliente " + clientIP + ": " + e.getMessage());
            } finally {
                if (usuarioSesion != null) {
                    synchronized (conectados) {
                        conectados.remove(usuarioSesion);
                        manejarDesconexion(usuarioSesion);
                    }
                    if (idUsuarioSesion != null) {
                        final int idSalio = idUsuarioSesion;
                        hiloBD.execute(() -> GestorBD.marcarEnLinea(idSalio, false));
                    }
                    idsUsuarios.remove(usuarioSesion);
                    direccionesUDP.remove(usuarioSesion);
                    jugadorSalio(usuarioSesion);
                }
            }
            System.out.println("TCP: Cliente " + clientIP + " desconectado");
        }
    }

    public static void main (String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            //si falla se queda con el aspecto por defecto de Java
        }

        //las ventanas se crean en el hilo de Swing
        SwingUtilities.invokeLater(() -> new Servidor().setVisible(true));
    }
}