package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.controller.ExpiryIssueController.ExpiryItem;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

public class ExpiryReportControllerTest extends BaseControllerTest {

    @Mock
    private ItemDAO itemDAO;

    @InjectMocks
    private ExpiryIssueController expiryIssueController;

    private TableView<ExpiryItem> expiryTable;

    @BeforeEach
    public void setup() throws Exception {
        expiryIssueController = loadFXML("/fxml/expiry_issue.fxml", null);
        
        expiryTable = lookup("#expiryTable");

        // Inject mock DAO
        Field daoField = ExpiryIssueController.class.getDeclaredField("itemDAO");
        daoField.setAccessible(true);
        daoField.set(expiryIssueController, itemDAO);
    }

    @Test
    public void testShowExpiredItems() {
        ItemBatch expired = new ItemBatch();
        expired.setItemName("Expired Med");
        expired.setExpiryDate(LocalDate.now().minusDays(10));
        expired.setMrp(new BigDecimal("100.00"));
        expired.setQuantity(5);

        when(itemDAO.getExpiringSoonBatches(30)).thenReturn(Arrays.asList(expired));
        
        expiryIssueController.initialize();
        
        assertEquals(1, expiryTable.getItems().size());
        ExpiryItem item = expiryTable.getItems().get(0);
        assertEquals("Expired Med", item.getItemName());
    }

    @Test
    public void testShowExpiringSoonItems() {
        ItemBatch soon = new ItemBatch();
        soon.setItemName("Soon Med");
        soon.setExpiryDate(LocalDate.now().plusDays(10));
        soon.setMrp(new BigDecimal("150.00"));
        soon.setQuantity(2);
        when(itemDAO.getExpiringSoonBatches(30)).thenReturn(Arrays.asList(soon));

        expiryIssueController.loadExpiryData(30);
        
        assertEquals(1, expiryTable.getItems().size());
        ExpiryItem item = expiryTable.getItems().get(0);
        assertEquals("Soon Med", item.getItemName());
    }
}
