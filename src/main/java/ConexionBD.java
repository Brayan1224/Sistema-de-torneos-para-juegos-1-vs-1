/*Conexión a PostgreSQL. Los datos se pueden cambiar sin tocar el código con las variables
 * de entorno BD_URL, BD_USUARIO y BD_PASSWORD (si no existen se usan los valores de abajo).
 * Requiere el driver JDBC de PostgreSQL (postgresql-xx.jar) en el classpath del proyecto.*/

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class ConexionBD {

    private static final String URL = valor("BD_URL", "jdbc:postgresql://localhost:5433/competenciatorneos");
    private static final String USER = valor("BD_USUARIO", "postgres");
    private static final String PASSWORD = valor("BD_PASSWORD", "server");

    static {
        //si la base no responde, que no se quede esperando para siempre (segundos)
        DriverManager.setLoginTimeout(5);
    }

    private static String valor(String variable, String porDefecto) {
        String v = System.getenv(variable);
        return (v == null || v.isEmpty()) ? porDefecto : v;
    }

    public static Connection getConexion() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }
}