/* Lista las interfaces de red con soporte multicast, para poner su nombre en multicast.interfaz. */
import java.net.NetworkInterface;
import java.util.Collections;

public class ListarInterfaces {
    public static void main(String[] args) throws Exception {
        System.out.println("Interfaces con multicast (usa el NOMBRE en config/red.properties -> multicast.interfaz):");
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (ni.isUp() && ni.supportsMulticast()) {
                System.out.println("  nombre=" + ni.getName() + "   (" + ni.getDisplayName() + ")"
                        + (ni.isLoopback() ? "  [loopback]" : ""));
            }
        }
    }
}
