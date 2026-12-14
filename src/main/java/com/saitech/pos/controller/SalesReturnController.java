package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.geometry.Insets;
import javafx.util.Callback;
import java.math.BigDecimal;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SalesReturnController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(SalesReturnController.class);

    @FXML
    private TextField invoiceSearchField;
    @FXML
    private Button searchInvoiceBtn;
    @FXML
    private TableView<SaleItem> originalItemsTable;
    @FXML
    private TableColumn<SaleItem, String> itemNameCol;
    @FXML
    private TableColumn<SaleItem, String> batchCol;
    @FXML
    private TableColumn<SaleItem, java.time.LocalDate> expiryCol;
    @FXML
    private TableColumn<SaleItem, Integer> qtyCol;
    @FXML
    private TableColumn<SaleItem, Integer> freeQtyCol;
    @FXML
    private TableColumn<SaleItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<SaleItem, Void> actionCol;

    @FXML
    private TableView<SaleReturnItem> returnItemsTable;
    @FXML
    private TableColumn<SaleReturnItem, String> retItemNameCol;
    @FXML
    private TableColumn<SaleReturnItem, String> retBatchCol;
    @FXML
    private TableColumn<SaleReturnItem, Integer> retQtyCol;
    @FXML
    private TableColumn<SaleReturnItem, Integer> retFreeQtyCol;
    @FXML
    private TableColumn<SaleReturnItem, BigDecimal> retMrpCol;
    @FXML
    private TableColumn<SaleReturnItem, BigDecimal> retNetCol;
    @FXML
    private TableColumn<SaleReturnItem, Void> retActionCol;

    @FXML
    private Label returnTotalLabel;
    @FXML
    private ComboBox<String> refundModeCombo;
    @FXML
    private TextArea reasonField;
    @FXML
    private ProgressIndicator returnProgress;
    @FXML
    private Button processReturnBtn;
    @FXML
    private Button addSelectedReturnItemBtn;
    @FXML
    private Pagination originalPagination;

    private static final int ROWS_PER_PAGE = 10;

    private SaleDAO saleDAO = new SaleDAO();
    private com.saitech.pos.dao.DayClosureDAO dayClosureDAO = new com.saitech.pos.dao.DayClosureDAO();
    private SaleInvoice currentInvoice;
    private ObservableList<SaleItem> originalItems = FXCollections.observableArrayList();
    private ObservableList<SaleReturnItem> returnItems = FXCollections.observableArrayList();
    private final AtomicLong invoiceSearchRequestVersion = new AtomicLong();
    private final BooleanProperty uiBusy = new SimpleBooleanProperty(false);

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.SALE_RETURN, rootPane)) return;
        setupTables();
        setupPagination();
    }

    private void setupPagination() {
        if (originalPagination != null) {
            originalPagination.setPageFactory(this::createOriginalPage);
            originalPagination.setVisible(false);
            originalPagination.setManaged(false);
        }
    }

    private javafx.scene.Node createOriginalPage(int pageIndex) {
        if (originalItems == null || originalItems.isEmpty()) {
            originalItemsTable.setItems(FXCollections.observableArrayList());
            return new Label();
        }
        int fromIndex = pageIndex * ROWS_PER_PAGE;
        int toIndex = Math.min(fromIndex + ROWS_PER_PAGE, originalItems.size());
        
        if (fromIndex < originalItems.size()) {
            originalItemsTable.setItems(FXCollections.observableArrayList(originalItems.subList(fromIndex, toIndex)));
        }
        return new Label(); // Dummy to satisfy Pagination factory
    }

    private void setupTables() {
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        batchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        expiryCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
        expiryCol.setCellFactory(column -> new TableCell<SaleItem, java.time.LocalDate>() {
            @Override
            protected void updateItem(java.time.LocalDate item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")));
                }
            }
        });
        qtyCol.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(
                cell.getValue() == null ? 0 : cell.getValue().getTotalPieces()));
        freeQtyCol.setCellValueFactory(new PropertyValueFactory<>("freeQuantity"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));  // Using mrp instead of rate
        mrpCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());

        retItemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        retBatchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        retQtyCol.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(
                cell.getValue() == null ? 0 : cell.getValue().getTotalPieces()));
        retFreeQtyCol.setCellValueFactory(new PropertyValueFactory<>("freeQuantity"));
        retMrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));  // Using mrp
        retMrpCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        retNetCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        retNetCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());

        boolean isPharma = FeatureFlags.isPharmacy();
        String itemTerm = FeatureFlags.getItemTerm();
        itemNameCol.setText(itemTerm + " Name");
        retItemNameCol.setText(itemTerm + " Name");

        if (!isPharma) {
            batchCol.setVisible(false);
            expiryCol.setVisible(false);
            retBatchCol.setVisible(false);
            freeQtyCol.setVisible(false);
            retFreeQtyCol.setVisible(false);

            TableColumn<SaleItem, String> variantCol = new TableColumn<>("Variant");
            variantCol.setCellValueFactory(new PropertyValueFactory<>("variantName"));
            variantCol.setPrefWidth(120);
            originalItemsTable.getColumns().add(2, variantCol);

            TableColumn<SaleReturnItem, String> retVariantCol = new TableColumn<>("Variant");
            retVariantCol.setCellValueFactory(new PropertyValueFactory<>("variantName"));
            retVariantCol.setPrefWidth(120);
            returnItemsTable.getColumns().add(2, retVariantCol);
        }

        addButtonToTable();
        addRemoveButtonToTable();
        enableRowDoubleClickAdd();
        bindSelectionActions();
        setupRefundModes();
    }

    private void setupRefundModes() {
        if (refundModeCombo != null) {
            refundModeCombo.setItems(FXCollections.observableArrayList("Credit Note"));
            refundModeCombo.setValue("Credit Note");
            refundModeCombo.setDisable(false);
        }
    }

    private void bindSelectionActions() {
        if (addSelectedReturnItemBtn != null) {
            addSelectedReturnItemBtn.disableProperty().bind(uiBusy.or(originalItemsTable.getSelectionModel()
                    .selectedItemProperty().isNull()));
        }
        if (returnProgress != null) {
            returnProgress.visibleProperty().bind(uiBusy);
            returnProgress.managedProperty().bind(uiBusy);
        }
        if (processReturnBtn != null) {
            processReturnBtn.disableProperty().bind(uiBusy);
        }
        if (searchInvoiceBtn != null) {
            searchInvoiceBtn.disableProperty().bind(uiBusy);
        }
        if (originalPagination != null) {
            originalPagination.disableProperty().bind(uiBusy);
        }
        if (invoiceSearchField != null) {
            invoiceSearchField.disableProperty().bind(uiBusy);
        }
        if (originalItemsTable != null) {
            originalItemsTable.disableProperty().bind(uiBusy);
        }
        if (returnItemsTable != null) {
            returnItemsTable.disableProperty().bind(uiBusy);
        }
        if (reasonField != null) {
            reasonField.disableProperty().bind(uiBusy);
        }
    }

    private void enableRowDoubleClickAdd() {
        originalItemsTable.setRowFactory(tableView -> {
            TableRow<SaleItem> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    addToReturn(row.getItem());
                }
            });
            return row;
        });
    }

    private void addButtonToTable() {
        Callback<TableColumn<SaleItem, Void>, TableCell<SaleItem, Void>> cellFactory = new Callback<TableColumn<SaleItem, Void>, TableCell<SaleItem, Void>>() {
            @Override
            public TableCell<SaleItem, Void> call(final TableColumn<SaleItem, Void> param) {
                final TableCell<SaleItem, Void> cell = new TableCell<SaleItem, Void>() {
                    private final Button btn = new Button("Add");
                    {
                        btn.setId("addReturnItemBtn");
                        btn.setOnAction((event) -> {
                            SaleItem item = getTableView().getItems().get(getIndex());
                            addToReturn(item);
                        });
                        btn.getStyleClass().add("action-button");
                        btn.setStyle("-fx-padding: 2 5; -fx-font-size: 11px;");
                    }

                    @Override
                    public void updateItem(Void item, boolean empty) {
                        super.updateItem(item, empty);
                        if (empty)
                            setGraphic(null);
                        else
                            setGraphic(btn);
                    }
                };
                return cell;
            }
        };
        actionCol.setCellFactory(cellFactory);
    }

    private void addRemoveButtonToTable() {
        Callback<TableColumn<SaleReturnItem, Void>, TableCell<SaleReturnItem, Void>> cellFactory = new Callback<TableColumn<SaleReturnItem, Void>, TableCell<SaleReturnItem, Void>>() {
            @Override
            public TableCell<SaleReturnItem, Void> call(final TableColumn<SaleReturnItem, Void> param) {
                final TableCell<SaleReturnItem, Void> cell = new TableCell<SaleReturnItem, Void>() {
                    private final Button btn = new Button("✖");
                    {
                        btn.getStyleClass().add("action-button");
                        btn.setStyle("-fx-background-color: -t-danger; -fx-padding: 2 5;");
                        btn.setOnAction((event) -> {
                            SaleReturnItem item = getTableView().getItems().get(getIndex());
                            removeFromReturn(item);
                        });
                    }

                    @Override
                    public void updateItem(Void item, boolean empty) {
                        super.updateItem(item, empty);
                        if (empty) setGraphic(null);
                        else setGraphic(btn);
                    }
                };
                return cell;
            }
        };
        retActionCol.setCellFactory(cellFactory);
    }

    private void removeFromReturn(SaleReturnItem ri) {
        if (ri == null || currentInvoice == null || (ri.getQuantity() <= 0 && ri.getLooseQuantity() <= 0 && ri.getFreeQuantity() <= 0)) return;

        // Find reference template from original invoice items
        SaleItem template = currentInvoice.getItems().stream()
                .filter(i -> i.getId() == ri.getSalesItemId())
                .findFirst().orElse(null);

        if (template == null) return;

        // Restore to Original List
        SaleItem existingSi = originalItems.stream()
                .filter(i -> i.getId() == ri.getSalesItemId())
                .findFirst().orElse(null);

        if (existingSi == null) {
            SaleItem restoredSi = cloneSaleItem(template);
            if (ri.getQuantity() > 0) {
                restoredSi.setQuantity(1);
                restoredSi.setLooseQuantity(0);
            } else if (ri.getLooseQuantity() > 0) {
                restoredSi.setQuantity(0);
                restoredSi.setLooseQuantity(ri.getLooseQuantity());
            } else {
                restoredSi.setQuantity(0);
                restoredSi.setLooseQuantity(0);
            }
            restoredSi.setFreeQuantity(0);
            originalItems.add(restoredSi);
            existingSi = restoredSi;
        } else if (ri.getQuantity() > 0) {
            existingSi.setQuantity(existingSi.getQuantity() + 1);
        } else if (ri.getLooseQuantity() > 0) {
            existingSi.setLooseQuantity(existingSi.getLooseQuantity() + ri.getLooseQuantity());
        }

        // Update Return List
        if (ri.getQuantity() > 0) {
            ri.setQuantity(ri.getQuantity() - 1);
        } else {
            ri.setLooseQuantity(0);
        }
        if (ri.getFreeQuantity() > 0) {
            ri.setFreeQuantity(ri.getFreeQuantity() - 1);
            existingSi.setFreeQuantity(existingSi.getFreeQuantity() + 1);
        }
        if (ri.getQuantity() <= 0 && ri.getLooseQuantity() <= 0 && ri.getFreeQuantity() <= 0) {
            returnItems.remove(ri);
        } else {
            updateReturnItemAmounts(ri, template);
        }

        refreshFreeQtyColumnVisibility();
        updateOriginalPagination();
        originalItemsTable.refresh();
        returnItemsTable.refresh();
        calculateTotal();
    }

    private void updateReturnItemAmounts(SaleReturnItem ri, SaleItem template) {
        SaleReturnItem temp = buildReturnItem(template, ri.getQuantity(), ri.getFreeQuantity(), ri.getLooseQuantity());
        ri.setPrice(temp.getPrice());
        ri.setDiscountAmount(temp.getDiscountAmount());
        ri.setTaxableValue(temp.getTaxableValue());
        ri.setTaxAmount(temp.getTaxAmount());
        ri.setCgstAmount(temp.getCgstAmount());
        ri.setSgstAmount(temp.getSgstAmount());
        ri.setIgstAmount(temp.getIgstAmount());
        ri.setCessAmount(temp.getCessAmount());
        ri.setNetAmount(temp.getNetAmount());
    }

    private SaleItem cloneSaleItem(SaleItem si) {
        SaleItem copy = new SaleItem();
        copy.setId(si.getId());
        copy.setSalesId(si.getSalesId());
        copy.setItemId(si.getItemId());
        copy.setBatchId(si.getBatchId());
        copy.setVariantId(si.getVariantId());
        copy.setVariantName(si.getVariantName());
        copy.setItemName(si.getItemName());
        copy.setManufacturerName(si.getManufacturerName());
        copy.setNetContent(si.getNetContent());
        copy.setBatchNo(si.getBatchNo());
        copy.setExpiryDate(si.getExpiryDate());
        copy.setQuantity(si.getQuantity());
        copy.setLooseQuantity(si.getLooseQuantity());
        copy.setFreeQuantity(si.getFreeQuantity());
        copy.setMrp(si.getMrp());
        copy.setItemPrice(si.getItemPrice());
        copy.setDiscountAmount(si.getDiscountAmount());
        copy.setTaxableValue(si.getTaxableValue());
        copy.setTaxPercent(si.getTaxPercent());
        copy.setGstSupplyCategory(si.getGstSupplyCategory());
        copy.setCgstAmount(si.getCgstAmount());
        copy.setSgstAmount(si.getSgstAmount());
        copy.setTaxAmount(si.getTaxAmount());
        copy.setCessPercent(si.getCessPercent());
        copy.setCessAmount(si.getCessAmount());
        copy.setNetAmount(si.getNetAmount());
        copy.setUnitRatio(si.getUnitRatio());
        return copy;
    }

    private void addToReturn(SaleItem si) {
        if (si == null) return;
        
        // Allow adding if there's any type of quantity remaining (billed, free, or loose)
        if (si.getQuantity() <= 0 && si.getFreeQuantity() <= 0 && si.getLooseQuantity() <= 0) {
            return;
        }

        SaleItem template = findOriginalSaleItemTemplate(si.getId());
        if (template == null) {
            template = si;
        }

        // Find if already in the current return list
        SaleReturnItem existingRi = returnItems.stream()
                .filter(ri -> ri.getSalesItemId() == si.getId())
                .findFirst().orElse(null);

        if (existingRi != null) {
            if (si.getQuantity() > 0) {
                existingRi.setQuantity(existingRi.getQuantity() + 1);
                si.setQuantity(si.getQuantity() - 1);
            }
            if (si.getQuantity() <= 0 && si.getLooseQuantity() > 0) {
                existingRi.setLooseQuantity(existingRi.getLooseQuantity() + 1);
                si.setLooseQuantity(si.getLooseQuantity() - 1);
            }
            // Move free quantity proportionally if available
            if (si.getFreeQuantity() > 0) {
               existingRi.setFreeQuantity(existingRi.getFreeQuantity() + 1);
               si.setFreeQuantity(si.getFreeQuantity() - 1);
            }
            updateReturnItemAmounts(existingRi, template);
        } else {
            int moveBilled = 0;
            int moveFree = 0;
            int moveLoose = 0;
            
            if (si.getQuantity() > 0) {
                moveBilled = 1;
                si.setQuantity(si.getQuantity() - 1);
                
                // Proportional free item move
                if (template.getQuantity() > 0) {
                    double freePerBilled = (double) template.getFreeQuantity() / template.getQuantity();
                    if (freePerBilled > 0) {
                        // If it's the last billed item, move all remaining free items
                        if (si.getQuantity() == 0) {
                            moveFree = si.getFreeQuantity();
                            si.setFreeQuantity(0);
                        } else {
                            // Otherwise move proportional (rounded)
                            moveFree = (int) Math.round(freePerBilled);
                            if (moveFree > si.getFreeQuantity()) moveFree = si.getFreeQuantity();
                            si.setFreeQuantity(si.getFreeQuantity() - moveFree);
                        }
                    }
                }
                
                // If last billed item, also move all loose quantity
                if (si.getQuantity() == 0) {
                    moveLoose = si.getLooseQuantity();
                    si.setLooseQuantity(0);
                }
            } else if (si.getLooseQuantity() > 0) {
                boolean isDecimalUom = si.getUnitRatio() != null
                        && si.getUnitRatio().compareTo(BigDecimal.valueOf(100)) >= 0;
                moveLoose = isDecimalUom ? si.getLooseQuantity() : 1;
                si.setLooseQuantity(si.getLooseQuantity() - moveLoose);
            } else if (si.getFreeQuantity() > 0) {
                moveFree = 1;
                si.setFreeQuantity(si.getFreeQuantity() - 1);
            }
            
            returnItems.add(buildReturnItem(template, moveBilled, moveFree, moveLoose));
            returnItemsTable.setItems(returnItems);
        }

        // REQUIREMENT: If qty is 0 then we should not show that under original invoice items
        if (si.getQuantity() <= 0 && si.getLooseQuantity() <= 0 && si.getFreeQuantity() <= 0) {
            originalItems.remove(si);
        }

        refreshFreeQtyColumnVisibility();
        updateOriginalPagination();
        originalItemsTable.refresh();
        returnItemsTable.refresh();
        calculateTotal();
    }

    private void refreshFreeQtyColumnVisibility() {
        boolean showOrigFree = originalItems.stream().anyMatch(i -> i != null && i.getFreeQuantity() > 0);
        boolean showRetFree = returnItems.stream().anyMatch(i -> i != null && i.getFreeQuantity() > 0);
        if (freeQtyCol != null) {
            freeQtyCol.setVisible(FeatureFlags.isPharmacy() || showOrigFree || showRetFree);
        }
        if (retFreeQtyCol != null) {
            retFreeQtyCol.setVisible(FeatureFlags.isPharmacy() || showOrigFree || showRetFree);
        }
    }

    private SaleItem findOriginalSaleItemTemplate(int salesItemId) {
        if (currentInvoice == null || currentInvoice.getItems() == null) {
            return null;
        }
        return currentInvoice.getItems().stream()
                .filter(item -> item.getId() == salesItemId)
                .findFirst()
                .orElse(null);
    }

    static SaleReturnItem buildReturnItem(SaleItem template, int quantity, int freeQuantity) {
        return buildReturnItem(template, quantity, freeQuantity, 0);
    }

    static SaleReturnItem buildReturnItem(SaleItem template, int quantity, int freeQuantity, int looseQuantity) {
        if (template == null) {
            throw new IllegalArgumentException("Original sale item template is required for accurate scaling.");
        }
        if (quantity < 0) {
            throw new IllegalArgumentException("Return quantity cannot be negative.");
        }

        SaleReturnItem returnItem = new SaleReturnItem();
        returnItem.setSalesItemId(template.getId());
        returnItem.setItemId(template.getItemId());
        returnItem.setBatchId(template.getBatchId());
        returnItem.setVariantId(template.getVariantId());
        returnItem.setVariantName(template.getVariantName());
        returnItem.setItemName(template.getItemName());
        returnItem.setManufacturerName(template.getManufacturerName());
        returnItem.setNetContent(template.getNetContent());
        returnItem.setBatchNo(template.getBatchNo());
        returnItem.setExpiryDate(template.getExpiryDate());
        returnItem.setQuantity(quantity);
        returnItem.setLooseQuantity(looseQuantity);
        returnItem.setFreeQuantity(freeQuantity);
        returnItem.setUnitRatio(template.getUnitRatio());
        returnItem.setMrp(zero(template.getMrp()));
        returnItem.setTaxPercent(zero(template.getTaxPercent()));
        returnItem.setGstSupplyCategory(template.getGstSupplyCategory());

        int originalPaidPieces = com.saitech.pos.util.PharmacyQuantityUtil.computeStockUnits(
                template.getQuantity(), 0, template.getLooseQuantity(),
                template.getUnitRatio(), template.getNetContent(), null);
        int requestedPaidPieces = com.saitech.pos.util.PharmacyQuantityUtil.computeStockUnits(
                quantity, 0, looseQuantity,
                template.getUnitRatio(), template.getNetContent(), null);

        // Security & Accounting Guard: returning only free promotional units (0 paid units)
        // restores physical stock without issuing a cash/credit-note refund for a Rs. 0 freebie.
        if (requestedPaidPieces <= 0) {
            returnItem.setPrice(BigDecimal.ZERO);
            returnItem.setDiscountAmount(BigDecimal.ZERO);
            returnItem.setTaxableValue(BigDecimal.ZERO);
            returnItem.setCgstAmount(BigDecimal.ZERO);
            returnItem.setSgstAmount(BigDecimal.ZERO);
            returnItem.setIgstAmount(BigDecimal.ZERO);
            returnItem.setTaxAmount(BigDecimal.ZERO);
            returnItem.setCessAmount(BigDecimal.ZERO);
            returnItem.setNetAmount(BigDecimal.ZERO);
            return returnItem;
        }

        int originalFreePieces = Math.max(0, template.getTotalPieces() - originalPaidPieces);
        int requestedFreePieces = Math.max(0, returnItem.getTotalPieces() - requestedPaidPieces);
        int cappedReturnedFree = Math.min(requestedFreePieces, originalFreePieces);

        BigDecimal originalQty = BigDecimal.valueOf(Math.max(template.getTotalPieces(), 1));
        BigDecimal requestedPieces = BigDecimal.valueOf(requestedPaidPieces + cappedReturnedFree);

        // Proportional split logic with robust fallback
        if (zero(template.getNetAmount()).compareTo(BigDecimal.ZERO) > 0) {
            // PROPORTIONAL MODE: Exact scaling from original invoice totals (preserves historical precision)
            BigDecimal cgst = scaleLineComponent(template.getCgstAmount(), requestedPieces, originalQty);
            BigDecimal sgst = scaleLineComponent(template.getSgstAmount(), requestedPieces, originalQty);
            BigDecimal igst = scaleLineComponent(template.getIgstAmount(), requestedPieces, originalQty);
            BigDecimal cess = scaleLineComponent(zero(template.getCessAmount()), requestedPieces, originalQty);
            BigDecimal totalGst = cgst.add(sgst).add(igst).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal net = scaleLineComponent(template.getNetAmount(), requestedPieces, originalQty);
            BigDecimal taxable = net.subtract(totalGst).subtract(cess).setScale(2, java.math.RoundingMode.HALF_UP);
            if (taxable.compareTo(BigDecimal.ZERO) < 0) {
                taxable = BigDecimal.ZERO;
            }

            BigDecimal price = scaleLineComponent(template.getItemPrice(), requestedPieces, originalQty);
            BigDecimal discount = scaleLineComponent(template.getDiscountAmount(), requestedPieces, originalQty);

            returnItem.setPrice(price);
            returnItem.setDiscountAmount(discount);
            returnItem.setTaxableValue(taxable);
            returnItem.setCgstAmount(cgst);
            returnItem.setSgstAmount(sgst);
            returnItem.setIgstAmount(igst);
            returnItem.setTaxAmount(totalGst);
            returnItem.setCessAmount(cess);
            returnItem.setNetAmount(net);
        } else {
            // RATE-BASED MODE: Calculated from base price and percentages (fallback for unit tests/POJOs)
            BigDecimal effectivePackQty = requestedPieces.divide(returnItem.getUnitRatio(), 8,
                    java.math.RoundingMode.HALF_UP);
            BigDecimal baseAmount = zero(template.getItemPrice()).multiply(effectivePackQty)
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal discount = scaleLineComponent(template.getDiscountAmount(), requestedPieces, originalQty);
            BigDecimal taxable = baseAmount.subtract(discount);

            com.saitech.pos.service.TaxCalculationService taxCalc = new com.saitech.pos.service.TaxCalculationService();
            com.saitech.pos.service.TaxCalculationService.TaxBreakdown breakdown = taxCalc.calculate(
                    taxable,
                    returnItem.getTaxPercent(),
                    template.isInterstate() || (zero(template.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0),
                    false,
                    zero(template.getCessPercent())
            );

            returnItem.setPrice(baseAmount);
            returnItem.setDiscountAmount(discount);
            returnItem.setTaxableValue(breakdown.getTaxableValue());
            returnItem.setCgstAmount(breakdown.getCgst());
            returnItem.setSgstAmount(breakdown.getSgst());
            returnItem.setIgstAmount(breakdown.getIgst());
            returnItem.setTaxAmount(breakdown.getTotalTax());
            returnItem.setCessAmount(breakdown.getCessAmount());
            returnItem.setNetAmount(breakdown.getNetAmount());
        }

        return returnItem;
    }

    private static BigDecimal scaleLineComponent(BigDecimal lineAmount, BigDecimal quantity, BigDecimal originalQty) {
        return zero(lineAmount)
                .multiply(quantity)
                .divide(originalQty, 2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    static boolean isPartialReturn(SaleInvoice invoice, List<SaleReturnItem> returnItems) {
        int totalOriginalQty = invoice != null && invoice.getItems() != null
                ? invoice.getItems().stream().mapToInt(SaleItem::getTotalPieces).sum()
                : 0;
        int totalReturnQty = returnItems != null
                ? returnItems.stream().mapToInt(SaleReturnItem::getTotalPieces).sum()
                : 0;
        return totalReturnQty < totalOriginalQty;
    }

    private void calculateTotal() {
        BigDecimal total = returnItems.stream()
                .map(SaleReturnItem::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        returnTotalLabel.setText(String.format("Rs. %,.2f", total));
    }

    public void loadInvoice(String invoiceNo) {
        invoiceSearchField.setText(invoiceNo);
        handleSearch();
    }

    @FXML
    private void handleSearch() {
        String query = invoiceSearchField.getText() != null ? invoiceSearchField.getText().trim() : "";
        if (query.isEmpty())
            return;
        invoiceSearchField.setText(query);

        setUIBusy(true);
        final long requestVersion = invoiceSearchRequestVersion.incrementAndGet();

        record InvoiceLookupResult(SaleInvoice invoice, List<SaleItem> availableItems) {}

        javafx.concurrent.Task<InvoiceLookupResult> searchTask = new javafx.concurrent.Task<>() {
            @Override
            protected InvoiceLookupResult call() throws Exception {
                SaleInvoice invoice = saleDAO.getInvoiceByNo(query);
                if (invoice == null) {
                    return new InvoiceLookupResult(null, List.of());
                }

                List<SaleItem> availableItems = new ArrayList<>();
                if (!"Cancelled".equalsIgnoreCase(invoice.getStatus())
                        && !"Returned".equalsIgnoreCase(invoice.getStatus())
                        && invoice.getItems() != null) {
                    for (SaleItem item : invoice.getItems()) {
                        int alreadyReturned = saleDAO.getAlreadyReturnedQuantity(item.getId());
                        if (alreadyReturned < item.getTotalPieces()) {
                            SaleItem availableItem = cloneSaleItem(item);
                            if (alreadyReturned > 0) {
                                int ratio = Math.max(1, com.saitech.pos.util.PharmacyQuantityUtil
                                        .effectiveStockMultiplier(null, item.getUnitRatio(), item.getNetContent(), null)
                                        .intValue());
                                int originalPaidPieces = Math.max(0, item.getQuantity() * ratio + item.getLooseQuantity());
                                int remainingPaidPieces = Math.max(0, originalPaidPieces - alreadyReturned);
                                int remainingTotalPieces = Math.max(0, item.getTotalPieces() - alreadyReturned);
                                int remainingFreePieces = Math.max(0, remainingTotalPieces - remainingPaidPieces);
                                availableItem.setQuantity(remainingPaidPieces / ratio);
                                availableItem.setLooseQuantity(remainingPaidPieces % ratio);
                                availableItem.setFreeQuantity(remainingFreePieces / ratio);
                            }
                            availableItems.add(availableItem);
                        }
                    }
                }
                return new InvoiceLookupResult(invoice, availableItems);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != invoiceSearchRequestVersion.get()) {
                    return;
                }
                setUIBusy(false);
                InvoiceLookupResult result = getValue();
                currentInvoice = result.invoice();
                if (currentInvoice != null) {
                    if ("Cancelled".equalsIgnoreCase(currentInvoice.getStatus())) {
                        clearInvoiceContext(false);
                        showAlert("Invalid Invoice", "Cancelled invoices cannot be returned.");
                        return;
                    }
                    if ("Returned".equalsIgnoreCase(currentInvoice.getStatus())) {
                        clearInvoiceContext(false);
                        showAlert("Invalid Invoice", "This invoice has already been fully returned.");
                        return;
                    }
                    originalItems.setAll(result.availableItems());
                    updateOriginalPagination();
                    returnItems.clear();
                    returnItemsTable.setItems(returnItems);
                    refreshFreeQtyColumnVisibility();
                    calculateTotal();
                } else {
                    clearInvoiceContext(false);
                    showAlert("Invoice not found", "No invoice with number " + query + " found.");
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != invoiceSearchRequestVersion.get()) {
                    return;
                }
                setUIBusy(false);
                clearInvoiceContext(false);
                showAlert("Error", "Failed to search for invoice.");
            }
        };
        AppExecutor.runTask(searchTask);
    }

    @FXML
    private void handleClear() {
        invoiceSearchRequestVersion.incrementAndGet();
        setUIBusy(false);
        clearInvoiceContext(true);
    }

    @FXML
    private void handleAddSelectedItem() {
        SaleItem selectedItem = originalItemsTable != null ? originalItemsTable.getSelectionModel().getSelectedItem() : null;
        if (selectedItem == null) {
            showAlert("No item selected", "Please select an item to return.");
            return;
        }
        addToReturn(selectedItem);
    }

    @FXML
    private void handleSaveReturn() {
        // Industry Standard: Check if a shift is started
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }

        if (currentInvoice == null) {
            showAlert("No invoice selected", "Please search and select a valid invoice first.");
            return;
        }
        if (returnItems.isEmpty()) {
            showAlert("No items", "Please add items to return.");
            return;
        }
        if (reasonField.getText() == null || reasonField.getText().trim().isEmpty()) {
            showAlert("Reason required", "Please capture a return reason for audit and customer service tracking.");
            return;
        }

        // Calculate if it's a partial return
        boolean isPartial = isPartialReturn(currentInvoice, returnItems);

        SaleReturn sr = new SaleReturn();
        sr.setSalesId(currentInvoice.getId());
        sr.setSalesInvoiceNo(currentInvoice.getInvoiceNo());
        sr.setReturnDate(java.time.LocalDateTime.now());
        String returnNo = "RET-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        sr.setReturnNo(returnNo);
        sr.setReason(reasonField.getText().trim());
        String selectedRefundMode = refundModeCombo != null ? refundModeCombo.getValue() : null;
        sr.setRefundMode(normalizeRefundMode(selectedRefundMode));
        sr.setItems(new ArrayList<>(returnItems));
        
        BigDecimal totalAmount = returnItems.stream()
                .map(ri -> ri.getNetAmount().subtract(ri.getTaxAmount()).subtract(zero(ri.getCessAmount())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTax = returnItems.stream().map(SaleReturnItem::getTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCgst = returnItems.stream().map(SaleReturnItem::getCgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSgst = returnItems.stream().map(SaleReturnItem::getSgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalIgst = returnItems.stream().map(SaleReturnItem::getIgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal sumItemsNet = returnItems.stream().map(SaleReturnItem::getNetAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        
        sr.setTotalAmount(totalAmount);
        sr.setTaxAmount(totalTax);
        sr.setCgstAmount(totalCgst);
        sr.setSgstAmount(totalSgst);
        sr.setIgstAmount(totalIgst);
        
        if (!isPartial) {
            // Full Return: Total must exactly match original invoice net
            sr.setNetAmount(currentInvoice.getNetAmount());
            sr.setRoundOff(currentInvoice.getNetAmount().subtract(sumItemsNet));
        } else {
            // Partial Return: Scale roundOff proportionally to preserve exact financial closure over lifecycle
            BigDecimal originalRoundOff = currentInvoice.getRoundOff() != null ? currentInvoice.getRoundOff() : BigDecimal.ZERO;
            int totalOriginalQty = currentInvoice.getItems().stream().mapToInt(SaleItem::getTotalPieces).sum();
            int totalReturnQty = returnItems.stream().mapToInt(SaleReturnItem::getTotalPieces).sum();
            
            BigDecimal propRoundOff = BigDecimal.ZERO;
            if (totalOriginalQty > 0) {
                propRoundOff = originalRoundOff.multiply(BigDecimal.valueOf(totalReturnQty))
                        .divide(BigDecimal.valueOf(totalOriginalQty), 2, java.math.RoundingMode.HALF_UP);
            }
            
            sr.setRoundOff(propRoundOff);
            sr.setNetAmount(sumItemsNet.add(propRoundOff));
        }

        setUIBusy(true);
        javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() throws Exception {
                return saleDAO.saveReturn(sr, isPartial);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue()) {
                    // Store a local copy to print
                    SaleReturn printedReturn = sr;
                    String customerName = currentInvoice != null ? currentInvoice.getCustomerName() : "Walk-in Customer";
                    String customerPhone = currentInvoice != null ? currentInvoice.getCustomerPhone() : null;
                    
                    handleClear();
                    invoiceSearchField.clear();
                    showAlert("Success", "Sales return processed successfully.\n\n"
                            + "Credit Note No: " + printedReturn.getReturnNo()
                            + "\nAmount: Rs. " + printedReturn.getNetAmount());

                    // Always produce the credit-note document. A return can be
                    // fully adjusted against an outstanding customer balance,
                    // in which case redeemableAmount is zero but the return
                    // document is still required for the customer and audit.
                    if (printedReturn.getNetAmount() != null
                            && printedReturn.getNetAmount().compareTo(BigDecimal.ZERO) > 0) {
                        printCreditNote(printedReturn, customerName, customerPhone);
                    }
                } else {
                    showAlert("Error", "Could not process return.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                showAlert("Error", "Failed to save return.");
            }
        };
        AppExecutor.runTask(saveTask);
    }

    private void printCreditNote(SaleReturn sr, String customerName, String customerPhone) {
        try {
            javafx.stage.Stage previewStage = new javafx.stage.Stage();
            previewStage.setTitle("Print Preview - Credit Note");
            previewStage.initModality(javafx.stage.Modality.WINDOW_MODAL);
            previewStage.initOwner(invoiceSearchField.getScene().getWindow());

            // Use comprehensive utility to create the UI layout
            VBox previewContent = (VBox) com.saitech.pos.util.PrinterUtil.createCreditNoteContent(sr, customerName);

            ScrollPane scrollPane = new ScrollPane(previewContent);
            scrollPane.setFitToWidth(true);
            scrollPane.setStyle("-fx-background-color: white;");

            Button printButton = new Button("🖨️ Print Credit Note");
            printButton.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
            printButton.setOnAction(e -> {
                com.saitech.pos.util.PrinterUtil.printCreditNote(sr, customerName);
                previewStage.close();
            });

            Button savePdfButton = new Button("Save PDF");
            savePdfButton.setStyle("-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
            savePdfButton.setOnAction(e -> {
                savePdfButton.setDisable(true);
                com.saitech.pos.util.PrinterUtil.exportCreditNoteToPdf(
                        sr,
                        customerName,
                        exported -> savePdfButton.setDisable(false));
            });

            Button whatsappButton = new Button("Send to WhatsApp");
            whatsappButton.setStyle("-fx-background-color: #25D366; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
            whatsappButton.setOnAction(e -> com.saitech.pos.util.WhatsAppUtil.sendCreditNoteViaWhatsApp(
                    sr, customerName, customerPhone));

            Button closeButton = new Button("Close");
            closeButton.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
            closeButton.setOnAction(e -> previewStage.close());

            HBox buttonBar = new HBox(15, printButton, savePdfButton, whatsappButton, closeButton);
            buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
            buttonBar.setPadding(new Insets(10));
            buttonBar.setStyle("-fx-background-color: #f5f5f5;");

            javafx.stage.Window ownerWindow = invoiceSearchField != null && invoiceSearchField.getScene() != null
                    ? invoiceSearchField.getScene().getWindow() : null;
            UiUtil.showResponsivePreviewModal(previewStage, ownerWindow, scrollPane, buttonBar,
                    "Print Preview - Credit Note");
            previewStage.showAndWait();
        } catch (Exception e) {
            logger.error("Could not load credit note preview for invoice {}", sr.getSalesInvoiceNo(), e);
            showAlert("Error", "Could not load Credit Note preview.");
        }
    }

    private void setUIBusy(boolean busy) {
        uiBusy.set(busy);
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    private void updateOriginalPagination() {
        if (originalPagination == null) return;

        int totalItems = originalItems.size();
        int pageCount = (totalItems + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE;
        int currentPage = originalPagination.getCurrentPageIndex();

        originalPagination.setPageCount(Math.max(pageCount, 1));
        
        // Maintain current page if valid
        if (currentPage >= pageCount) {
            currentPage = Math.max(0, pageCount - 1);
        }
        originalPagination.setCurrentPageIndex(currentPage);

        boolean showPagination = totalItems > ROWS_PER_PAGE;
        originalPagination.setVisible(showPagination);
        originalPagination.setManaged(showPagination);

        // Refresh current page view
        createOriginalPage(currentPage);
    }

    private void clearInvoiceContext(boolean clearSearchField) {
        if (clearSearchField && invoiceSearchField != null) {
            invoiceSearchField.clear();
        }
        currentInvoice = null;
        originalItems.clear();
        returnItems.clear();
        if (originalPagination != null) {
            originalPagination.setCurrentPageIndex(0);
        }
        updateOriginalPagination();
        returnItemsTable.setItems(returnItems);
        calculateTotal();
        if (reasonField != null) {
            reasonField.clear();
        }
        if (refundModeCombo != null) {
            refundModeCombo.setValue("Credit Note");
        }
    }

    private static String normalizeRefundMode(String mode) {
        if (mode == null || mode.isBlank()) return "CREDIT_NOTE";
        String clean = mode.trim().toUpperCase().replace(" ", "_");
        return switch (clean) {
            case "CREDIT_NOTE", "CREDIT" -> "CREDIT_NOTE";
            case "CASH" -> "CASH";
            case "UPI" -> "UPI";
            case "BANK" -> "BANK";
            default -> "CREDIT_NOTE";
        };
    }
}
