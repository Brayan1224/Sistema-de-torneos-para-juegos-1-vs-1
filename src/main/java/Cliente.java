/*Los jugadores usan un cliente para emparejarse con otros*/

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.Scanner;

public class Cliente {
    public static void main(String[] args){
        String hostServidor = "127.0.0.1";
        int puertoServidor = 5000;

        System.out.println("CLIENTE TCP INICIADO");

        try(
                Socket socket = new Socket(hostServidor, puertoServidor);
                PrintWriter salida = new PrintWriter(socket.getOutputStream(), true);
                BufferedReader entrada = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        ) {
            System.out.println("Conexión establecida con el servidor");

            //msjs a enviar a traves de la red
            Scanner sc = new Scanner(System.in);

            System.out.println("Proporcione el usuario: ");
            String usuario = sc.nextLine();
            System.out.println("Proporcione la contraseña: ");
            String contrasenia = sc.nextLine();

            //armar el JSON con los datos del login
            JsonObject mensaje = new JsonObject();
            mensaje.addProperty("usuario", usuario);
            mensaje.addProperty("contrasenia", contrasenia);

            System.out.println("Enviando mensaje al servidor: " + mensaje);
            salida.println(mensaje.toString()); //toString() lo deja en una sola línea

            //Esperar respuesta
            String respuestaTexto = entrada.readLine();
            System.out.println("Respuesta recibida: " + respuestaTexto);

            //convertir la respuesta a JSON para leer sus campos
            JsonObject respuesta = JsonParser.parseString(respuestaTexto).getAsJsonObject();
            String estado = respuesta.get("estado").getAsString();
            String texto = respuesta.get("mensaje").getAsString();

            if (estado.equals("ok")) {
                System.out.println("Login exitoso: " + texto);
            } else {
                System.out.println("Login fallido: " + texto);
            }
        } catch (IOException ioe){
            System.err.println("Error del cliente: " + ioe.getMessage());
        }
        System.out.println("CLIENTE TCP FINALIZADO");
    }
}