import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public class TestInit {
    public static void main(String[] args) {
        try {
            // Need to set up the DB driver
            Class.forName("org.postgresql.Driver");
            try (Connection c = DriverManager.getConnection("jdbc:postgresql://localhost:5432/pos_db", "postgres", "")) {
                System.out.println("Wait for app to test...");
            }
        } catch(Exception e) {
            e.printStackTrace();
        }
    }
}
