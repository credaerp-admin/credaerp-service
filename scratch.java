import com.saitech.pos.dao.TaxReportDAO;
import java.time.LocalDate;
import java.util.Map;
import java.math.BigDecimal;

public class scratch {
    public static void main(String[] args) {
        TaxReportDAO dao = new TaxReportDAO();
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 4, 30);
        
        Map<String, BigDecimal> out = dao.getGSTOverallSummary(start, end);
        Map<String, BigDecimal> in = dao.getITCOverallSummary(start, end);
        
        System.out.println("Output Tax: " + out.get("total_tax"));
        System.out.println("ITC Available: " + in.get("itc_available"));
        System.out.println("ITC Reversed: " + in.get("itc_reversed"));
    }
}
