import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public class ClearMaster {
    public static void main(String[] args) {
        try (Connection c = DriverManager.getConnection("jdbc:postgresql://localhost:5432/pos_db", "postgres", "")) {
            try (Statement s = c.createStatement()) {
                s.execute("TRUNCATE TABLE medicine_master CASCADE");
                System.out.println("medicine_master cleared successfully.");
            }
        } catch(Exception e) {
            e.printStackTrace();
        }
    }
}
