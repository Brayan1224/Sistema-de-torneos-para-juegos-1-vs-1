/*Versión con ventana del cliente, los jugadores la usan para registrarse, iniciar sesión
 * y participar en el torneo. Se conecta al Servidor por SSL/TLS.
 * Cuando le toca una partida se abre el tablero del juego elegido por el servidor
 * (damas o ajedrez); los movimientos se mandan por UDP (pasan por el servidor, que se los
 * reenvía al rival) y el jugador tiene un botón "¡Gané!" para avisar al servidor que ganó.
 * Los anuncios del torneo llegan por UDP multicast y las estadísticas se piden al servidor.*/

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import com.google.gson.JsonArray;
import java.net.MulticastSocket;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import java.io.OutputStreamWriter;
import java.net.NetworkInterface;
import java.net.SocketAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class Cliente extends JFrame {
    //todo sale de config/red.properties (ver Config)
    private static final String HOST_SERVIDOR = Config.HOST;
    private static final int PUERTO_SERVIDOR = Config.PUERTO_TLS;
    private static final int PUERTO_UDP_SERVIDOR = Config.PUERTO_UDP;
    private static final String IP_GRUPO = Config.GRUPO_MULTICAST;
    private static final int PUERTO_MULTICAST = Config.PUERTO_MULTICAST;

    private final JTextField campoUsuario = new JTextField(18);
    private final JPasswordField campoContrasenia = new JPasswordField(18);
    private final JButton botonLogin = new JButton("Iniciar sesión");
    private final JButton botonIrRegistro = new JButton("Crear cuenta");
    private final JLabel etiquetaResultado = new JLabel(" ", SwingConstants.CENTER);
    private RegistroFrame regFrame;

    //elementos de la sala de espera (se crean cuando el login sale bien)
    private JLabel etiquetaSala;
    private JTextArea bitacoraTorneo;
    private JButton botonGane;
    private MulticastSocket msocket;

    private String miUsuario;

    //la conexión TCP se queda abierta después del login para hablar con el servidor
    private Socket socket;
    private BufferedReader entrada;
    private PrintWriter salida;

    //UDP: movimientos de las piezas
    private DatagramSocket socketUDP;
    private InetAddress direccionServidor;

    //tablero de la partida actual (null si no está jugando)
    private TableroJuego tablero; //TableroDamas o TableroAjedrez según el juego
    private JFrame ventanaTablero;
    private JButton botonGaneTablero; //el mismo "¡Gané!", pero dentro de la ventana del tablero
    //movimientos del rival que llegaron antes de que se abriera el tablero
    private final List<int[]> movimientosPendientes = new ArrayList<>();

    public Cliente() {
        super("Entrar a la sala");

        //al cerrar la ventana se sale ordenadamente del grupo multicast y se cierran los sockets
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                cerrarRecursos();
            }
        });

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));

        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(4, 0, 4, 0);

        JLabel titulo = new JLabel("Entrar a la sala");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 22f));
        c.gridy = 0;
        c.insets = new Insets(0, 0, 4, 0);
        panel.add(titulo, c);

        JLabel subtitulo = new JLabel("Inicia sesión para emparejarte con otros jugadores");
        subtitulo.setForeground(Color.GRAY);
        c.gridy = 1;
        c.insets = new Insets(0, 0, 16, 0);
        panel.add(subtitulo, c);

        c.insets = new Insets(4, 0, 4, 0);
        c.gridy = 2;
        panel.add(new JLabel("Usuario"), c);
        c.gridy = 3;
        panel.add(campoUsuario, c);
        c.gridy = 4;
        panel.add(new JLabel("Contraseña"), c);
        c.gridy = 5;
        panel.add(campoContrasenia, c);

        c.gridy = 6;
        c.insets = new Insets(16, 0, 4, 0);
        panel.add(botonLogin, c);

        c.gridy = 7;
        c.insets = new Insets(4, 0, 4, 0);
        panel.add(botonIrRegistro, c);

        c.gridy = 8;
        c.insets = new Insets(8, 0, 0, 0);
        panel.add(etiquetaResultado, c);

        //al presionar el botón (o Enter) se inicia sesión
        botonLogin.addActionListener(e -> iniciarSesion());
        botonIrRegistro.addActionListener(e -> abrirRegistro());
        getRootPane().setDefaultButton(botonLogin);

        setContentPane(panel);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        pack();
        setResizable(false);
        setLocationRelativeTo(null); //centrar la ventana
    }

    //Toma los datos de la ventana y los manda al servidor sin congelar la interfaz
    private void iniciarSesion() {
        String usuario = campoUsuario.getText().trim();
        String contrasenia = new String(campoContrasenia.getPassword());

        if (usuario.isEmpty() || contrasenia.isEmpty()) {
            mostrarResultado(false, "Escribe tu usuario y contraseña");
            return;
        }

        botonLogin.setEnabled(false);
        etiquetaResultado.setText(" ");

        //la conexión de red va en otro hilo, si no la ventana se queda congelada
        new SwingWorker<JsonObject, Void>() {
            @Override
            protected JsonObject doInBackground() throws IOException {
                return enviarLogin(usuario, contrasenia);
            }

            @Override
            protected void done() {
                botonLogin.setEnabled(true);
                try {
                    JsonObject respuesta = get();
                    boolean ok = respuesta.get("estado").getAsString().equals("ok");

                    if (ok) {
                        //login correcto: pasar a la sala de espera y escuchar al servidor
                        miUsuario = usuario;
                        mostrarSala(usuario);
                        abrirUDP();
                        escucharMulticast();
                        escucharServidor();
                    } else {
                        mostrarResultado(false, respuesta.get("mensaje").getAsString());
                    }
                } catch (ExecutionException ee) {
                    Throwable causa = ee.getCause();
                    System.err.println("Error del cliente: " + causa);
                    if (causa instanceof SSLException) {
                        mostrarResultado(false, "Fallo de seguridad TLS (certificado o protocolo no válido)");
                    } else if (causa instanceof SocketTimeoutException) {
                        mostrarResultado(false, "El servidor no respondió a tiempo");
                    } else {
                        mostrarResultado(false, "No se pudo conectar con el servidor");
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private SSLContext contextoTLS;

    //TrustStore JKS de config/ (solo contiene el certificado público del servidor)
    private synchronized SSLContext contextoTLS() throws IOException {
        if (contextoTLS == null) {
            try {
                contextoTLS = SeguridadTLS.contextoCliente();
            } catch (GeneralSecurityException e) {
                throw new SSLException("No se pudo cargar el truststore: " + e.getMessage(), e);
            }
        }
        return contextoTLS;
    }

    //Cierre ordenado: sale del grupo multicast y cierra UDP y TCP
    private void cerrarRecursos() {
        if (udpSalida != null) {
            udpSalida.shutdownNow();
        }
        if (socketUDP != null) {
            socketUDP.close();
        }
        cerrarMulticast();
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    //Mismo envío de siempre: arma el JSON, lo manda por TCP y espera la respuesta
    private JsonObject enviarLogin(String usuario, String contrasenia) throws IOException {
        //conecta con tiempo máximo, TLS 1.3 y verificación del certificado contra el truststore
        SSLSocket nuevo = SeguridadTLS.conectarCliente(contextoTLS());

        try {
            System.out.println("SSL/TLS (Login) - " + nuevo.getSession().getProtocol()
                    + " / " + nuevo.getSession().getCipherSuite());

            PrintWriter escritor = new PrintWriter(
                    new OutputStreamWriter(nuevo.getOutputStream(), StandardCharsets.UTF_8), true);
            BufferedReader lector = new BufferedReader(
                    new InputStreamReader(nuevo.getInputStream(), StandardCharsets.UTF_8));

            //armar el JSON con los datos del login
            JsonObject mensaje = new JsonObject();
            mensaje.addProperty("tipo", "login");
            mensaje.addProperty("usuario", usuario);
            mensaje.addProperty("contrasenia", contrasenia);

            System.out.println("Enviando login de " + usuario + " al servidor");
            escritor.println(mensaje.toString());

            //Esperar respuesta
            String respuestaTexto = lector.readLine();
            System.out.println("Respuesta recibida: " + respuestaTexto);

            if (respuestaTexto == null) {
                throw new IOException("El servidor cerró la conexión");
            }
            JsonObject respuesta = JsonParser.parseString(respuestaTexto).getAsJsonObject();

            if (respuesta.get("estado").getAsString().equals("ok")) {
                //si salió bien, la conexión se queda abierta
                socket = nuevo;
                entrada = lector;
                salida = escritor;
                miToken = respuesta.get("token").getAsString(); //autentica los datagramas UDP
                nuevo.setSoTimeout(0); //ya autenticado: la conexión espera avisos sin límite de tiempo
            } else {
                nuevo.close();
            }
            return respuesta;
        } catch (IOException | RuntimeException e) {
            nuevo.close();
            throw e;
        }
    }

    //Cambia la ventana de login por la sala de espera
    private void mostrarSala(String usuario) {
        JPanel sala = new JPanel(new GridBagLayout());
        sala.setBorder(BorderFactory.createEmptyBorder(24, 32, 24, 32));

        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;

        JLabel saludo = new JLabel("Hola, " + usuario, SwingConstants.CENTER);
        saludo.setFont(saludo.getFont().deriveFont(Font.BOLD, 22f));
        c.gridy = 0;
        c.insets = new Insets(0, 0, 8, 0);
        sala.add(saludo, c);

        etiquetaSala = new JLabel("Esperando a que inicie el torneo...", SwingConstants.CENTER);
        c.gridy = 1;
        c.insets = new Insets(0, 0, 14, 0);
        sala.add(etiquetaSala, c);

        JLabel lblAnuncios = new JLabel("Anuncios del torneo:");
        lblAnuncios.setFont(lblAnuncios.getFont().deriveFont(Font.BOLD, 12f));
        lblAnuncios.setForeground(Color.DARK_GRAY);
        c.gridy = 2;
        c.insets = new Insets(0, 0, 4, 0);
        sala.add(lblAnuncios, c);

        bitacoraTorneo = new JTextArea(7, 30);
        bitacoraTorneo.setEditable(false);
        bitacoraTorneo.setLineWrap(true);
        bitacoraTorneo.setWrapStyleWord(true);
        JScrollPane scrollAnuncios = new JScrollPane(bitacoraTorneo);
        //tamaño fijo: si la ventana queda unos pixeles más baja de lo que pide (pasa con pack() en
        //ventanas no redimensionables), GridBagLayout pasa todo a tamaños MÍNIMOS y este cuadro
        //se encogía a una línea. Con el mínimo igual al preferido ya no se puede encoger.
        Dimension tamanioAnuncios = new Dimension(380, 140);
        scrollAnuncios.setPreferredSize(tamanioAnuncios);
        scrollAnuncios.setMinimumSize(tamanioAnuncios);
        c.gridy = 3;
        c.insets = new Insets(0, 0, 14, 0);
        sala.add(scrollAnuncios, c);

        //el botón solo se activa cuando al jugador le toca una partida
        botonGane = new JButton("¡Gané!");
        botonGane.setFont(botonGane.getFont().deriveFont(Font.BOLD, 15f));
        botonGane.setEnabled(false);
        botonGane.addActionListener(e -> avisarVictoria());
        c.gridy = 4;
        c.insets = new Insets(0, 0, 8, 0);
        sala.add(botonGane, c);

        //consultar las estadísticas guardadas en la base de datos
        JButton botonEstadisticas = new JButton("Ver estadísticas");
        botonEstadisticas.addActionListener(e -> pedirEstadisticas());
        c.gridy = 5;
        c.insets = new Insets(0, 0, 0, 0);
        sala.add(botonEstadisticas, c);

        setTitle("Sala de espera");
        setContentPane(sala);
        pack();
        setLocationRelativeTo(null);
    }

    //Le avisa al servidor (por TCP) que este jugador ganó su partida
    private void avisarVictoria() {
        //solo se puede avisar una vez por partida
        botonGane.setEnabled(false);
        if (botonGaneTablero != null) {
            botonGaneTablero.setEnabled(false);
        }

        JsonObject mensaje = new JsonObject();
        mensaje.addProperty("tipo", "gane");
        salida.println(mensaje.toString());
        System.out.println("Enviado al servidor: " + mensaje);

        etiquetaSala.setForeground(Color.DARK_GRAY);
        etiquetaSala.setText("Avisando al servidor...");
        pack();
    }

    //Le pide al servidor las estadísticas (la respuesta llega como un aviso "estadisticas")
    private void pedirEstadisticas() {
        JsonObject mensaje = new JsonObject();
        mensaje.addProperty("tipo", "estadisticas");
        salida.println(mensaje.toString());
    }

    //Muestra la tabla de estadísticas en una ventanita (sin tocar el tablero ni la sala)
    private void mostrarEstadisticas(JsonObject aviso) {
        if (!aviso.has("filas") || !aviso.has("columnas")) {
            JOptionPane.showMessageDialog(this, aviso.get("mensaje").getAsString(),
                    "Estadísticas", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JsonArray columnas = aviso.getAsJsonArray("columnas");
        JsonArray filas = aviso.getAsJsonArray("filas");

        String[] titulos = new String[columnas.size()];
        for (int i = 0; i < titulos.length; i++) {
            titulos[i] = columnas.get(i).getAsString();
        }
        DefaultTableModel modelo = new DefaultTableModel(titulos, 0) {
            @Override
            public boolean isCellEditable(int fila, int columna) {
                return false;
            }
        };
        for (int i = 0; i < filas.size(); i++) {
            JsonArray f = filas.get(i).getAsJsonArray();
            Object[] datos = new Object[f.size()];
            for (int j = 0; j < datos.length; j++) {
                datos[j] = f.get(j).getAsString();
            }
            modelo.addRow(datos);
        }

        JTable tabla = new JTable(modelo);
        JScrollPane scroll = new JScrollPane(tabla);
        scroll.setPreferredSize(new Dimension(520, 220));
        JOptionPane.showMessageDialog(this, scroll, "Estadísticas de los jugadores",
                JOptionPane.PLAIN_MESSAGE);
    }

    // ------------------------------------------------------------------
    //  UDP: movimientos de las piezas
    //  UDP no garantiza entrega ni orden, así que:
    //   - cada datagrama lleva "seq"; el servidor responde "ack" y, si no llega en
    //     udp.timeoutMs, se reenvía (hasta udp.reintentos veces);
    //   - los movimientos del rival llegan con "ronda" y "fseq": se confirman siempre,
    //     se descartan los repetidos y se aplican en orden;
    //   - todo datagrama lleva el token que el servidor entregó por TLS (autenticación).
    // ------------------------------------------------------------------

    private String miToken = "";
    private final AtomicInteger contadorSeq = new AtomicInteger();
    private final Map<Integer, CountDownLatch> acksPendientes = new ConcurrentHashMap<>();
    private ExecutorService udpSalida; //un solo hilo: envía de uno en uno y conserva el orden

    //solo los toca el hilo que recibe UDP (y reiniciarSecuenciaMovimientos, con candado)
    private final Object candadoSecuencia = new Object();
    private final Map<Integer, Integer> siguienteEsperado = new HashMap<>();
    private final Map<Integer, TreeMap<Integer, int[]>> adelantados = new HashMap<>();

    //Abre el socket UDP (sin connect/accept), se pone a escuchar y le avisa su dirección al servidor
    private void abrirUDP() {
        try {
            direccionServidor = InetAddress.getByName(HOST_SERVIDOR);
            socketUDP = new DatagramSocket();
            socketUDP.setSoTimeout(1000); //receive() despierta cada segundo: nunca queda bloqueado para siempre
        } catch (IOException e) {
            System.err.println("UDP: No se pudo abrir el socket: " + e.getMessage());
            etiquetaSala.setForeground(new Color(0xB3302F));
            etiquetaSala.setText("No se pudo abrir el canal UDP");
            pack();
            return;
        }
        udpSalida = Executors.newSingleThreadExecutor(r -> {
            Thread h = new Thread(r, "udp-salida");
            h.setDaemon(true);
            return h;
        });
        escucharUDP();
        enviarRegistroUDP();
    }

    private JsonObject nuevoDatagrama(String tipo) {
        JsonObject m = new JsonObject();
        m.addProperty("tipo", tipo);
        m.addProperty("usuario", miUsuario);
        m.addProperty("token", miToken);
        return m;
    }

    //Un datagrama para que el servidor sepa desde dónde escribe este jugador
    private void enviarRegistroUDP() {
        enviarUDPConfirmado(nuevoDatagrama("registro"));
    }

    //Lo que hace este jugador en el tablero se manda al servidor para que se lo pase al rival
    private void enviarMovimiento(int pieza, int celda) {
        JsonObject m = nuevoDatagrama("mov");
        m.addProperty("pieza", pieza);
        m.addProperty("celda", celda);
        enviarUDPConfirmado(m);
    }

    //Envía y espera el ack; si no llega, reintenta (tolerancia a pérdida de datagramas)
    private void enviarUDPConfirmado(JsonObject m) {
        if (udpSalida == null || udpSalida.isShutdown()) {
            return;
        }
        final int seq = contadorSeq.incrementAndGet();
        m.addProperty("seq", seq);
        udpSalida.execute(() -> {
            CountDownLatch ack = new CountDownLatch(1);
            acksPendientes.put(seq, ack);
            try {
                for (int intento = 1; intento <= Config.UDP_REINTENTOS; intento++) {
                    enviarDatagrama(m);
                    if (ack.await(Config.UDP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                        return;
                    }
                    System.err.println("UDP: sin ack del seq " + seq + " (intento " + intento + ")");
                }
                final String aviso = "UDP: el servidor no confirmó el datagrama " + seq + " (se perdió)";
                System.err.println(aviso);
                SwingUtilities.invokeLater(() -> {
                    if (bitacoraTorneo != null) {
                        bitacoraTorneo.append(aviso + "\n");
                    }
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                acksPendientes.remove(seq);
            }
        });
    }

    private void enviarDatagrama(JsonObject m) {
        DatagramSocket s = socketUDP;
        if (s == null || s.isClosed()) {
            return;
        }
        if (Config.simularPerdida()) {
            System.out.println("UDP: (simulado) se pierde un datagrama '" + m.get("tipo").getAsString() + "'");
            return;
        }
        byte[] datos = m.toString().getBytes(StandardCharsets.UTF_8);
        DatagramPacket datagrama = new DatagramPacket(datos, datos.length,
                direccionServidor, PUERTO_UDP_SERVIDOR);
        try {
            s.send(datagrama);
        } catch (IOException e) {
            System.err.println("UDP: No se pudo enviar: " + e.getMessage());
        }
    }

    //Recibe en otro hilo los acks y los movimientos que hace el rival
    private void escucharUDP() {
        final DatagramSocket s = socketUDP;
        Thread hilo = new Thread(() -> {
            byte[] buffer = new byte[1024];
            DatagramPacket datagrama = new DatagramPacket(buffer, buffer.length);
            while (!s.isClosed()) {
                try {
                    datagrama.setLength(buffer.length); //restablecer el tamaño antes de cada receive
                    s.receive(datagrama);

                    //solo se aceptan datagramas que vengan del servidor
                    if (datagrama.getPort() != PUERTO_UDP_SERVIDOR
                            || !datagrama.getAddress().equals(direccionServidor)) {
                        continue;
                    }
                    String texto = new String(datagrama.getData(), 0, datagrama.getLength(),
                            StandardCharsets.UTF_8);
                    procesarDatagrama(JsonParser.parseString(texto).getAsJsonObject());
                } catch (SocketTimeoutException e) {
                    //nada llegó en este segundo: se vuelve a esperar
                } catch (IOException e) {
                    if (!s.isClosed()) {
                        System.err.println("UDP: Se cerró el canal: " + e.getMessage());
                    }
                    break;
                } catch (RuntimeException e) {
                    //datagrama raro: se ignora y se sigue escuchando
                    System.err.println("UDP: Datagrama inválido: " + e.getMessage());
                }
            }
        }, "udp-entrada");
        hilo.setDaemon(true);
        hilo.start();
    }

    private void procesarDatagrama(JsonObject m) {
        String tipo = m.get("tipo").getAsString();
        if (tipo.equals("ack")) {
            CountDownLatch espera = acksPendientes.get(m.get("seq").getAsInt());
            if (espera != null) {
                espera.countDown();
            }
        } else if (tipo.equals("mov")) {
            int ronda = m.get("ronda").getAsInt();
            int fseq = m.get("fseq").getAsInt();

            //se confirma SIEMPRE: si el ack se perdió, el servidor reintenta y no quedaría tranquilo
            JsonObject ack = nuevoDatagrama("ack");
            ack.addProperty("ronda", ronda);
            ack.addProperty("fseq", fseq);
            enviarDatagrama(ack);

            synchronized (candadoSecuencia) {
                int esperado = siguienteEsperado.getOrDefault(ronda, 1);
                if (fseq < esperado) {
                    return; //repetido
                }
                TreeMap<Integer, int[]> cola = adelantados.computeIfAbsent(ronda, r -> new TreeMap<>());
                cola.put(fseq, new int[]{m.get("pieza").getAsInt(), m.get("celda").getAsInt()});
                while (cola.containsKey(esperado)) { //se aplican en orden, sin huecos
                    final int[] mov = cola.remove(esperado);
                    esperado++;
                    SwingUtilities.invokeLater(() -> recibirMovimiento(mov[0], mov[1]));
                }
                siguienteEsperado.put(ronda, esperado);
            }
        }
    }

    private void reiniciarSecuenciaMovimientos() {
        synchronized (candadoSecuencia) {
            siguienteEsperado.clear();
            adelantados.clear();
        }
    }

    //Aplica en el tablero el movimiento del rival (hilo de Swing)
    private void recibirMovimiento(int pieza, int celda) {
        System.out.println("UDP: movimiento del rival aplicado (pieza " + pieza + ", celda " + celda + ")");
        if (tablero != null) {
            tablero.aplicarMovimiento(pieza, celda);
        } else {
            movimientosPendientes.add(new int[]{pieza, celda});
        }
    }

    //Funciones del tablero

    //Abre la ventana con el tablero de la partida
    private void abrirTablero(String juego, String rival, int lado) {
        if (ventanaTablero != null) {
            ventanaTablero.dispose();
        }

        //el tablero depende del juego que eligió el servidor
        JPanel panelTablero;
        if ("Ajedrez".equalsIgnoreCase(juego)) {
            TableroAjedrez ajedrez = new TableroAjedrez(lado, this::enviarMovimiento);
            tablero = ajedrez;
            panelTablero = ajedrez;
        } else {
            TableroDamas damas = new TableroDamas(lado, this::enviarMovimiento);
            tablero = damas;
            panelTablero = damas;
        }

        ventanaTablero = new JFrame(juego + ": " + miUsuario + " vs " + rival);

        //el tablero arriba y el botón "¡Gané!" abajo
        botonGaneTablero = new JButton("¡Gané!");
        botonGaneTablero.setFont(botonGaneTablero.getFont().deriveFont(Font.BOLD, 15f));
        botonGaneTablero.addActionListener(e -> avisarVictoria());

        JPanel contenido = new JPanel(new BorderLayout(0, 6));
        contenido.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
        contenido.add(panelTablero, BorderLayout.CENTER);
        contenido.add(botonGaneTablero, BorderLayout.SOUTH);
        ventanaTablero.setContentPane(contenido);
        ventanaTablero.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        ventanaTablero.pack();
        ventanaTablero.setResizable(false);

        //cada jugador a un lado de la pantalla para poder probar con dos clientes en la misma computadora
        Dimension pantalla = Toolkit.getDefaultToolkit().getScreenSize();
        int x = (lado == 0) ? 10 : pantalla.width - ventanaTablero.getWidth() - 10;
        ventanaTablero.setLocation(Math.max(0, x), 10);
        ventanaTablero.setVisible(true);

        //movimientos del rival que llegaron antes de que se abriera el tablero
        for (int[] mov : movimientosPendientes) {
            tablero.aplicarMovimiento(mov[0], mov[1]);
        }
        movimientosPendientes.clear();
    }

    private void cerrarTablero() {
        if (ventanaTablero != null) {
            ventanaTablero.dispose();
            ventanaTablero = null;
        }
        tablero = null;
        botonGaneTablero = null;
        movimientosPendientes.clear();
    }

    //Se queda esperando los avisos del servidor en otro hilo
    private void escucharServidor() {
        Thread hilo = new Thread(() -> {
            try {
                String linea;
                while ((linea = entrada.readLine()) != null) {
                    JsonObject aviso = JsonParser.parseString(linea).getAsJsonObject();
                    SwingUtilities.invokeLater(() -> mostrarAviso(aviso));
                }
            } catch (IOException | RuntimeException e) {
                System.err.println("Error del cliente: " + e.getMessage());
            }

            //si el ciclo terminó, el servidor se cerró o se perdió la conexión
            SwingUtilities.invokeLater(() -> {
                botonGane.setEnabled(false);
                etiquetaSala.setForeground(new Color(0xB3302F));
                etiquetaSala.setText("Se perdió la conexión con el servidor");
                pack();
            });
        });
        hilo.setDaemon(true);
        hilo.start();
    }

    //Muestra en la sala lo que mandó el servidor, activa o apaga el botón y abre o cierra el tablero
    private void mostrarAviso(JsonObject aviso) {
        String tipo = aviso.has("tipo") ? aviso.get("tipo").getAsString() : "";
        String texto = aviso.has("mensaje") ? aviso.get("mensaje").getAsString() : "";

        //las estadísticas se muestran aparte: no deben cerrar el tablero ni cambiar la sala
        if (tipo.equals("estadisticas")) {
            mostrarEstadisticas(aviso);
            return;
        }

        Color color;
        boolean puedeGanar = false;

        switch (tipo) {
            case "inicio":
            case "campeon":
                color = new Color(0x17724B); //verde
                if (tipo.equals("inicio")) {
                    reiniciarSecuenciaMovimientos(); //torneo nuevo: las rondas vuelven a numerarse desde 1
                }
                cerrarTablero();
                break;
            case "partida":
                color = new Color(0x17724B);
                puedeGanar = true; //le toca jugar, se habilita el botón

                String juego = aviso.has("juego") ? aviso.get("juego").getAsString() : "Damas";
                String rival = aviso.has("rival") ? aviso.get("rival").getAsString() : "?";
                int lado = aviso.has("lado") ? aviso.get("lado").getAsInt() : 0;
                abrirTablero(juego, rival, lado);
                enviarRegistroUDP(); //por si el servidor perdió la dirección UDP
                break;
            case "eliminado":
                color = new Color(0xB3302F); //rojo
                cerrarTablero();
                break;
            default: //espera, fin, etc.
                color = Color.DARK_GRAY;
                cerrarTablero();
                break;
        }

        botonGane.setEnabled(puedeGanar);
        etiquetaSala.setForeground(color);
        etiquetaSala.setText(texto);
        pack();
    }

    //Muestra el mensaje en verde si salió bien y en rojo si no
    private void mostrarResultado(boolean ok, String texto) {
        etiquetaResultado.setForeground(ok ? new Color(0x17724B) : new Color(0xB3302F));
        etiquetaResultado.setText(texto);
        pack();
    }

    private void abrirRegistro() {
        regFrame = new RegistroFrame(new RegistroFrame.OnRegistroListener() {
            @Override
            public void onIntentarRegistro(String usuario, String password, String rol) {
                enviarRegistro(usuario, password, rol);
            }

            @Override
            public void onVolverLogin() {
                Cliente.this.setVisible(true);
            }
        });

        // Si cierran la ventana de registro con la 'X', vuelve a mostrar el login
        regFrame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                Cliente.this.setVisible(true);
            }
        });

        this.setVisible(false);
        regFrame.setVisible(true);
    }

    private void enviarRegistro(String usuario, String password, String rol) {
        //una cuenta ADMIN exige el código de administrador (el servidor lo valida)
        String codigoAdmin = "";
        if ("ADMIN".equals(rol)) {
            String c = JOptionPane.showInputDialog(regFrame, "Código de administrador:",
                    "Cuenta ADMIN", JOptionPane.QUESTION_MESSAGE);
            if (c == null) {
                regFrame.reactivarBoton();
                return;
            }
            codigoAdmin = c;
        }
        final String codigoFinal = codigoAdmin;

        new Thread(() -> {
            try (SSLSocket socketReg = SeguridadTLS.conectarCliente(contextoTLS());
                 PrintWriter out = new PrintWriter(
                         new OutputStreamWriter(socketReg.getOutputStream(), StandardCharsets.UTF_8), true);
                 BufferedReader in = new BufferedReader(
                         new InputStreamReader(socketReg.getInputStream(), StandardCharsets.UTF_8))) {

                System.out.println("SSL/TLS (Registro) - " + socketReg.getSession().getProtocol()
                        + " / " + socketReg.getSession().getCipherSuite());

                JsonObject peticion = new JsonObject();
                peticion.addProperty("tipo", "registro");
                peticion.addProperty("usuario", usuario);
                peticion.addProperty("contrasenia", password);
                peticion.addProperty("rol", rol);
                peticion.addProperty("codigoAdmin", codigoFinal);

                out.println(peticion.toString());

                String respStr = in.readLine();
                JsonObject resp = JsonParser.parseString(respStr).getAsJsonObject();
                String estado = resp.get("estado").getAsString();
                String mensaje = resp.get("mensaje").getAsString();

                SwingUtilities.invokeLater(() -> {
                    if ("ok".equals(estado)) {
                        JOptionPane.showMessageDialog(regFrame, mensaje, "Registro exitoso", JOptionPane.INFORMATION_MESSAGE);
                        campoUsuario.setText(usuario);
                        campoContrasenia.setText("");
                        regFrame.dispose();
                        Cliente.this.setVisible(true);
                    } else {
                        JOptionPane.showMessageDialog(regFrame, mensaje, "Error de registro", JOptionPane.ERROR_MESSAGE);
                        regFrame.reactivarBoton();
                    }
                });
            } catch (IOException ex) {
                final String motivo = (ex instanceof SSLException)
                        ? "Fallo de seguridad TLS (certificado o protocolo no válido)."
                        : (ex instanceof SocketTimeoutException)
                        ? "El servidor no respondió a tiempo."
                        : "No se pudo conectar con el servidor.";
                SwingUtilities.invokeLater(() -> {
                    JOptionPane.showMessageDialog(regFrame, motivo, "Error de red", JOptionPane.ERROR_MESSAGE);
                    regFrame.reactivarBoton();
                });
            }
        }).start();
    }

    //Multicast: avisos globales del torneo (el servidor los envía una sola vez al grupo)
    private SocketAddress grupoMulticast;
    private NetworkInterface interfazMulticast;

    private void escucharMulticast() {
        Thread hilo = new Thread(() -> {
            try {
                msocket = new MulticastSocket(PUERTO_MULTICAST);
                grupoMulticast = new InetSocketAddress(InetAddress.getByName(IP_GRUPO), PUERTO_MULTICAST);
                interfazMulticast = Config.interfazMulticast(); //multicast.interfaz (null = predeterminada)

                //Unirnos al grupo multicast por la interfaz configurada
                msocket.joinGroup(grupoMulticast, interfazMulticast);
                System.out.println("MULTICAST: Unido a " + IP_GRUPO + ":" + PUERTO_MULTICAST
                        + " (interfaz: " + (interfazMulticast == null ? "predeterminada" : interfazMulticast.getName()) + ")");

                byte[] buffer = new byte[1024];
                DatagramPacket paquete = new DatagramPacket(buffer, buffer.length);

                while (!msocket.isClosed()) {
                    paquete.setLength(buffer.length); //restablecer tamaño antes de cada receive
                    msocket.receive(paquete);
                    String mensaje = new String(
                            paquete.getData(),
                            paquete.getOffset(),
                            paquete.getLength(),
                            StandardCharsets.UTF_8
                    );

                    SwingUtilities.invokeLater(() -> {
                        if (bitacoraTorneo != null) {
                            bitacoraTorneo.append(mensaje + "\n");
                            bitacoraTorneo.setCaretPosition(bitacoraTorneo.getDocument().getLength());
                        }
                    });
                }
            } catch (IOException ioe) {
                if (msocket == null || !msocket.isClosed()) {
                    System.err.println("MULTICAST: Canal cerrado: " + ioe.getMessage());
                }
            } finally {
                cerrarMulticast();
            }
        }, "multicast-entrada");
        hilo.setDaemon(true);
        hilo.start();
    }

    //Salida ordenada del grupo (leaveGroup) y cierre del socket
    private synchronized void cerrarMulticast() {
        if (msocket == null || msocket.isClosed()) {
            return;
        }
        try {
            if (grupoMulticast != null) {
                msocket.leaveGroup(grupoMulticast, interfazMulticast);
                System.out.println("MULTICAST: Salió del grupo " + IP_GRUPO);
            }
        } catch (IOException ignored) {
        }
        msocket.close();
    }

    public static void main(String[] args) {
        System.out.println("CLIENTE GUI INICIADO");

        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            //si falla se queda con el aspecto por defecto de Java
        }

        //las ventanas se crean en el hilo de Swing
        SwingUtilities.invokeLater(() -> new Cliente().setVisible(true));
    }
}