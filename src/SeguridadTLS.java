/* Todo lo de SSL/TLS (JSSE) en un solo lugar:
 *  - Servidor: SSLContext con el KeyStore (clave privada + certificado).
 *  - Clientes: SSLContext con el TrustStore (solo el certificado público del servidor).
 *  - Se fuerza TLS 1.3, cipher suites AEAD (AES-GCM) y, en el cliente, verificación del host. */

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SeguridadTLS {
    private SeguridadTLS() {
    }

    private static KeyStore cargar(String rutaClave, String passClave) throws IOException, GeneralSecurityException {
        KeyStore ks = KeyStore.getInstance("JKS");
        try (InputStream in = Files.newInputStream(Paths.get(Config.get(rutaClave, ""))) ) {
            ks.load(in, Config.get(passClave, "").toCharArray());
        }
        return ks;
    }

    private static SSLContext nuevoContexto() throws GeneralSecurityException {
        return SSLContext.getInstance("TLS");
    }

    public static SSLContext contextoServidor() throws IOException, GeneralSecurityException {
        KeyStore ks = cargar("tls.keystore", "tls.keystore.password");
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, Config.get("tls.keystore.password", "").toCharArray());
        SSLContext ctx = nuevoContexto();
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    public static SSLContext contextoCliente() throws IOException, GeneralSecurityException {
        KeyStore ts = cargar("tls.truststore", "tls.truststore.password");
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ts);
        SSLContext ctx = nuevoContexto();
        ctx.init(null, tmf.getTrustManagers(), null);
        return ctx;
    }

    //Protocolos y cipher suites configurados (solo los que la JVM realmente soporta)
    private static String[] protocolos() {
        return new String[]{Config.get("tls.protocolo", "TLSv1.3")};
    }

    private static String[] suites(String[] soportadas) {
        List<String> pedidas = Arrays.asList(Config.get("tls.cipherSuites", "").split("\\s*,\\s*"));
        List<String> validas = new ArrayList<>();
        List<String> sop = Arrays.asList(soportadas);
        for (String s : pedidas) {
            if (sop.contains(s)) {
                validas.add(s);
            }
        }
        return validas.isEmpty() ? null : validas.toArray(new String[0]);
    }

    public static SSLServerSocket crearServidor(SSLContext ctx, int puerto) throws IOException {
        SSLServerSocket ss = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(puerto);
        ss.setEnabledProtocols(protocolos());
        String[] s = suites(ss.getSupportedCipherSuites());
        if (s != null) {
            ss.setEnabledCipherSuites(s);
        }
        return ss;
    }

    /* Conecta como cliente con tiempo máximo de conexión y handshake inmediato.
     * Lanza SSLException (certificado no confiable, protocolo no soportado...) o
     * SocketTimeoutException (servidor no responde). */
    public static SSLSocket conectarCliente(SSLContext ctx) throws IOException {
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket();
        try {
            s.setEnabledProtocols(protocolos());
            String[] suites = suites(s.getSupportedCipherSuites());
            if (suites != null) {
                s.setEnabledCipherSuites(suites);
            }
            if (Config.getBool("tls.verificarHost", true)) {
                SSLParameters p = s.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS"); //comprueba CN/SAN contra el host
                s.setSSLParameters(p);
            }
            s.connect(new InetSocketAddress(Config.HOST, Config.PUERTO_TLS), Config.getInt("tls.timeoutConexionMs", 5000));
            s.setSoTimeout(Config.getInt("tls.timeoutLoginMs", 15000));
            s.startHandshake();
            return s;
        } catch (IOException | RuntimeException e) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
    }
}
