/*Versión con ventana del cliente, los jugadores la usan para iniciar sesión
 * y participar en el torneo. Se conecta directo al Servidor por TCP.
 * En esta versión, cuando le toca una partida, el jugador tiene un botón
 * "¡Gané!" para avisar al servidor que ganó.*/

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
import java.awt.Color;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.concurrent.ExecutionException;

public class Cliente extends JFrame {
    private static final String HOST_SERVIDOR = "127.0.0.1";
    private static final int PUERTO_SERVIDOR = 5000;

    private final JTextField campoUsuario = new JTextField(18);
    private final JPasswordField campoContrasenia = new JPasswordField(18);
    private final JButton botonLogin = new JButton("Iniciar sesión");
    private final JLabel etiquetaResultado = new JLabel(" ", SwingConstants.CENTER);

    //elementos de la sala de espera (se crean cuando el login sale bien)
    private JLabel etiquetaSala;
    private JButton botonGane;

    //la conexión se queda abierta después del login para hablar con el servidor
    private Socket socket;
    private BufferedReader entrada;
    private PrintWriter salida;

    public Cliente() {
        super("Entrar a la sala");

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
        c.insets = new Insets(8, 0, 0, 0);
        panel.add(etiquetaResultado, c);

        //al presionar el botón (o Enter) se inicia sesión
        botonLogin.addActionListener(e -> iniciarSesion());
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
                        mostrarSala(usuario);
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
        Socket nuevo = new Socket(HOST_SERVIDOR, PUERTO_SERVIDOR);

        try {
            PrintWriter escritor = new PrintWriter(nuevo.getOutputStream(), true);
            BufferedReader lector = new BufferedReader(new InputStreamReader(nuevo.getInputStream()));

            //armar el JSON con los datos del login
            JsonObject mensaje = new JsonObject();
            mensaje.addProperty("usuario", usuario);
            mensaje.addProperty("contrasenia", contrasenia);

            System.out.println("Enviando mensaje al servidor: " + mensaje);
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
        sala.setBorder(BorderFactory.createEmptyBorder(32, 40, 32, 40));

        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;

        JLabel saludo = new JLabel("Hola, " + usuario, SwingConstants.CENTER);
        saludo.setFont(saludo.getFont().deriveFont(Font.BOLD, 22f));
        c.gridy = 0;
        c.insets = new Insets(0, 0, 12, 0);
        sala.add(saludo, c);

        etiquetaSala = new JLabel("Esperando a que inicie el torneo...", SwingConstants.CENTER);
        c.gridy = 1;
        c.insets = new Insets(0, 0, 0, 0);
        sala.add(etiquetaSala, c);

        //el botón solo se activa cuando al jugador le toca una partida
        botonGane = new JButton("¡Gané!");
        botonGane.setFont(botonGane.getFont().deriveFont(Font.BOLD, 15f));
        botonGane.setEnabled(false);
        botonGane.addActionListener(e -> avisarVictoria());
        c.gridy = 2;
        c.insets = new Insets(18, 0, 0, 0);
        sala.add(botonGane, c);

        setTitle("Sala de espera");
        setContentPane(sala);
        pack();
        setLocationRelativeTo(null);
    }

    //Le avisa al servidor que este jugador ganó su partida
    private void avisarVictoria() {
        botonGane.setEnabled(false); //solo se puede avisar una vez por partida

        JsonObject mensaje = new JsonObject();
        mensaje.addProperty("tipo", "gane");
        salida.println(mensaje.toString());
        System.out.println("Enviado al servidor: " + mensaje);

        etiquetaSala.setForeground(Color.DARK_GRAY);
        etiquetaSala.setText("Avisando al servidor...");
        pack();
    }

    //Se queda esperando los avisos del servidor en otro hilo
    private void escucharServidor() {
        Thread hilo = new Thread(() -> {
            try {
                String linea;
                while ((linea = entrada.readLine()) != null) {
                    JsonObject aviso = JsonParser.parseString(linea).getAsJsonObject();
                    String tipo = aviso.has("tipo") ? aviso.get("tipo").getAsString() : "";
                    String texto = aviso.get("mensaje").getAsString();

                    SwingUtilities.invokeLater(() -> mostrarAviso(tipo, texto));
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

    //Muestra en la sala lo que mandó el servidor y activa o apaga el botón según el caso
    private void mostrarAviso(String tipo, String texto) {
        Color color;
        boolean puedeGanar = false;

        switch (tipo) {
            case "inicio":
            case "campeon":
                color = new Color(0x17724B); //verde
                break;
            case "partida":
                color = new Color(0x17724B);
                puedeGanar = true; //le toca jugar, se habilita el botón
                break;
            case "eliminado":
                color = new Color(0xB3302F); //rojo
                break;
            default: //espera, fin, etc.
                color = Color.DARK_GRAY;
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