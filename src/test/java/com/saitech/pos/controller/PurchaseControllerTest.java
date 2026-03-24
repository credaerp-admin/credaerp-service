package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseItem;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import static org.testfx.util.WaitForAsyncUtils.waitForFxEvents;
import org.testfx.api.FxRobot;

import java.math.BigDecimal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

public class PurchaseControllerTest extends BaseControllerTest {

    @Mock
    private ItemDAO itemDAO;
    @Mock
    private VendorDAO vendorDAO;
    @Mock
    private PurchaseDAO purchaseDAO;

    private PurchaseController controller;

    @Test
    public void testNetCalculationLogic() throws Exception {
        controller = loadFXML("/fxml/purchase.fxml", null);
        
        // Manual injection of mocks (as per project pattern)
        java.lang.reflect.Field itemDaoField = PurchaseController.class.getDeclaredField("itemDAO");
        itemDaoField.setAccessible(true);
        itemDaoField.set(controller, itemDAO);

        // Inputs
        TextField qtyField = getField(controller, "qtyField");
        TextField freeQtyField = getField(controller, "freeQtyField");
        TextField rateField = getField(controller, "rateField");
        TextField cgstField = getField(controller, "cgstPercentField");
        TextField sgstField = getField(controller, "sgstPercentField");
        TextField discField = getField(controller, "discountPercentField");
        TextField batchField = getField(controller, "batchField");
        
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
        discField.setText("10"); // 10% disc = 100
        cgstField.setText("9"); // 9% CGST
        sgstField.setText("9"); // 9% SGST = 18% total tax on 900 = 162
        batchField.setText("B1");
        ((javafx.scene.control.DatePicker)getField(controller, "expiryDatePicker")).setValue(java.time.LocalDate.now().plusMonths(6));
        // Expiry handled via DatePicker (can leave null for test logic if not validated strictly)

        // Trigger add (business logic check) - must run on FX thread
        new FxRobot().interact(() -> {
            controller.addPurchaseItem();
        });
        waitForFxEvents();

        PurchaseItem added = controller.purchaseTable.getItems().get(0);

        assertEquals(new BigDecimal("1000.00").setScale(2), added.getPurchaseRate().multiply(new BigDecimal(added.getQuantity())).setScale(2));
        assertEquals(new BigDecimal("100.00").setScale(2), added.getDiscountAmount().setScale(2));
        assertEquals(new BigDecimal("162.00").setScale(2), added.getTaxAmount().setScale(2));
        assertEquals(new BigDecimal("1062.00").setScale(2), added.getNetAmount().setScale(2));
        assertEquals(10, added.getFreeQuantity());
        
        // Check UI labels
        Label netTotalLabel = getField(controller, "netTotalLabel");
        assertEquals("Rs. 1062.00", netTotalLabel.getText());
    }

}
