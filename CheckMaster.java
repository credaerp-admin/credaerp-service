import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public class CheckMaster {
    public static void main(String[] args) {
        try (Connection c = DriverManager.getConnection("jdbc:postgresql://localhost:5432/pos_db", "postgres", "")) {
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT count(*) FROM medicine_master")) {
                if (rs.next()) System.out.println("Medicine Rows: " + rs.getInt(1));
            }
        } catch(Exception e) {
            e.printStackTrace();
        }
    }
}
