package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.dao.QuotationDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.Quotation;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.User;
import com.saitech.pos.model.VariantResolution;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.util.FeatureFlags;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class RemoteBillingSessionServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Map<String, List<JsonNode>> sentByDevice;
    private AtomicBoolean activeShift;
    private List<SaleInvoice> savedInvoices;
    private List<SaleInvoice> printedInvoices;
    private RemoteBillingSessionService service;

    @Test
    void remoteCheckoutUsesSupportedRetailChannelSnapshots() {
        BusinessVertical previous = FeatureFlags.getVertical();
        try {
            FeatureFlags.init(BusinessVertical.CLOTHING);
            Customer wholesale = new Customer();
            wholesale.setCustomerType("WHOLESALE");
            assertEquals("WHOLESALE", RemoteBillingSessionService.resolveSalesChannel(wholesale));

            Customer retail = new Customer();
            retail.setCustomerType("RETAIL");
            assertEquals("RETAIL", RemoteBillingSessionService.resolveSalesChannel(retail));
        } finally {
            FeatureFlags.init(previous);
        }
    }

    @BeforeEach
    void setUp() {
        sentByDevice = new ConcurrentHashMap<>();
        activeShift = new AtomicBoolean(true);
        savedInvoices = new ArrayList<>();
        printedInvoices = new ArrayList<>();

        Item itemA = new Item();
        itemA.setId(101);
        itemA.setBarcode("111111");
        itemA.setName("Paracetamol 500mg");
        itemA.setMrp(new BigDecimal("100.00"));
        itemA.setSellingRate(new BigDecimal("100.00"));
        itemA.setTaxPercentage(new BigDecimal("12.00"));
        itemA.setCurrentStock(50);

        Item itemB = new Item();
        itemB.setId(102);
        itemB.setBarcode("222222");
        itemB.setName("Cough Syrup");
        itemB.setMrp(new BigDecimal("200.00"));
        itemB.setSellingRate(new BigDecimal("200.00"));
        itemB.setTaxPercentage(new BigDecimal("12.00"));
        itemB.setCurrentStock(30);

        ItemDAO stubItemDAO = new ItemDAO() {
            @Override
            public VariantResolution findVariantByBarcode(String barcode) {
                return null;
            }

            @Override
            public Item findByBarcode(String barcode) {
                if ("111111".equals(barcode)) return itemA;
                if ("222222".equals(barcode)) return itemB;
                return null;
            }

            @Override
            public List<ItemBatch> getBatchesForSale(int itemId, Integer advanceOrderId) {
                return List.of();
            }
        };

        ItemVariantDAO stubVariantDAO = new ItemVariantDAO();

        CustomerDAO stubCustomerDAO = new CustomerDAO() {
            @Override
            public Customer getCustomerByPhone(String phone) {
                if ("9876543210".equals(phone)) {
                    Customer c = new Customer();
                    c.setId(77);
                    c.setName("Ravi Kumar");
                    c.setPhone("9876543210");
                    return c;
                }
                return null;
            }

            @Override
            public boolean saveCustomer(Customer customer) {
                if (customer.getId() <= 0) {
                    customer.setId(88);
                }
                return true;
            }
        };

        DayClosureDAO stubDayClosureDAO = new DayClosureDAO() {
            @Override
            public boolean hasActiveShift() {
                return activeShift.get();
            }
        };

        SaleDAO stubSaleDAO = new SaleDAO() {
            @Override
            public SaleReturn getCreditNoteByNo(String returnNo) {
                return null;
            }
        };

        QuotationDAO stubQuotationDAO = new QuotationDAO() {
            @Override
            public int createQuotation(Quotation quotation) {
                quotation.setId(1);
                quotation.setQuotationNo("QT-001");
                return 1;
            }
        };

        SaleService stubSaleService = new SaleService() {
            @Override
            public int processSale(SaleInvoice invoice, boolean printRequested) {
                int id = savedInvoices.size() + 1;
                invoice.setId(id);
                invoice.setInvoiceNo("INV-M-" + id);
                savedInvoices.add(invoice);
                return id;
            }
        };

        User desktopUser = new User();
        desktopUser.setId(9);
        desktopUser.setUsername("cashier1");

        CompanySettings cs = new CompanySettings();
        cs.setPharmacyName("Creda Test Pharmacy");
        cs.setStateCode("29");

        service = new RemoteBillingSessionService(
                stubItemDAO,
                stubVariantDAO,
                stubCustomerDAO,
                stubDayClosureDAO,
                stubSaleDAO,
                stubQuotationDAO,
                stubSaleService,
                null,
                new TaxCalculationService(),
                () -> desktopUser,
                () -> cs,
                (deviceId, json) -> {
                    try {
                        JsonNode n = MAPPER.readTree(json);
                        sentByDevice.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(n);
                    } catch (Exception e) {
                        fail(e);
                    }
                },
                new RemoteBillingSessionService.PrintBridge() {
                    @Override
                    public void printInvoice(SaleInvoice invoice) {
                        printedInvoices.add(invoice);
                    }

                    @Override
                    public File generateInvoicePdf(SaleInvoice invoice) {
                        return null;
                    }

                    @Override
                    public File generateQuotationPdf(Quotation quotation) {
                        return null;
                    }
                },
                Runnable::run
        );
    }

    @Test
    void testTwoDevicesMaintainIsolatedCartsAndMessages() throws Exception {
        service.handleScan("phone-1", "Counter Phone 1",
                MAPPER.readTree("{\"barcode\":\"111111\",\"qty\":2}"));
        service.handleScan("phone-2", "Counter Phone 2",
                MAPPER.readTree("{\"barcode\":\"222222\",\"qty\":1}"));

        assertTrue(service.hasActiveCart("phone-1"));
        assertTrue(service.hasActiveCart("phone-2"));

        assertEquals(1, service.getSession("phone-1").getBillItemsSnapshot().size());
        assertEquals("Paracetamol 500mg", service.getSession("phone-1").getBillItemsSnapshot().get(0).getItemName());
        assertEquals(new BigDecimal("200.00"), service.getSession("phone-1").getLastTotals().totalNet());

        assertEquals(1, service.getSession("phone-2").getBillItemsSnapshot().size());
        assertEquals("Cough Syrup", service.getSession("phone-2").getBillItemsSnapshot().get(0).getItemName());
        assertEquals(new BigDecimal("200.00"), service.getSession("phone-2").getLastTotals().totalNet());

        // Messages are targeted strictly per device
        List<JsonNode> phone1Msgs = sentByDevice.get("phone-1");
        List<JsonNode> phone2Msgs = sentByDevice.get("phone-2");
        assertTrue(phone1Msgs.stream().noneMatch(m -> "Cough Syrup".equals(m.path("itemName").asText())));
        assertTrue(phone2Msgs.stream().noneMatch(m -> "Paracetamol 500mg".equals(m.path("itemName").asText())));

        // Clearing phone-1 leaves phone-2 untouched
        service.handleClearCart("phone-1", "Counter Phone 1");
        assertFalse(service.hasActiveCart("phone-1"));
        assertTrue(service.hasActiveCart("phone-2"));
    }

    @Test
    void testClosedShiftBlocksHeadlessScanWithTargetedShiftClosed() throws Exception {
        activeShift.set(false);
        service.handleScan("phone-1", "Phone 1", MAPPER.readTree("{\"barcode\":\"111111\",\"qty\":1}"));

        assertFalse(service.hasActiveCart("phone-1"));
        List<JsonNode> msgs = sentByDevice.get("phone-1");
        assertNotNull(msgs);
        assertEquals("SHIFT_CLOSED", msgs.get(0).path("type").asText());
        assertNull(sentByDevice.get("phone-2"));
    }

    @Test
    void testWalkInCreditSaleIsBlocked() throws Exception {
        service.handleScan("phone-1", "Phone 1", MAPPER.readTree("{\"barcode\":\"111111\",\"qty\":1}"));
        sentByDevice.get("phone-1").clear();

        service.handleCheckout("phone-1", "Phone 1", MAPPER.readTree("{\"paymentMode\":\"Credit\"}"));

        assertEquals(0, savedInvoices.size());
        assertTrue(service.hasActiveCart("phone-1"));
        JsonNode err = sentByDevice.get("phone-1").get(0);
        assertEquals("ERROR", err.path("type").asText());
        assertTrue(err.path("message").asText().contains("registered customer"));
    }

    @Test
    void testCheckoutAttributionAndSilentBackgroundPrint() throws Exception {
        service.handleScan("phone-1", "Aisle Phone", MAPPER.readTree("{\"barcode\":\"111111\",\"qty\":2}"));
        service.handleUpdateDiscount("phone-1", "Aisle Phone",
                MAPPER.readTree("{\"barcode\":\"111111\",\"discountPercent\":10.0}"));

        assertEquals(new BigDecimal("180.00"), service.getSession("phone-1").getLastTotals().totalNet());

        sentByDevice.get("phone-1").clear();
        service.handleCheckout("phone-1", "Aisle Phone",
                MAPPER.readTree("{\"paymentMode\":\"UPI\",\"customerPhone\":\"9876543210\"}"));

        assertEquals(1, savedInvoices.size());
        SaleInvoice saved = savedInvoices.get(0);
        assertEquals("INV-M-1", saved.getInvoiceNo());
        assertEquals(9, saved.getCreatedBy());
        assertEquals("cashier1", saved.getCreatedByUsername());
        assertEquals("Generated from Mobile POS (Device: Aisle Phone)", saved.getNotes());
        assertEquals(new BigDecimal("180"), saved.getNetAmount());
        assertFalse(service.hasActiveCart("phone-1"));

        JsonNode billMsg = sentByDevice.get("phone-1").stream()
                .filter(m -> "BILL_GENERATED".equals(m.path("type").asText()))
                .findFirst()
                .orElseThrow();
        assertEquals("INV-M-1", billMsg.path("invoiceNo").asText());
        assertEquals(180.0, billMsg.path("grandTotal").asDouble(), 0.01);

        // Trigger silent background print via BILL_ACTION
        assertTrue(service.handleBillAction("phone-1", "INV-M-1", "PRINT"));
        assertEquals(1, printedInvoices.size());
        assertEquals("INV-M-1", printedInvoices.get(0).getInvoiceNo());
    }
}
