/*Este es el servidor principal, se ocupa para todas las comunicaciones entre clientes
 * y el manejo de usuarios*/


import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Servidor {
    public static final int PUERTO = 5000;

    //usuarios registrados (usuario -> contraseña), ConcurrentHashMap porque lo usan varios hilos a la vez
    private static final Map<String, String> usuarios = new ConcurrentHashMap<>();

    public static void main (String[] args) {
        System.out.println("TCP: Servidor encargado de la sesión de los usuarios");

        //usuarios de prueba
        usuarios.put("ana", "1234");
        usuarios.put("luis", "abcd");

        try (ServerSocket serverSocket = new ServerSocket(PUERTO)) {
            System.out.println("TCP: Socket creado");

            //el servidor nunca deja de aceptar clientes
            while (true) {
                Socket clientSocket = serverSocket.accept(); //conexión del cliente aceptada

                //cada cliente se atiende en su propio hilo
                Thread hilo = new Thread(new ManejadorCliente(clientSocket));
                hilo.start();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    //Se encarga de atender a un solo cliente
    private static class ManejadorCliente implements Runnable {
        private final Socket clientSocket;

        public ManejadorCliente(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        @Override
        public void run() {
            String clientIP = clientSocket.getInetAddress().getHostAddress();
            System.out.println("TCP: Cliente conectado desde la IP "
                    + clientIP);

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

                    //revisar si el usuario existe y la contraseña coincide
                    if (contrasenia.equals(usuarios.get(usuario))) {
                        respuesta.addProperty("estado", "ok");
                        respuesta.addProperty("mensaje", "Sesión iniciada correctamente");
                    } else {
                        respuesta.addProperty("estado", "error");
                        respuesta.addProperty("mensaje", "Usuario o contraseña incorrectos");
                    }
                } catch (JsonSyntaxException | IllegalStateException | NullPointerException e) {
                    //el mensaje no era un JSON válido o le faltaron campos
                    respuesta.addProperty("estado", "error");
                    respuesta.addProperty("mensaje", "Petición inválida");
                }

                out.println(respuesta.toString());
            } catch (IOException e) {
                //si falla un cliente, el servidor y los demás clientes siguen
                System.err.println("TCP: Error con el cliente " + clientIP + ": " + e.getMessage());
            }
            System.out.println("TCP: Cliente " + clientIP + " desconectado");
        }
    }
}