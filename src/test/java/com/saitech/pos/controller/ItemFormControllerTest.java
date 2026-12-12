package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.dao.ManufacturerDAO;
import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.dao.MedicineMasterDAO;
import com.saitech.pos.dao.TaxDAO;
import com.saitech.pos.dao.UnitDAO;
import com.saitech.pos.model.Item;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.testfx.api.FxRobot;
import static org.testfx.util.WaitForAsyncUtils.waitForFxEvents;

import java.math.BigDecimal;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ItemFormControllerTest extends BaseControllerTest {

    @Mock
    private ItemDAO itemDAO;
    @Mock
    private CategoryDAO categoryDAO;
    @Mock
    private ManufacturerDAO manufacturerDAO;
    @Mock
    private BrandDAO brandDAO;
    @Mock
    private TaxDAO taxDAO;
    @Mock
    private UnitDAO unitDAO;
    @Mock
    private MedicineMasterDAO medicineMasterDAO;
    @Mock
    private HsnMasterDAO hsnMasterDAO;

    @InjectMocks
    private ItemFormController itemFormController;

    private TextField nameField;

    @BeforeEach
    public void setup() throws Exception {
        itemFormController = loadFXML("/fxml/item_form.fxml", null);
        
        nameField = getField(itemFormController, "nameField");

        // Inject mocks manually into the controller loaded by FXML
        injectMock("itemDAO", itemDAO);
        injectMock("categoryDAO", categoryDAO);
        injectMock("manufacturerDAO", manufacturerDAO);
        injectMock("brandDAO", brandDAO);
        injectMock("taxDAO", taxDAO);
        injectMock("unitDAO", unitDAO);
        injectMock("medicineMasterDAO", medicineMasterDAO);
        injectMock("hsnMasterDAO", hsnMasterDAO);
    }

    private void injectMock(String fieldName, Object mock) throws Exception {
        Field field = ItemFormController.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(itemFormController, mock);
    }

    @Test
    public void testSetItem() {
        Item item = new Item();
        item.setName("Test Medicine");
        
        itemFormController.setItem(item);
        
        assertEquals("Test Medicine", nameField.getText());
    }

    @Test
    public void testSetItemPharmaDetails() throws Exception {
        Item item = new Item();
        item.setRatio(new BigDecimal("10"));
        item.setLooseSale(true);
        item.setUnitCode("TAB");
        item.setMarkupPercentage(new BigDecimal("15.5"));
        item.setNote("Keep in cool place");
        item.setNetContent("10ml");
        
        itemFormController.setItem(item);
        
        TextField ratioField = getField(itemFormController, "ratioField");
        CheckBox looseSaleCheckBox = getField(itemFormController, "looseSaleCheckBox");
        TextField markupField = getField(itemFormController, "markupField");
        TextArea noteField = getField(itemFormController, "noteField");
        TextField netContentField = getField(itemFormController, "netContentField");

        assertEquals("10", ratioField.getText());
        assertTrue(looseSaleCheckBox.isSelected());
        assertEquals("15.5", markupField.getText());
        assertEquals("Keep in cool place", noteField.getText());
        assertEquals("10ml", netContentField.getText());
    }

    @Test
    public void testBuildManualHsnStatusMessageForFourDigitCode() {
        String message = ItemFormController.buildManualHsnStatusMessage("3004");
        assertTrue(message.contains("Prefer exact 6/8-digit HSN"));
    }

    @Test
    public void testGenerateBarcodeIsExplicitAndProducesInternalCode() throws Exception {
        TextField barcodeField = getField(itemFormController, "barcodeField");
        barcodeField.clear();

        itemFormController.handleGenerateBarcode();

        assertTrue(barcodeField.getText().matches("890\\d{9}"));
    }

}
