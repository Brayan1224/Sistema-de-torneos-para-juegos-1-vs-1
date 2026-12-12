/*Conexión a PostgreSQL. Los datos se pueden cambiar sin tocar el código con las variables
 * de entorno BD_URL, BD_USUARIO y BD_PASSWORD o config/red.properties (ver Config).
 * Requiere el driver JDBC de PostgreSQL (postgresql-xx.jar) en el classpath del proyecto.*/

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class ConexionBD {

    private static final String URL = Config.get("bd.url", "jdbc:postgresql://localhost:5433/competenciatorneos");
    private static final String USER = Config.get("bd.usuario", "postgres");
    private static final String PASSWORD = Config.get("bd.password", "server");

    static {
        //si la base no responde, que no se quede esperando para siempre (segundos)
        DriverManager.setLoginTimeout(5);
    }

    public static Connection getConexion() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }
}