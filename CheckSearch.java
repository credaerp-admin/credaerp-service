import java.sql.*;

public class CheckSearch {
    public static void main(String[] args) {
        try (Connection c = DriverManager.getConnection("jdbc:postgresql://localhost:5432/pos_db", "postgres", "")) {
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM medicine_master LIMIT 3")) {
                ResultSetMetaData meta = rs.getMetaData();
                int cnt = meta.getColumnCount();
                while (rs.next()) {
                    for(int i=1; i<=cnt; i++) {
                        System.out.print(meta.getColumnName(i) + "=" + rs.getString(i) + ", ");
                    }
                    System.out.println();
                }
            }
        } catch(Exception e) {
            e.printStackTrace();
        }
    }
}
