/* Monitor de administración: segundo tipo de cliente del sistema (distinto del jugador).
 *  - TLS: login con rol ADMIN (el servidor rechaza a quien no lo sea) y consulta de estadísticas.
 *  - UDP unicast: pregunta cada 2 s el "estado" del servidor (telemetría) con timeout y reintentos.
 *  - Multicast: muestra en vivo los anuncios del torneo (joinGroup / leaveGroup).
 * No es jugador: no aparece en la sala ni entra a los torneos. */

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class Monitor extends JFrame {
    private final JTextField campoUsuario = new JTextField(18);
    private final JPasswordField campoContrasenia = new JPasswordField(18);
    private final JButton botonEntrar = new JButton("Entrar al monitor");
    private final JLabel etiquetaLogin = new JLabel(" ");

    //panel de telemetría
    private final JLabel lJugadores = new JLabel("-");
    private final JLabel lTorneo = new JLabel("-");
    private final JLabel lJuego = new JLabel("-");
    private final JLabel lRonda = new JLabel("-");
    private final JLabel lPartidas = new JLabel("-");
    private final JLabel lEnlace = new JLabel("Conectando...");
    private final JTextArea anuncios = new JTextArea(12, 42);

    private String usuario;
    private String token;
    private SSLSocket tls;
    private PrintWriter salidaTLS;
    private DatagramSocket udp;
    private InetAddress direccionServidor;
    private int seq = 0;
    private ScheduledExecutorService telemetria;
    private MulticastSocket msocket;
    private SocketAddress grupo;
    private NetworkInterface interfaz;

    public Monitor() {
        super("Monitor del torneo");

        JPanel panel = new JPanel(new GridLayout(0, 1, 0, 6));
        panel.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        JLabel titulo = new JLabel("Monitor de administración");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 20f));
        panel.add(titulo);
        panel.add(new JLabel("Usuario (rol ADMIN)"));
        panel.add(campoUsuario);
        panel.add(new JLabel("Contraseña"));
        panel.add(campoContrasenia);
        panel.add(botonEntrar);
        panel.add(etiquetaLogin);

        botonEntrar.addActionListener(e -> entrar());
        getRootPane().setDefaultButton(botonEntrar);
        setContentPane(panel);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                cerrar();
            }
        });
        pack();
        setLocationRelativeTo(null);
    }

    // ---------------------------------------------------------------- TLS (login)

    private void entrar() {
        String u = campoUsuario.getText().trim();
        String p = new String(campoContrasenia.getPassword());
        if (u.isEmpty() || p.isEmpty()) {
            avisoLogin("Escribe usuario y contraseña");
            return;
        }
        botonEntrar.setEnabled(false);
        new Thread(() -> {
            try {
                SSLContext ctx = SeguridadTLS.contextoCliente();
                SSLSocket s = SeguridadTLS.conectarCliente(ctx);
                PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));

                JsonObject peticion = new JsonObject();
                peticion.addProperty("tipo", "login");
                peticion.addProperty("cliente", "monitor");
                peticion.addProperty("usuario", u);
                peticion.addProperty("contrasenia", p);
                out.println(peticion);

                String linea = in.readLine();
                if (linea == null) {
                    s.close();
                    throw new IOException("El servidor cerró la conexión");
                }
                JsonObject r = JsonParser.parseString(linea).getAsJsonObject();
                if (!r.get("estado").getAsString().equals("ok")) {
                    s.close();
                    SwingUtilities.invokeLater(() -> {
                        avisoLogin(r.get("mensaje").getAsString());
                        botonEntrar.setEnabled(true);
                    });
                    return;
                }
                s.setSoTimeout(0);
                usuario = u;
                token = r.get("token").getAsString();
                tls = s;
                salidaTLS = out;
                System.out.println("SSL/TLS (Monitor) - " + s.getSession().getProtocol() + " / " + s.getSession().getCipherSuite());
                SwingUtilities.invokeLater(this::mostrarPanel);
                escucharTLS(in);
            } catch (SSLException e) {
                falloLogin("Fallo de seguridad TLS (certificado o protocolo no válido)", e);
            } catch (SocketTimeoutException e) {
                falloLogin("El servidor no respondió a tiempo", e);
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                falloLogin("No se pudo conectar con el servidor", e);
            }
        }, "monitor-login").start();
    }

    private void falloLogin(String texto, Exception e) {
        System.err.println("Monitor: " + texto + " (" + e + ")");
        SwingUtilities.invokeLater(() -> {
            avisoLogin(texto);
            botonEntrar.setEnabled(true);
        });
    }

    private void avisoLogin(String texto) {
        etiquetaLogin.setForeground(new Color(0xB3302F));
        etiquetaLogin.setText(texto);
        pack();
    }

    //Atiende lo que el servidor mande por TLS (aquí solo la tabla de estadísticas)
    private void escucharTLS(BufferedReader in) {
        try {
            String linea;
            while ((linea = in.readLine()) != null) {
                JsonObject m = JsonParser.parseString(linea).getAsJsonObject();
                if (m.get("tipo").getAsString().equals("estadisticas")) {
                    SwingUtilities.invokeLater(() -> mostrarEstadisticas(m));
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("Monitor: conexión TLS cerrada: " + e.getMessage());
        }
        SwingUtilities.invokeLater(() -> lEnlace.setText("Sesión TLS cerrada"));
    }

    // ---------------------------------------------------------------- Interfaz

    private void mostrarPanel() {
        JPanel datos = new JPanel(new GridLayout(0, 2, 8, 4));
        datos.add(new JLabel("Jugadores conectados:"));
        datos.add(lJugadores);
        datos.add(new JLabel("Torneo en curso:"));
        datos.add(lTorneo);
        datos.add(new JLabel("Juego:"));
        datos.add(lJuego);
        datos.add(new JLabel("Ronda:"));
        datos.add(lRonda);
        datos.add(new JLabel("Partidas sin terminar:"));
        datos.add(lPartidas);
        datos.add(new JLabel("Enlace UDP:"));
        datos.add(lEnlace);

        anuncios.setEditable(false);
        JScrollPane scroll = new JScrollPane(anuncios);
        scroll.setBorder(BorderFactory.createTitledBorder("Anuncios del torneo (multicast)"));

        JButton botonStats = new JButton("Ver estadísticas");
        botonStats.addActionListener(e -> {
            JsonObject m = new JsonObject();
            m.addProperty("tipo", "estadisticas");
            salidaTLS.println(m);
        });

        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        p.add(datos, BorderLayout.NORTH);
        p.add(scroll, BorderLayout.CENTER);
        p.add(botonStats, BorderLayout.SOUTH);

        setTitle("Monitor - " + usuario);
        setContentPane(p);
        pack();
        setLocationRelativeTo(null);

        iniciarTelemetria();
        escucharMulticast();
    }

    private void mostrarEstadisticas(JsonObject m) {
        if (!m.has("filas") || !m.has("columnas")) {
            JOptionPane.showMessageDialog(this, m.get("mensaje").getAsString());
            return;
        }
        JsonArray cols = m.getAsJsonArray("columnas");
        String[] nombres = new String[cols.size()];
        for (int i = 0; i < nombres.length; i++) {
            nombres[i] = cols.get(i).getAsString();
        }
        DefaultTableModel modelo = new DefaultTableModel(nombres, 0);
        for (var fila : m.getAsJsonArray("filas")) {
            JsonArray f = fila.getAsJsonArray();
            Object[] celdas = new Object[f.size()];
            for (int i = 0; i < celdas.length; i++) {
                celdas[i] = f.get(i).getAsString();
            }
            modelo.addRow(celdas);
        }
        JScrollPane sp = new JScrollPane(new JTable(modelo));
        sp.setPreferredSize(new Dimension(520, 220));
        JOptionPane.showMessageDialog(this, sp, "Estadísticas de los jugadores", JOptionPane.PLAIN_MESSAGE);
    }

    // ---------------------------------------------------------------- UDP (telemetría)

    private void iniciarTelemetria() {
        try {
            direccionServidor = InetAddress.getByName(Config.HOST);
            udp = new DatagramSocket(); //sin connect(): cada datagrama lleva su destino
        } catch (IOException e) {
            lEnlace.setText("No se pudo abrir UDP");
            return;
        }
        telemetria = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "monitor-telemetria");
            t.setDaemon(true);
            return t;
        });
        telemetria.scheduleWithFixedDelay(this::consultarEstado, 0, 2, TimeUnit.SECONDS);
    }

    /* Pregunta "estado" por UDP: envía, espera con timeout y reintenta si no llega respuesta. */
    private void consultarEstado() {
        final int mio = ++seq;
        JsonObject q = new JsonObject();
        q.addProperty("tipo", "estado");
        q.addProperty("usuario", usuario);
        q.addProperty("token", token);
        q.addProperty("seq", mio);
        byte[] datos = q.toString().getBytes(StandardCharsets.UTF_8);
        DatagramPacket envio = new DatagramPacket(datos, datos.length, direccionServidor, Config.PUERTO_UDP);

        byte[] buffer = new byte[1024];
        DatagramPacket respuesta = new DatagramPacket(buffer, buffer.length);
        try {
            for (int intento = 1; intento <= Config.UDP_REINTENTOS; intento++) {
                if (!Config.simularPerdida()) {
                    udp.send(envio);
                }
                long limite = System.currentTimeMillis() + Config.UDP_TIMEOUT_MS;
                int restante;
                while ((restante = (int) (limite - System.currentTimeMillis())) > 0) {
                    udp.setSoTimeout(restante);
                    try {
                        respuesta.setLength(buffer.length);
                        udp.receive(respuesta);
                        JsonObject r = JsonParser.parseString(new String(respuesta.getData(), 0,
                                respuesta.getLength(), StandardCharsets.UTF_8)).getAsJsonObject();
                        if (r.get("tipo").getAsString().equals("estado") && r.get("seq").getAsInt() == mio) {
                            SwingUtilities.invokeLater(() -> pintarEstado(r));
                            return;
                        }
                    } catch (SocketTimeoutException e) {
                        break; //se acabó el tiempo de este intento
                    } catch (RuntimeException e) {
                        //datagrama ajeno o dañado: se ignora
                    }
                }
            }
            SwingUtilities.invokeLater(() -> {
                lEnlace.setForeground(new Color(0xB3302F));
                lEnlace.setText("Sin respuesta (UDP)");
            });
        } catch (IOException e) {
            if (!udp.isClosed()) {
                System.err.println("Monitor UDP: " + e.getMessage());
            }
        }
    }

    private void pintarEstado(JsonObject r) {
        lJugadores.setText(r.get("jugadores").getAsString());
        lTorneo.setText(r.get("torneoEnCurso").getAsBoolean() ? "Sí" : "No");
        lJuego.setText(r.get("juego").getAsString());
        lRonda.setText(r.get("ronda").getAsString());
        lPartidas.setText(r.get("partidasPendientes").getAsString());
        lEnlace.setForeground(new Color(0x17724B));
        lEnlace.setText("OK");
    }

    // ---------------------------------------------------------------- Multicast

    private void escucharMulticast() {
        Thread hilo = new Thread(() -> {
            try {
                msocket = new MulticastSocket(Config.PUERTO_MULTICAST);
                grupo = new InetSocketAddress(InetAddress.getByName(Config.GRUPO_MULTICAST), Config.PUERTO_MULTICAST);
                interfaz = Config.interfazMulticast();
                msocket.joinGroup(grupo, interfaz);
                byte[] buffer = new byte[1024];
                DatagramPacket paquete = new DatagramPacket(buffer, buffer.length);
                while (!msocket.isClosed()) {
                    paquete.setLength(buffer.length);
                    msocket.receive(paquete);
                    String texto = new String(paquete.getData(), 0, paquete.getLength(), StandardCharsets.UTF_8);
                    SwingUtilities.invokeLater(() -> {
                        anuncios.append(texto + "\n");
                        anuncios.setCaretPosition(anuncios.getDocument().getLength());
                    });
                }
            } catch (IOException e) {
                if (msocket == null || !msocket.isClosed()) {
                    System.err.println("Monitor MULTICAST: " + e.getMessage());
                }
            } finally {
                cerrarMulticast();
            }
        }, "monitor-multicast");
        hilo.setDaemon(true);
        hilo.start();
    }

    private synchronized void cerrarMulticast() {
        if (msocket == null || msocket.isClosed()) {
            return;
        }
        try {
            if (grupo != null) {
                msocket.leaveGroup(grupo, interfaz);
            }
        } catch (IOException ignored) {
        }
        msocket.close();
    }

    private void cerrar() {
        if (telemetria != null) {
            telemetria.shutdownNow();
        }
        if (udp != null) {
            udp.close();
        }
        cerrarMulticast();
        try {
            if (tls != null) {
                tls.close();
            }
        } catch (IOException ignored) {
        }
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            //se queda con el aspecto por defecto
        }
        SwingUtilities.invokeLater(() -> new Monitor().setVisible(true));
    }
}
