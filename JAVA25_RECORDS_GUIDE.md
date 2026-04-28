# JAVA 25 RECORDS CONVERSION GUIDE - DTO Modernization

## WHAT ARE RECORDS?
Records (Java 16+, enhanced in 25) provide immutable, lightweight alternative to traditional POJO classes.

### Benefits
- **Immutable by default** - Prevents accidental mutations
- **Reduced boilerplate** - No getters, toString(), equals(), hashCode() needed
- **Better memory** - Smaller bytecode, optimized by JVM
- **Type-safe** - Full null-safety support

---

## CONVERSION PATTERNS

### OLD POJO (Traditional DTO)
```java
public class TaxRate {
    private int id;
    private String name;
    private BigDecimal percentage;
    
    public TaxRate(int id, String name, BigDecimal percentage) {
        this.id = id;
        this.name = name;
        this.percentage = percentage;
    }
    
    public int getId() { return id; }
    public String getName() { return name; }
    public BigDecimal getPercentage() { return percentage; }
    
    @Override
    public String toString() { /* ... */ }
    @Override
    public equals() { /* ... */ }
    @Override
    public hashCode() { /* ... */ }
}

// Usage
TaxRate rate = new TaxRate(1, "18%", new BigDecimal("18.00"));
System.out.println(rate.getName()); // "18%"
```

### NEW RECORD (Modern Java 25)
```java
public record TaxRate(int id, String name, BigDecimal percentage) {}

// Usage - SAME!
TaxRate rate = new TaxRate(1, "18%", new BigDecimal("18.00"));
System.out.println(rate.name()); // "18%" - lowercase accessor
```

---

## SAFE CONVERSION CANDIDATES

### ✅ SAFE TO CONVERT (Read-only DTOs)
```java
// Simple lookup data
public record Tax(int id, String name, BigDecimal percentage, String taxType) {}
public record Unit(int id, String code, String name, String symbol) {}
public record Brand(int id, String name) {}
public record Category(int id, String name) {}
public record Rack(int id, String name, String location) {}

// Report row data
public record GSTRReportRow(
    String invoiceNo,
    LocalDate invoiceDate,
    String gstinId,
    BigDecimal taxableValue,
    BigDecimal taxAmount,
    String rate
) {}

// Analytics data
public record SalesMetrics(
    LocalDate date,
    BigDecimal totalSales,
    BigDecimal totalTax,
    int invoiceCount
) {}
```

### ❌ CANNOT CONVERT (Mutable entities)
```java
// These need to remain as regular classes (mutable with getters/setters)
- SaleInvoice (billing modification)
- PurchaseInvoice (vendor adjustments)
- Item (stock updates)
- ItemBatch (expiry management)
- Customer (contact updates)
```

---

## COMPILATION & RUNTIME

### No Changes Needed!
```bash
# Existing code just works
javac --release 25 TaxRate.java

# Records compile to .class files identical to POJOs
# No performance difference at runtime
```

### JSON Serialization (Existing Libs Work)
```java
// Jackson (used in ArogyaPOS) - Works with Records!
ObjectMapper mapper = new ObjectMapper();
TaxRate rate = new TaxRate(1, "18%", new BigDecimal("18.00"));
String json = mapper.writeValueAsString(rate);
// {"id":1,"name":"18%","percentage":18.00}

TaxRate deserialized = mapper.readValue(json, TaxRate.class);
```

---

## RECOMMENDED CONVERSION PRIORITY

### Priority 1: Report/Cache Objects
```java
// These are created frequently and held in memory
public record GstSummary(
    String tableCode,
    String metric,
    BigDecimal taxableValue,
    BigDecimal cgst,
    BigDecimal sgst,
    BigDecimal igst
) {}
```

### Priority 2: Master Data DTOs
```java
public record ItemLookup(
    int id,
    String name,
    int currentStock,
    BigDecimal mrp
) {}
```

### Priority 3: Analytics Snapshots
```java
public record DayClosureSummary(
    LocalDate date,
    int invoiceCount,
    BigDecimal totalRevenue,
    BigDecimal totalTax
) {}
```

---

## TESTING RECORDS

### Unit Test Example
```java
@Test
void testTaxRecord() {
    TaxRate rate = new TaxRate(1, "18%", new BigDecimal("18.00"));
    
    assertEquals(1, rate.id());
    assertEquals("18%", rate.name());
    assertEquals(new BigDecimal("18.00"), rate.percentage());
    
    // Records have automatic equals() and hashCode()
    TaxRate rate2 = new TaxRate(1, "18%", new BigDecimal("18.00"));
    assertEquals(rate, rate2); // Works!
}
```

---

## ROLLOUT CHECKLIST

- [ ] Identify 3-5 simple DTOs to convert
- [ ] Convert to Records
- [ ] Run unit tests
- [ ] Verify financial output unchanged
- [ ] Monitor memory usage
- [ ] Document converted classes
- [ ] Plan Phase 2 conversions

---

## NO FINANCIAL IMPACT
✅ Records are **100% compatible** with existing code
✅ JSON serialization unchanged
✅ Database mapping unchanged
✅ Business logic preserved
✅ **NOT REQUIRED** for optimization - optional improvement

---

*Last Updated: 2026-04-28 | Java 25 Enhancement*

