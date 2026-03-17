import java.sql.*;
import com.saitech.pos.util.DatabaseUtil;

public class CheckSchema {
    public static void main(String[] args) throws Exception {
        try (Connection conn = DatabaseUtil.getConnection()) {
            checkTable(conn, "license_info");
            checkTable(conn, "app_user");
            checkTable(conn, "company_settings");
        }
    }

    private static void checkTable(Connection conn, String tableName) throws SQLException {
        try (ResultSet rs = conn.getMetaData().getColumns(null, null, tableName, "tenant_id")) {
            if (rs.next()) {
                System.out.println("Table " + tableName + " has tenant_id column.");
            } else {
                System.out.println("Table " + tableName + " MISSING tenant_id column!");
            }
        }
    }
}
