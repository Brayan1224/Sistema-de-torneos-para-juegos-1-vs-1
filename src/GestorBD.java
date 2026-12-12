/*Todas las consultas a la base de datos (PostgreSQL). Ningun metodo lanza excepciones
 * hacia afuera: si la base falla, se avisa en consola y se devuelve un valor de error
 * (-1, false, null o lista vacía) para que el servidor siga funcionando.
 *
 * Lo que guarda:
 *  - usuarios: registro, inicio de sesión (contraseña con PBKDF2 + sal) y si están en línea.
 *  - torneos:  uno por cada vez que el servidor presiona "Iniciar torneo", con su campeón.
 *  - partidas: cada duelo de cada ronda, con ganador, motivo y fechas.
 *  - partida_jugadores: puntaje y resultado de cada jugador en cada partida.*/

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class GestorBD {

    //resultado especial de validarCredenciales cuando la base de datos no responde
    public static final String ERROR_BD = "ERROR_BD";

    private static final int ITERACIONES_HASH = 120_000;

    //  Contraseñas: PBKDF2 con sal aleatoria ("pbkdf2$iteraciones$sal$hash")

    public static String hashPassword(String password) {
        byte[] sal = new byte[16];
        new SecureRandom().nextBytes(sal);
        byte[] hash = pbkdf2(password, sal, ITERACIONES_HASH, 256);
        return "pbkdf2$" + ITERACIONES_HASH + "$"
                + Base64.getEncoder().encodeToString(sal) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }

    public static boolean verificarPassword(String password, String guardado) {
        try {
            String[] p = guardado.split("\\$");
            if (p.length != 4 || !p[0].equals("pbkdf2")) {
                return false;
            }
            int iteraciones = Integer.parseInt(p[1]);
            byte[] sal = Base64.getDecoder().decode(p[2]);
            byte[] esperado = Base64.getDecoder().decode(p[3]);
            byte[] calculado = pbkdf2(password, sal, iteraciones, esperado.length * 8);
            return MessageDigest.isEqual(esperado, calculado); //comparación en tiempo constante
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] pbkdf2(String password, byte[] sal, int iteraciones, int bits) {
        try {
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return f.generateSecret(new PBEKeySpec(password.toCharArray(), sal, iteraciones, bits)).getEncoded();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    //Logica de usuarios

    //Registra un usuario nuevo. Devuelve "OK", "DUPLICADO", "INVALIDO" o "ERROR"
    public static String registrarUsuarioDetallado(String username, String password, String rol) {
        if (username == null || username.isEmpty() || username.length() > 30
                || username.matches(".*[\\s|:].*")
                || password == null || password.isEmpty()
                || !("JUGADOR".equals(rol) || "ADMIN".equals(rol))) {
            return "INVALIDO";
        }

        String sql = "INSERT INTO usuarios (username, password_hash, rol) VALUES (?, ?, ?)";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, hashPassword(password));
            ps.setString(3, rol);
            ps.executeUpdate();
            return "OK";
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) { //llave duplicada
                return "DUPLICADO";
            }
            System.err.println("BD: Error al registrar usuario: " + e.getMessage());
            return "ERROR";
        }
    }

    //Revisa usuario y contraseña. Devuelve "id_usuario:rol", null si son incorrectos
    //o ERROR_BD si no se pudo consultar la base. (No marca al usuario en línea: eso lo hace el servidor
    //después de revisar que no tenga ya una sesión abierta.)
    public static String validarCredenciales(String username, String password) {
        String sql = "SELECT id_usuario, rol, password_hash FROM usuarios WHERE username = ?";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && verificarPassword(password, rs.getString("password_hash"))) {
                    return rs.getInt("id_usuario") + ":" + rs.getString("rol");
                }
            }
            return null;
        } catch (SQLException e) {
            System.err.println("BD: Error en login: " + e.getMessage());
            return ERROR_BD;
        }
    }

    public static void marcarEnLinea(int idUsuario, boolean enLinea) {
        String sql = "UPDATE usuarios SET en_linea = ? WHERE id_usuario = ?";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, enLinea);
            ps.setInt(2, idUsuario);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("BD: Error al actualizar en_linea: " + e.getMessage());
        }
    }

    //Al arrancar el servidor: si se cerró mal, nadie puede seguir "en línea"
    public static void resetearEnLinea() {
        try (Connection conn = ConexionBD.getConexion();
             Statement st = conn.createStatement()) {
            st.executeUpdate("UPDATE usuarios SET en_linea = FALSE WHERE en_linea");
        } catch (SQLException e) {
            System.err.println("BD: No se pudo conectar a la base de datos: " + e.getMessage());
        }
    }

    //Logica de torneos

    //Crea el torneo (ya en curso) y devuelve su id, o -1 si falla
    public static int crearTorneo(String nombre, String tipoJuego, int numJugadores) {
        String sql = "INSERT INTO torneos (nombre, tipo_juego, num_jugadores, estado) "
                + "VALUES (?, ?, ?, 'EN_CURSO') RETURNING id_torneo";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, nombre);
            ps.setString(2, tipoJuego);
            ps.setInt(3, numJugadores);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            System.err.println("BD: Error al crear torneo: " + e.getMessage());
        }
        return -1;
    }

    //Cierra el torneo con su campeón (idCampeon puede ser null si se canceló)
    public static void finalizarTorneo(int idTorneo, Integer idCampeon) {
        String sql = "UPDATE torneos SET estado = ?, id_campeon = ?, fecha_fin = CURRENT_TIMESTAMP "
                + "WHERE id_torneo = ?";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, idCampeon != null ? "FINALIZADO" : "CANCELADO");
            if (idCampeon != null) {
                ps.setInt(2, idCampeon);
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setInt(3, idTorneo);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("BD: Error al finalizar torneo: " + e.getMessage());
        }
    }

    //Crea una partida ya en curso dentro de un torneo y devuelve su id, o -1 si falla
    public static int crearPartida(String codigoSala, Integer idTorneo, int ronda) {
        String sql = "INSERT INTO partidas (codigo_sala, id_torneo, ronda, estado, fecha_inicio) "
                + "VALUES (?, ?, ?, 'EN_CURSO', CURRENT_TIMESTAMP) RETURNING id_partida";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, codigoSala);
            if (idTorneo != null) {
                ps.setInt(2, idTorneo);
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setInt(3, ronda);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            System.err.println("BD: Error al crear partida: " + e.getMessage());
        }
        return -1;
    }

    //Registra a los dos jugadores de una partida
    public static boolean unirJugadoresPartida(int idPartida, int idUsuario1, int idUsuario2) {
        String sql = "INSERT INTO partida_jugadores (id_partida, id_usuario) VALUES (?, ?)";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idPartida);
            ps.setInt(2, idUsuario1);
            ps.addBatch();
            ps.setInt(1, idPartida);
            ps.setInt(2, idUsuario2);
            ps.addBatch();
            ps.executeBatch();
            return true;
        } catch (SQLException e) {
            System.err.println("BD: Error al unir jugadores: " + e.getMessage());
            return false;
        }
    }

    //Crea la partida Y registra a sus dos jugadores en UNA sola transacción:
    //o se guarda todo o no se guarda nada (rollback). Devuelve el id de la partida o -1.
    public static int crearPartidaConJugadores(String codigoSala, int idTorneo, int ronda,
                                               int idUsuario1, int idUsuario2) {
        String sqlPartida = "INSERT INTO partidas (codigo_sala, id_torneo, ronda, estado, fecha_inicio) "
                + "VALUES (?, ?, ?, 'EN_CURSO', CURRENT_TIMESTAMP) RETURNING id_partida";
        String sqlJugador = "INSERT INTO partida_jugadores (id_partida, id_usuario) VALUES (?, ?)";
        try (Connection conn = ConexionBD.getConexion()) {
            conn.setAutoCommit(false);
            try (PreparedStatement psP = conn.prepareStatement(sqlPartida);
                 PreparedStatement psJ = conn.prepareStatement(sqlJugador)) {
                psP.setString(1, codigoSala);
                psP.setInt(2, idTorneo);
                psP.setInt(3, ronda);
                int idPartida;
                try (ResultSet rs = psP.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("La BD no devolvió el id de la partida");
                    }
                    idPartida = rs.getInt(1);
                }
                for (int idUsuario : new int[]{idUsuario1, idUsuario2}) {
                    psJ.setInt(1, idPartida);
                    psJ.setInt(2, idUsuario);
                    psJ.addBatch();
                }
                psJ.executeBatch();
                conn.commit();
                return idPartida;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            System.err.println("BD: Error al crear partida (rollback): " + e.getMessage());
            return -1;
        }
    }

    //Guarda el resultado de un duelo 1 vs 1
    public static void finalizarPartida(int idPartida, int idGanador, int idPerdedor,
                                        int ptsGanador, int ptsPerdedor, String motivo) {
        String sqlPartida = "UPDATE partidas SET estado = 'FINALIZADA', id_ganador = ?, motivo_fin = ?, "
                + "fecha_fin = CURRENT_TIMESTAMP WHERE id_partida = ? AND estado <> 'FINALIZADA'";
        String sqlJugador = "UPDATE partida_jugadores SET puntaje = ?, resultado = ? "
                + "WHERE id_partida = ? AND id_usuario = ?";

        try (Connection conn = ConexionBD.getConexion()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps1 = conn.prepareStatement(sqlPartida);
                 PreparedStatement ps2 = conn.prepareStatement(sqlJugador)) {

                ps1.setInt(1, idGanador);
                ps1.setString(2, motivo);
                ps1.setInt(3, idPartida);
                if (ps1.executeUpdate() == 0) {
                    conn.rollback(); //ya estaba finalizada
                    return;
                }

                ps2.setInt(1, ptsGanador);
                ps2.setString(2, "GANADOR");
                ps2.setInt(3, idPartida);
                ps2.setInt(4, idGanador);
                ps2.executeUpdate();

                ps2.setInt(1, ptsPerdedor);
                ps2.setString(2, "PERDEDOR");
                ps2.setInt(3, idPartida);
                ps2.setInt(4, idPerdedor);
                ps2.executeUpdate();

                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            System.err.println("BD: Error al finalizar partida: " + e.getMessage());
        }
    }

    //Stats

    //Una fila por jugador: {usuario, partidas, victorias, derrotas, puntos, torneos ganados}.
    //Devuelve null si no se pudo consultar la base.
    public static List<String[]> obtenerEstadisticas() {
        String sql = "SELECT username, partidas_jugadas, victorias, derrotas, puntos_totales, torneos_ganados "
                + "FROM vista_estadisticas_jugadores "
                + "ORDER BY torneos_ganados DESC, victorias DESC, username";
        List<String[]> filas = new ArrayList<>();
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                filas.add(new String[]{
                        rs.getString("username"),
                        String.valueOf(rs.getInt("partidas_jugadas")),
                        String.valueOf(rs.getInt("victorias")),
                        String.valueOf(rs.getInt("derrotas")),
                        String.valueOf(rs.getInt("puntos_totales")),
                        String.valueOf(rs.getInt("torneos_ganados"))
                });
            }
            return filas;
        } catch (SQLException e) {
            System.err.println("BD: Error al consultar estadísticas: " + e.getMessage());
            return null;
        }
    }
}