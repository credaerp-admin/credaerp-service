package com.saitech.pos.controller;

import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import static org.testfx.util.WaitForAsyncUtils.waitForFxEvents;
import org.testfx.api.FxRobot;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

public class PurchaseControllerTest extends BaseControllerTest {
    private static final DateTimeFormatter EXPIRY_FORMATTER = DateTimeFormatter.ofPattern("MM/yy");

    @Mock
    private ItemDAO itemDAO;
    @Mock
    private VendorDAO vendorDAO;
    @Mock
    private PurchaseDAO purchaseDAO;
    @Mock
    private DayClosureDAO dayClosureDAO;

    private PurchaseController controller;

    @BeforeEach
    public void setup() throws Exception {
        controller = new PurchaseController();

        lenient().when(vendorDAO.getVendorsPage(null, 0, 30)).thenReturn(Collections.emptyList());
        lenient().when(dayClosureDAO.hasActiveShift()).thenReturn(true);

        java.lang.reflect.Field itemDaoField = PurchaseController.class.getDeclaredField("itemDAO");
        itemDaoField.setAccessible(true);
        itemDaoField.set(controller, itemDAO);

        java.lang.reflect.Field vendorDaoField = PurchaseController.class.getDeclaredField("vendorDAO");
        vendorDaoField.setAccessible(true);
        vendorDaoField.set(controller, vendorDAO);

        java.lang.reflect.Field purchaseDaoField = PurchaseController.class.getDeclaredField("purchaseDAO");
        purchaseDaoField.setAccessible(true);
        purchaseDaoField.set(controller, purchaseDAO);

        java.lang.reflect.Field dayClosureDaoField = PurchaseController.class.getDeclaredField("dayClosureDAO");
        dayClosureDaoField.setAccessible(true);
        dayClosureDaoField.set(controller, dayClosureDAO);

        controller = loadFXML("/fxml/purchase.fxml", controller);
    }

    @Test
    public void testNetCalculationLogic() throws Exception {
        // Inputs
        TextField qtyField = getField(controller, "qtyField");
        TextField freeQtyField = getField(controller, "freeQtyField");
        TextField rateField = getField(controller, "rateField");
        TextField cgstField = getField(controller, "cgstPercentField");
        TextField sgstField = getField(controller, "sgstPercentField");
        TextField discField = getField(controller, "cashDiscountField");
        TextField batchField = getField(controller, "batchField");
        ComboBox<String> taxModeComboBox = getField(controller, "taxModeComboBox");
        
        // Mock item selection
        Item mockItem = new Item();
        mockItem.setId(1);
        mockItem.setName("Paracetamol");
        mockItem.setBarcode("123456");
        java.lang.reflect.Field selectedItemField = PurchaseController.class.getDeclaredField("selectedItem");
        selectedItemField.setAccessible(true);
        selectedItemField.set(controller, mockItem);

        // Fill fields
        qtyField.setText("100");
        freeQtyField.setText("10"); // 10 free
        rateField.setText("10.00"); // 1000 total
        discField.setText("100.00"); // 100 cash discount
        cgstField.setText("9"); // 9% CGST
        sgstField.setText("9"); // 9% SGST = 18% total tax on 900 = 162
        batchField.setText("B1");
        ((TextField)getField(controller, "expiryField")).setText(LocalDate.now().plusMonths(6).format(EXPIRY_FORMATTER));
        new FxRobot().interact(() -> taxModeComboBox.getSelectionModel().select("Exclusive"));
        // Expiry handled via DatePicker (can leave null for test logic if not validated strictly)

        // Trigger add (business logic check) - must run on FX thread
        new FxRobot().interact(() -> {
            controller.addPurchaseItem();
        });
        waitForFxEvents();

        PurchaseItem added = controller.purchaseTable.getItems().get(0);

        // The UI accepts GST-inclusive net rate; purchase_rate stores the
        // ex-GST taxable base used by the accounting layer.
        assertEquals(new BigDecimal("847.00").setScale(2), added.getPurchaseRate().multiply(new BigDecimal(added.getQuantity())).setScale(2));
        assertEquals(new BigDecimal("100.00").setScale(2), added.getDiscountAmount().setScale(2));
        assertEquals(new BigDecimal("134.46").setScale(2), added.getTaxAmount().setScale(2));
        assertEquals(new BigDecimal("881.46").setScale(2), added.getNetAmount().setScale(2));
        assertEquals(10, added.getFreeQuantity());
        
        // Check UI labels
        Label netTotalLabel = getField(controller, "netTotalLabel");
        assertEquals("Rs. 881.00", netTotalLabel.getText());
    }

    @Test
    public void testInclusiveModeDoesNotStripDerivedPurchaseRateTwice() throws Exception {
        TextField qtyField = getField(controller, "qtyField");
        TextField rateField = getField(controller, "rateField");
        TextField cgstField = getField(controller, "cgstPercentField");
        TextField sgstField = getField(controller, "sgstPercentField");
        TextField batchField = getField(controller, "batchField");
        ComboBox<String> taxModeComboBox = getField(controller, "taxModeComboBox");

        Item mockItem = new Item();
        mockItem.setId(1);
        mockItem.setName("Paracetamol");
        mockItem.setBarcode("123456");
        java.lang.reflect.Field selectedItemField = PurchaseController.class.getDeclaredField("selectedItem");
        selectedItemField.setAccessible(true);
        selectedItemField.set(controller, mockItem);

        qtyField.setText("100");
        rateField.setText("133.93");
        cgstField.setText("6");
        sgstField.setText("6");
        batchField.setText("B1");
        ((TextField) getField(controller, "expiryField")).setText(LocalDate.now().plusMonths(6).format(EXPIRY_FORMATTER));
        new FxRobot().interact(() -> taxModeComboBox.getSelectionModel().select("Inclusive"));

        new FxRobot().interact(controller::addPurchaseItem);
        waitForFxEvents();

        PurchaseItem added = controller.purchaseTable.getItems().get(0);
        assertEquals(new BigDecimal("119.58"), added.getPurchaseRate().setScale(2));
        assertEquals(new BigDecimal("13392.96"), added.getNetAmount().setScale(2));
    }

    @Test
    public void testManualPurchaseRateIsNotOverwrittenByMrpAutoCalculation() throws Exception {
        TextField rateField = getField(controller, "rateField");
        TextField mrpField = getField(controller, "mrpField");
        TextField cgstField = getField(controller, "cgstPercentField");
        TextField sgstField = getField(controller, "sgstPercentField");

        new FxRobot().interact(() -> {
            cgstField.setText("6");
            sgstField.setText("6");
            rateField.setText("150.00");
            mrpField.setText("250.00");
        });
        waitForFxEvents();

        assertEquals("150.00", rateField.getText());
    }

}
