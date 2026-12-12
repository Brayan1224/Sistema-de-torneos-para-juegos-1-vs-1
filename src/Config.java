/* Lee config/red.properties (o la carpeta indicada con -Dconfig.dir=...).
 * Prioridad de cada valor: variable de entorno > propiedad -D > archivo > valor por defecto.
 * Asi no hay puertos, IPs ni contraseñas escritos en el código. */

import java.io.IOException;
import java.io.InputStream;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

public final class Config {
    private static final Properties ARCHIVO = new Properties();

    static {
        Path ruta = Paths.get(System.getProperty("config.dir", "config"), "red.properties");
        try (InputStream in = Files.newInputStream(ruta)) {
            ARCHIVO.load(in);
        } catch (IOException e) {
            System.err.println("CONFIG: no se pudo leer " + ruta.toAbsolutePath()
                    + " (" + e.getMessage() + "). Se usan valores por defecto.");
        }
    }

    private Config() {
    }

    public static String get(String clave, String porDefecto) {
        String env = System.getenv(clave.toUpperCase().replace('.', '_'));
        if (env != null && !env.isEmpty()) {
            return env;
        }
        String prop = System.getProperty(clave);
        if (prop != null && !prop.isEmpty()) {
            return prop;
        }
        String valor = ARCHIVO.getProperty(clave);
        return (valor == null || valor.trim().isEmpty()) ? porDefecto : valor.trim();
    }

    public static int getInt(String clave, int porDefecto) {
        try {
            return Integer.parseInt(get(clave, String.valueOf(porDefecto)));
        } catch (NumberFormatException e) {
            System.err.println("CONFIG: valor no numérico en '" + clave + "', se usa " + porDefecto);
            return porDefecto;
        }
    }

    public static boolean getBool(String clave, boolean porDefecto) {
        return Boolean.parseBoolean(get(clave, String.valueOf(porDefecto)));
    }

    // Accesos directos a lo más usado
    public static final String HOST = get("servidor.host", "127.0.0.1");
    public static final int PUERTO_TLS = getInt("puerto.tls", 5000);
    public static final int PUERTO_UDP = getInt("puerto.udp", 9999);
    public static final String GRUPO_MULTICAST = get("multicast.grupo", "228.5.6.7");
    public static final int PUERTO_MULTICAST = getInt("multicast.puerto", 9877);
    public static final int UDP_TIMEOUT_MS = getInt("udp.timeoutMs", 700);
    public static final int UDP_REINTENTOS = getInt("udp.reintentos", 5);

    /* Para demostrar la tolerancia a pérdidas: con udp.perdidaSimulada=0.3 se descarta el 30 %
     * de los datagramas UDP que envía este proceso (0 = funcionamiento normal). */
    private static final double PERDIDA_SIMULADA = Math.max(0, Math.min(1,
            parsear(get("udp.perdidaSimulada", "0"))));
    private static double parsear(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final java.util.Random AZAR = new java.util.Random();

    public static boolean simularPerdida() {
        return PERDIDA_SIMULADA > 0 && AZAR.nextDouble() < PERDIDA_SIMULADA;
    }

    /* Interfaz de red para multicast (multicast.interfaz). null = la predeterminada del sistema. */
    public static NetworkInterface interfazMulticast() {
        String nombre = get("multicast.interfaz", "");
        if (nombre.isEmpty()) {
            return null;
        }
        try {
            NetworkInterface ni = NetworkInterface.getByName(nombre);
            if (ni == null) {
                System.err.println("CONFIG: no existe la interfaz '" + nombre + "', se usa la predeterminada");
            }
            return ni;
        } catch (SocketException e) {
            System.err.println("CONFIG: error leyendo la interfaz '" + nombre + "': " + e.getMessage());
            return null;
        }
    }
}
