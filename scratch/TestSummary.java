import com.saitech.pos.service.CADashboardService;
import com.saitech.pos.dto.DashboardSummary;
import com.saitech.pos.util.TenantContext;
import java.time.LocalDate;

public class TestSummary {
    public static void main(String[] args) {
        TenantContext.setCurrentTenantId(1);
        CADashboardService service = new CADashboardService();
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 4, 30);
        DashboardSummary summary = service.getSummary(start, end);
        System.out.println("Sales: " + summary.getTotalSales());
        System.out.println("Output Tax: " + summary.getOutputTax());
        System.out.println("Purchase: " + summary.getTotalPurchase());
        System.out.println("ITC: " + summary.getItcAvailable());
    }
}
