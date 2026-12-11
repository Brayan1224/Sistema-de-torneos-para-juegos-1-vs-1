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
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public class Cliente extends JFrame {
    private static final String HOST_SERVIDOR = "127.0.0.1";
    private static final int PUERTO_SERVIDOR = 5000;
    private static final int PUERTO_UDP_SERVIDOR = 9999;
    private static final String IP_GRUPO = "228.5.6.7";
    private static final int PUERTO_MULTICAST = 9877;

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

        System.setProperty("javax.net.ssl.trustStore", "keystore.jks");
        System.setProperty("javax.net.ssl.trustStorePassword", "123456");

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
                    System.err.println("Error del cliente: " + ee.getCause().getMessage());
                    mostrarResultado(false, "No se pudo conectar con el servidor");
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    //Mismo envío de siempre: arma el JSON, lo manda por TCP y espera la respuesta
    private JsonObject enviarLogin(String usuario, String contrasenia) throws IOException {
        SSLSocketFactory sf = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket nuevo = (SSLSocket) sf.createSocket(HOST_SERVIDOR, PUERTO_SERVIDOR);

        try {
            nuevo.startHandshake();
            System.out.println("SSL/TLS (Login) - Cifrado usado: " + nuevo.getSession().getCipherSuite());

            PrintWriter escritor = new PrintWriter(nuevo.getOutputStream(), true);
            BufferedReader lector = new BufferedReader(new InputStreamReader(nuevo.getInputStream()));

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
    // ------------------------------------------------------------------

    //Abre el socket UDP, le avisa su dirección al servidor y se queda escuchando
    private void abrirUDP() {
        try {
            direccionServidor = InetAddress.getByName(HOST_SERVIDOR);
            socketUDP = new DatagramSocket();
        } catch (IOException e) {
            System.err.println("UDP: No se pudo abrir el socket: " + e.getMessage());
            etiquetaSala.setForeground(new Color(0xB3302F));
            etiquetaSala.setText("No se pudo abrir el canal UDP");
            pack();
            return;
        }
        enviarRegistroUDP();
        escucharUDP();
    }

    //Un datagrama para que el servidor sepa desde dónde escribe este jugador
    private void enviarRegistroUDP() {
        JsonObject m = new JsonObject();
        m.addProperty("tipo", "registro");
        m.addProperty("usuario", miUsuario);
        enviarUDP(m);
    }

    //Lo que hace este jugador en el tablero se manda al servidor para que se lo pase al rival
    private void enviarMovimiento(int pieza, int celda) {
        JsonObject m = new JsonObject();
        m.addProperty("tipo", "mov");
        m.addProperty("usuario", miUsuario);
        m.addProperty("pieza", pieza);
        m.addProperty("celda", celda);
        enviarUDP(m);
    }

    private void enviarUDP(JsonObject m) {
        if (socketUDP == null) {
            return;
        }
        byte[] datos = m.toString().getBytes(StandardCharsets.UTF_8);
        DatagramPacket datagrama = new DatagramPacket(datos, datos.length,
                direccionServidor, PUERTO_UDP_SERVIDOR);
        try {
            socketUDP.send(datagrama);
        } catch (IOException e) {
            System.err.println("UDP: No se pudo enviar: " + e.getMessage());
        }
    }

    //Recibe en otro hilo los movimientos que hace el rival
    private void escucharUDP() {
        Thread hilo = new Thread(() -> {
            byte[] buffer = new byte[1024];
            try {
                while (true) {
                    DatagramPacket datagrama = new DatagramPacket(buffer, buffer.length);
                    socketUDP.receive(datagrama);
                    String texto = new String(datagrama.getData(), 0, datagrama.getLength(),
                            StandardCharsets.UTF_8);

                    try {
                        JsonObject m = JsonParser.parseString(texto).getAsJsonObject();
                        if (m.get("tipo").getAsString().equals("mov")) {
                            final int pieza = m.get("pieza").getAsInt();
                            final int celda = m.get("celda").getAsInt();
                            SwingUtilities.invokeLater(() -> recibirMovimiento(pieza, celda));
                        }
                    } catch (RuntimeException e) {
                        //datagrama raro: se ignora y se sigue escuchando
                        System.err.println("UDP: Datagrama inválido: " + e.getMessage());
                    }
                }
            } catch (IOException e) {
                System.err.println("UDP: Se cerró el canal: " + e.getMessage());
            }
        });
        hilo.setDaemon(true);
        hilo.start();
    }

    //Aplica en el tablero el movimiento del rival (hilo de Swing)
    private void recibirMovimiento(int pieza, int celda) {
        if (tablero != null) {
            tablero.aplicarMovimiento(pieza, celda);
        } else {
            movimientosPendientes.add(new int[]{pieza, celda});
        }
    }

    // ------------------------------------------------------------------
    //  Tablero
    // ------------------------------------------------------------------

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

    // ------------------------------------------------------------------
    //  Avisos del servidor (TCP)
    // ------------------------------------------------------------------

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
        new Thread(() -> {
            SSLSocketFactory sf = (SSLSocketFactory) SSLSocketFactory.getDefault();
            try (SSLSocket socketReg = (SSLSocket) sf.createSocket(HOST_SERVIDOR, PUERTO_SERVIDOR);
                 PrintWriter out = new PrintWriter(socketReg.getOutputStream(), true);
                 BufferedReader in = new BufferedReader(new InputStreamReader(socketReg.getInputStream()))) {

                socketReg.startHandshake();
                System.out.println("SSL/TLS (Registro) - Cifrado usado: " + socketReg.getSession().getCipherSuite());

                JsonObject peticion = new JsonObject();
                peticion.addProperty("tipo", "registro");
                peticion.addProperty("usuario", usuario);
                peticion.addProperty("contrasenia", password);
                peticion.addProperty("rol", rol);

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
                SwingUtilities.invokeLater(() -> {
                    JOptionPane.showMessageDialog(regFrame, "No se pudo conectar con el servidor.", "Error de red", JOptionPane.ERROR_MESSAGE);
                    regFrame.reactivarBoton();
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------
    //  UDP Multicast: anuncios globales del torneo
    // ------------------------------------------------------------------

    private void escucharMulticast() {
        Thread hilo = new Thread(() -> {
            InetAddress grupo = null;
            try {
                msocket = new MulticastSocket(PUERTO_MULTICAST);
                grupo = InetAddress.getByName(IP_GRUPO);

                //Unirnos al grupo multicast
                msocket.joinGroup(grupo);
                System.out.println("MULTICAST: Unido a " + IP_GRUPO + ":" + PUERTO_MULTICAST);

                byte[] buffer = new byte[1024];
                DatagramPacket paquete = new DatagramPacket(buffer, buffer.length);

                while (!msocket.isClosed()) {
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

                    paquete.setLength(buffer.length);
                }
            } catch (IOException ioe) {
                System.err.println("MULTICAST: Canal cerrado: " + ioe.getMessage());
            } finally {
                if (msocket != null && grupo != null) {
                    try {
                        msocket.leaveGroup(grupo);
                        msocket.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        });
        hilo.setDaemon(true);
        hilo.start();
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