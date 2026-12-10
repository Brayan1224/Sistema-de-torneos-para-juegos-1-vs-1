/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */

/**
 *
 * @author jonyx
 */
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;

public class GestorBD {

    // Genera el hash SHA-256 para guardar y validar contraseñas
    public static String sha256(String texto) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(texto.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // 1. Registrar usuario nuevo (rol: "JUGADOR" o "ADMIN")
    public static String registrarUsuarioDetallado(String username, String password, String rol) {
        String sql = "INSERT INTO usuarios (username, password_hash, rol) VALUES (?, ?, ?)";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, sha256(password));
            ps.setString(3, rol);
            ps.executeUpdate();
            return "OK";
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                return "DUPLICADO";
            }
            System.err.println("Error al registrar usuario: " + e.getMessage());
            return "ERROR";
        }
    }

    // 2. Validar inicio de sesión (devuelve "id_usuario:rol" o null si falla)
    public static String iniciarSesion(String username, String password) {
        String sqlSelect = "SELECT id_usuario, rol FROM usuarios WHERE username = ? AND password_hash = ?";
        String sqlOnline = "UPDATE usuarios SET en_linea = TRUE WHERE id_usuario = ?";

        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sqlSelect)) {
            ps.setString(1, username);
            ps.setString(2, sha256(password));

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int id = rs.getInt("id_usuario");
                    String rol = rs.getString("rol");
                    try (PreparedStatement psUpd = conn.prepareStatement(sqlOnline)) {
                        psUpd.setInt(1, id);
                        psUpd.executeUpdate();
                    }
                    return id + ":" + rol;
                }
            }
        } catch (SQLException e) {
            System.err.println("Error en login: " + e.getMessage());
        }
        return null;
    }

    // 3. Marcar desconexión cuando se cierre el socket del cliente
    public static void cerrarSesion(int idUsuario) {
        String sql = "UPDATE usuarios SET en_linea = FALSE WHERE id_usuario = ?";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idUsuario);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Error al cerrar sesión: " + e.getMessage());
        }
    }

    // 4. Crear sala/partida y devolver su id_partida (-1 si falla)
    public static int crearPartida(String codigoSala, Integer idTorneo) {
        String sql = "INSERT INTO partidas (codigo_sala, id_torneo) VALUES (?, ?) RETURNING id_partida";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, codigoSala);
            if (idTorneo != null) {
                ps.setInt(2, idTorneo);
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt("id_partida");
            }
        } catch (SQLException e) {
            System.err.println("Error al crear partida: " + e.getMessage());
        }
        return -1;
    }

    // 5. Registrar entrada de un jugador a una partida
    public static boolean unirJugadorPartida(int idPartida, int idUsuario) {
        String sql = "INSERT INTO partida_jugadores (id_partida, id_usuario) VALUES (?, ?)";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, idPartida);
            ps.setInt(2, idUsuario);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            System.err.println("Error al unir jugador: " + e.getMessage());
            return false;
        }
    }

    // 6. Guardar resultado final de un duelo 1 vs 1
    public static void finalizarPartida(int idPartida, int idGanador, int idPerdedor, int ptsGanador, int ptsPerdedor) {
        String sqlPartida = "UPDATE partidas SET estado = 'FINALIZADA', id_ganador = ?, fecha_fin = CURRENT_TIMESTAMP WHERE id_partida = ?";
        String sqlJugador = "UPDATE partida_jugadores SET puntaje = ?, resultado = ? WHERE id_partida = ? AND id_usuario = ?";

        try (Connection conn = ConexionBD.getConexion()) {
            try (PreparedStatement ps1 = conn.prepareStatement(sqlPartida)) {
                ps1.setInt(1, idGanador);
                ps1.setInt(2, idPartida);
                ps1.executeUpdate();
            }
            try (PreparedStatement ps2 = conn.prepareStatement(sqlJugador)) {
                // Ganador
                ps2.setInt(1, ptsGanador);
                ps2.setString(2, "GANADOR");
                ps2.setInt(3, idPartida);
                ps2.setInt(4, idGanador);
                ps2.executeUpdate();

                // Perdedor
                ps2.setInt(1, ptsPerdedor);
                ps2.setString(2, "PERDEDOR");
                ps2.setInt(3, idPartida);
                ps2.setInt(4, idPerdedor);
                ps2.executeUpdate();
            }
        } catch (SQLException e) {
            System.err.println("Error al finalizar partida: " + e.getMessage());
        }
    }

    // 7. Consultar tabla de estadísticas lista para enviar por socket
    public static String obtenerEstadisticas() {
        StringBuilder sb = new StringBuilder();
        String sql = "SELECT username, partidas_jugadas, victorias, derrotas, rondas_ganadas_totales FROM vista_estadisticas_jugadores";
        try (Connection conn = ConexionBD.getConexion();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                sb.append(rs.getString("username"))
                  .append(" | PJ: ").append(rs.getInt("partidas_jugadas"))
                  .append(" | V: ").append(rs.getInt("victorias"))
                  .append(" | D: ").append(rs.getInt("derrotas"))
                  .append(" | Rondas: ").append(rs.getInt("rondas_ganadas_totales"))
                  .append("\n");
            }
        } catch (SQLException e) {
            return "Error al consultar estadísticas: " + e.getMessage();
        }
        return sb.length() > 0 ? sb.toString() : "Sin estadísticas registradas.";
    }
}
