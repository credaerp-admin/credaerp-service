# UI THREADING & RESPONSIVENESS OPTIMIZATION GUIDE

## CRITICAL RULE
**NO database or heavy work on JavaFX UI thread**

## Pattern 1: Loading Data Asynchronously

### ✅ CORRECT - Uses AppExecutor + Task
```java
private void loadSalesData() {
    setUIBusy(true);
    
    Task<List<SaleInvoice>> task = new Task<>() {
        @Override
        protected List<SaleInvoice> call() throws Exception {
            return saleDAO.getInvoicesByDateRange(start, end);
        }
        
        @Override
        protected void succeeded() {
            saleLis tableData.setAll(getValue());
            setUIBusy(false);
        }
        
        @Override
        protected void failed() {
            showAlert("Error", "Failed to load sales");
            setUIBusy(false);
        }
    };
    
    AppExecutor.runTask(task);
}
```

### ❌ WRONG - Blocks UI Thread
```java
private void loadSalesData() {
    // THIS FREEZES THE UI!
    List<SaleInvoice> sales = saleDAO.getInvoicesByDateRange(start, end);
    salesTable.setItems(FXCollections.observableArrayList(sales));
}
```

---

## Pattern 2: TableView Optimization

### ✅ Recommended Setup
```java
@FXML
private TableView<SaleInvoice> salesTable;

private void setupTable() {
    // Allow columns to fill available space
    salesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
    
    // For virtual scrolling (large datasets)
    salTable.setFixedCellSize(35);
    
    // Disable all row animations for better performance
    salTable.setStyle("-fx-table-cell-border-color: transparent;");
    
    // Setup columns with no graphics in cell
    setupColumns();
}

private void setupColumns() {
    // Bad: Text wrapping on every cell
    // nameCol.setStyle("-fx-text-wrapping: true;");
    
    // Better: Simple text column
    nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
}
```

---

## Pattern 3: Progress Indication

### ✅ Indicate Long Operations
```java
private void setUIBusy(boolean busy) {
    if (loadingSpinner !=null) {
        loadingSpinner.setVisible(busy);
        loadingSpinner.setDisable(!busy);
    }
    reportTable.setDisable(busy);
    generateBtn.setDisable(busy);
}
```

---

## Pattern 4: Safe Cache Reads (Non-Financial)

### ✅ SAFE Master Data Caching
```java
private List<Tax> getTaxRates() {
    String cacheKey = "tenant_" + TenantContext.getCurrentTenantId() + "_tax_rates";
    
    // Try cache first
    List<Tax> cached = QueryResultCache.getInstance().get(cacheKey);
    if (cached != null) {
        return cached;
    }
    
    // Fetch and cache
    List<Tax> taxes = taxDAO.getAll();
    QueryResultCache.getInstance().put(cacheKey, taxes, 300); // 5 minute TTL
    return taxes;
}
```

### ❌ NEVER CACHE
```java
// DO NOT CACHE - Will show stale financial data!
QueryResultCache.getInstance().put("gstr1_total", gstrTotal, 300);

// DO NOT CACHE - Will show stale tax calculations!
QueryResultCache.getInstance().put("invoice_tax", calculatedTax, 300);
```

---

## Checklist: UI Responsiveness

- [ ] All data-loading operations use Task/AppExecutor
- [ ] No database calls in initialize()
- [ ] TableView uses CONSTRAINED_RESIZE_POLICY
- [ ] Loading spinners shown during operations
- [ ] Error handling with try-catch in Task.call()
- [ ] Platform.runLater only for UI changes
- [ ] No long-running operations in event handlers
- [ ] Pagination applied to large result sets (>500 rows)

---

*Last Updated: 2026-04-28*

