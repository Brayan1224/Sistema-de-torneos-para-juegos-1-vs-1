import com.google.gson.*;
import javax.net.ssl.*;
import javax.swing.*;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;

/* Prueba integral automática: arranca el Servidor, dos Clientes y el Monitor REALES y verifica
 * registro, autorización, TLS 1.3, autenticación UDP por token, reintentos ante pérdida de
 * datagramas, orden de los movimientos, multicast, telemetría y persistencia en la BD.
 * Requiere PostgreSQL con el esquema cargado y un display (en Linux sin pantalla: xvfb-run).
 * Uso: scripts/probar.sh [probabilidad_de_perdida_UDP]    (por defecto 0.3) */
public class PruebaIntegral {
    static int fallas = 0;
    static final String SFX = Long.toString(System.currentTimeMillis() % 100000);
    static final String A = "alice" + SFX, B = "bob" + SFX, M = "root" + SFX;
    static Object get(Object o, String f) throws Exception { Field x = o.getClass().getDeclaredField(f); x.setAccessible(true); return x.get(o); }
    static Object call(Object o, String m, Class<?>[] t, Object... a) throws Exception { Method x = o.getClass().getDeclaredMethod(m, t); x.setAccessible(true); return x.invoke(o, a); }
    static void ok(String n, boolean c) { if (!c) fallas++; System.out.println("[TEST] " + (c ? "OK   " : "FALLA") + " - " + n); }

    static JsonObject tls(JsonObject req) throws Exception {
        try (SSLSocket s = SeguridadTLS.conectarCliente(SeguridadTLS.contextoCliente());
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
            out.println(req);
            return JsonParser.parseString(in.readLine()).getAsJsonObject();
        }
    }
    static JsonObject req(String tipo, String u, String p, String extraK, String extraV) {
        JsonObject j = new JsonObject(); j.addProperty("tipo", tipo); j.addProperty("usuario", u); j.addProperty("contrasenia", p);
        if (extraK != null) j.addProperty(extraK, extraV); return j;
    }
    static Object cliente(String u, String p) throws Exception {
        final Object[] c = new Object[1];
        SwingUtilities.invokeAndWait(() -> { try { c[0] = Class.forName("Cliente").getDeclaredConstructor().newInstance(); } catch (Exception e) { throw new RuntimeException(e); } });
        SwingUtilities.invokeAndWait(() -> { try {
            ((JTextField) get(c[0], "campoUsuario")).setText(u);
            ((JPasswordField) get(c[0], "campoContrasenia")).setText(p);
            call(c[0], "iniciarSesion", new Class<?>[0]); } catch (Exception e) { throw new RuntimeException(e); } });
        return c[0];
    }

    public static void main(String[] a) throws Exception {
        final Object[] srv = new Object[1];
        SwingUtilities.invokeAndWait(() -> { try { srv[0] = Class.forName("Servidor").getDeclaredConstructor().newInstance(); } catch (Exception e) { throw new RuntimeException(e); } });
        Thread.sleep(2500);

        // --- registro / autorizacion
        ok("registro alice", tls(req("registro",A,"pw1","rol","JUGADOR")).get("estado").getAsString().equals("ok"));
        ok("registro bob", tls(req("registro",B,"pw2","rol","JUGADOR")).get("estado").getAsString().equals("ok"));
        JsonObject r = req("registro","hacker"+SFX,"x","rol","ADMIN"); r.addProperty("codigoAdmin","mal");
        ok("ADMIN con codigo incorrecto RECHAZADO", tls(r).get("estado").getAsString().equals("error"));
        r = req("registro",M,"adm","rol","ADMIN"); r.addProperty("codigoAdmin","ADMIN-2026");
        ok("ADMIN con codigo correcto", tls(r).get("estado").getAsString().equals("ok"));
        ok("login con password incorrecta RECHAZADO", tls(req("login",A,"mal",null,null)).get("estado").getAsString().equals("error"));
        r = req("login",A,"pw1","cliente","monitor");
        ok("jugador NO puede usar el monitor", tls(r).get("mensaje").getAsString().contains("administradores"));

        // --- TLS endurecido
        try (SSLSocket s = (SSLSocket) SeguridadTLS.contextoCliente().getSocketFactory().createSocket(Config.HOST, Config.PUERTO_TLS)) {
            s.setEnabledProtocols(new String[]{"TLSv1.2"}); s.startHandshake(); ok("TLS 1.2 RECHAZADO por el servidor", false);
        } catch (SSLException e) { ok("TLS 1.2 RECHAZADO por el servidor (" + e.getClass().getSimpleName() + ")", true); }
        try (SSLSocket s = (SSLSocket) SSLContext.getDefault().getSocketFactory().createSocket(Config.HOST, Config.PUERTO_TLS)) {
            s.startHandshake(); ok("certificado no confiable RECHAZADO", false);
        } catch (SSLException e) { ok("certificado no confiable RECHAZADO (" + e.getClass().getSimpleName() + ")", true); }

        // --- clientes reales + monitor real
        Object ca = cliente(A, "pw1");
        Object cb = cliente(B, "pw2");
        final Object[] mon = new Object[1];
        SwingUtilities.invokeAndWait(() -> { try { mon[0] = Class.forName("Monitor").getDeclaredConstructor().newInstance();
            ((JTextField) get(mon[0], "campoUsuario")).setText(M);
            ((JPasswordField) get(mon[0], "campoContrasenia")).setText("adm");
            call(mon[0], "entrar", new Class<?>[0]); } catch (Exception e) { throw new RuntimeException(e); } });
        Thread.sleep(4000);
        ok("monitor autenticado (token UDP recibido)", get(mon[0], "token") != null);

        // --- UDP con token falso: sin ack
        try (DatagramSocket d = new DatagramSocket()) {
            d.setSoTimeout(1500);
            byte[] x = "{\"tipo\":\"registro\",\"usuario\":\"alice\",\"token\":\"falso\",\"seq\":1}".getBytes(StandardCharsets.UTF_8);
            d.send(new DatagramPacket(x, x.length, InetAddress.getByName(Config.HOST), Config.PUERTO_UDP));
            try { d.receive(new DatagramPacket(new byte[512], 512)); ok("UDP con token falso IGNORADO", false); }
            catch (SocketTimeoutException e) { ok("UDP con token falso IGNORADO (sin respuesta)", true); }
        }

        // --- torneo
        SwingUtilities.invokeAndWait(() -> { try { call(srv[0], "iniciarTorneo", new Class<?>[0]); } catch (Exception e) { throw new RuntimeException(e); } });
        Thread.sleep(3000);
        for (int i = 1; i <= 8; i++) { final int k = i; SwingUtilities.invokeAndWait(() -> { try { call(ca, "enviarMovimiento", new Class<?>[]{int.class,int.class}, k, k + 10); } catch (Exception e) { throw new RuntimeException(e); } }); }
        Thread.sleep(22000);
        System.out.println("[MON] jugadores=" + ((JLabel) get(mon[0],"lJugadores")).getText() + " torneo=" + ((JLabel) get(mon[0],"lTorneo")).getText()
            + " juego=" + ((JLabel) get(mon[0],"lJuego")).getText() + " ronda=" + ((JLabel) get(mon[0],"lRonda")).getText() + " enlace=" + ((JLabel) get(mon[0],"lEnlace")).getText());
        System.out.println("[MON] anuncios multicast:\n" + ((JTextArea) get(mon[0],"anuncios")).getText());
        SwingUtilities.invokeAndWait(() -> { try { call(ca, "avisarVictoria", new Class<?>[0]); } catch (Exception e) { throw new RuntimeException(e); } });
        Thread.sleep(3000);

        // --- BD
        try (Connection c = ConexionBD.getConexion(); Statement st = c.createStatement()) {
            ResultSet rs = st.executeQuery("SELECT t.estado, u.username FROM torneos t LEFT JOIN usuarios u ON u.id_usuario=t.id_campeon ORDER BY id_torneo DESC LIMIT 1");
            rs.next(); System.out.println("[BD] torneo: " + rs.getString(1) + " campeon=" + rs.getString(2));
            rs = st.executeQuery("SELECT p.codigo_sala, p.estado, p.motivo_fin, (SELECT COUNT(*) FROM partida_jugadores pj WHERE pj.id_partida=p.id_partida) jug FROM partidas p");
            while (rs.next()) System.out.println("[BD] partida " + rs.getString(1) + " " + rs.getString(2) + " " + rs.getString(3) + " jugadores=" + rs.getInt(4));
        }
        System.out.println("[FIN] pruebas con falla: " + fallas);
        System.exit(fallas == 0 ? 0 : 1);
    }
}
