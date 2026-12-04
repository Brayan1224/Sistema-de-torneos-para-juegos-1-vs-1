/*Este es el servidor principal, se ocupa para todas las comunicaciones entre clientes
 * y el manejo de usuarios. Tiene una ventana donde aparecen los jugadores conectados
 * y un botón para iniciar la partida*/


import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Servidor extends JFrame {
    public static final int PUERTO = 5000;

    //mínimo de jugadores conectados para poder iniciar (ponle 2 cuando ya no estés probando solo)
    public static final int MIN_JUGADORES = 2;

    //usuarios registrados
    private final Map<String, String> usuarios = new ConcurrentHashMap<>();

    //jugadores con la sesión abierta
    private final Map<String, PrintWriter> conectados = new ConcurrentHashMap<>();

    //elementos de la ventana
    private final DefaultListModel<String> modeloJugadores = new DefaultListModel<>();
    private final JList<String> listaJugadores = new JList<>(modeloJugadores);
    private final JLabel etiquetaEstado = new JLabel("Iniciando servidor...");
    private final JLabel etiquetaContador = new JLabel();
    private final JButton botonIniciar = new JButton("Iniciar");

    public Servidor() {
        super("Servidor");

        //usuarios de prueba
        usuarios.put("ana", "1234");
        usuarios.put("luis", "abcd");

        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));

        //parte de arriba: título y estado del servidor
        JPanel arriba = new JPanel(new BorderLayout(0, 2));
        JLabel titulo = new JLabel("Sala de jugadores");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 22f));
        etiquetaEstado.setForeground(Color.GRAY);
        arriba.add(titulo, BorderLayout.NORTH);
        arriba.add(etiquetaEstado, BorderLayout.SOUTH);

        //centro: lista de jugadores conectados
        JPanel centro = new JPanel(new BorderLayout(0, 6));
        centro.add(etiquetaContador, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(listaJugadores);
        scroll.setPreferredSize(new java.awt.Dimension(320, 220));
        centro.add(scroll, BorderLayout.CENTER);

        //abajo: botón para iniciar
        botonIniciar.setFont(botonIniciar.getFont().deriveFont(Font.BOLD, 15f));
        botonIniciar.addActionListener(e -> iniciarPartida());

        panel.add(arriba, BorderLayout.NORTH);
        panel.add(centro, BorderLayout.CENTER);
        panel.add(botonIniciar, BorderLayout.SOUTH);

        actualizarContador();

        setContentPane(panel);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        pack();
        setLocationRelativeTo(null); //centrar la ventana

        //el servidor escucha en otro hilo para no congelar la ventana
        Thread hiloServidor = new Thread(this::escucharClientes);
        hiloServidor.start();
    }

    //Acepta clientes sin parar, cada uno se atiende en su propio hilo
    private void escucharClientes() {
        System.out.println("TCP: Servidor encargado de la sesión de los usuarios");

        try (ServerSocket serverSocket = new ServerSocket(PUERTO)) {
            System.out.println("TCP: Socket creado");
            SwingUtilities.invokeLater(() -> etiquetaEstado.setText("Escuchando en el puerto " + PUERTO));

            //el servidor nunca deja de aceptar clientes
            while (true) {
                Socket clientSocket = serverSocket.accept(); //conexión del cliente aceptada

                Thread hilo = new Thread(new ManejadorCliente(clientSocket));
                hilo.start();
            }
        } catch (IOException e) {
            System.err.println("TCP: Error del servidor: " + e.getMessage());
            SwingUtilities.invokeLater(() -> etiquetaEstado.setText("Error: " + e.getMessage()));
        }
    }

    //Le avisa a todos los jugadores conectados que la partida empezó
    private void iniciarPartida() {
        JsonObject aviso = new JsonObject();
        aviso.addProperty("tipo", "inicio");
        aviso.addProperty("mensaje", "¡La partida ha comenzado!");

        int jugadores;
        synchronized (conectados) {
            jugadores = conectados.size();
            for (PrintWriter out : conectados.values()) {
                out.println(aviso.toString());
            }
        }

        System.out.println("TCP: Partida iniciada con " + jugadores + " jugadores");
        etiquetaEstado.setText("Partida iniciada con " + jugadores + " jugadores");
    }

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

    //Muestra cuántos hay y deja presionar "Iniciar" solo si ya son suficientes
    private void actualizarContador() {
        int total = modeloJugadores.size();
        etiquetaContador.setText("Jugadores conectados: " + total);
        botonIniciar.setEnabled(total >= MIN_JUGADORES);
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
            System.out.println("TCP: Cliente conectado desde la IP "
                    + clientIP);

            String usuarioSesion = null; //queda con valor solo si el login salió bien

            try (
                    Socket socket = clientSocket; //se cierra solo al terminar
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream())
                    );

                    PrintWriter out = new PrintWriter(socket.getOutputStream(), true)
            ) {
                //iniciar sesión
                String peticion = in.readLine();
                System.out.println("TCP: Cliente " + clientIP + " mandó " + peticion);

                JsonObject respuesta = new JsonObject();

                try {
                    //convertir el texto recibido a un objeto JSON
                    JsonObject datos = JsonParser.parseString(peticion).getAsJsonObject();
                    String usuario = datos.get("usuario").getAsString();
                    String contrasenia = datos.get("contrasenia").getAsString();

                    //synchronized para que "Iniciar" no mande nada antes de la respuesta del login
                    synchronized (conectados) {
                        if (!contrasenia.equals(usuarios.get(usuario))) {
                            respuesta.addProperty("estado", "error");
                            respuesta.addProperty("mensaje", "Usuario o contraseña incorrectos");
                        } else if (conectados.containsKey(usuario)) {
                            respuesta.addProperty("estado", "error");
                            respuesta.addProperty("mensaje", "Ese usuario ya tiene la sesión abierta");
                        } else {
                            respuesta.addProperty("estado", "ok");
                            respuesta.addProperty("mensaje", "Sesión iniciada correctamente");
                            conectados.put(usuario, out);
                            usuarioSesion = usuario;
                        }
                        out.println(respuesta.toString());
                    }
                } catch (JsonSyntaxException | IllegalStateException | NullPointerException e) {
                    //el mensaje no era un JSON válido o le faltaron campos
                    respuesta.addProperty("estado", "error");
                    respuesta.addProperty("mensaje", "Petición inválida");
                    out.println(respuesta.toString());
                }

                if (usuarioSesion != null) {
                    jugadorEntro(usuarioSesion);

                    //mantener la conexión abierta hasta que el cliente se desconecte
                    while (in.readLine() != null) {
                        //por ahora el cliente no manda nada más
                    }
                }
            } catch (IOException e) {
                //si falla un cliente, el servidor y los demás clientes siguen
                System.err.println("TCP: Error con el cliente " + clientIP + ": " + e.getMessage());
            } finally {
                if (usuarioSesion != null) {
                    conectados.remove(usuarioSesion);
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