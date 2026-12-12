package com.saitech.pos.service;

import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RetailAssistantBillValidatorTest {
    @Test
    void acceptsRetailBillWithBarcodePriceAndOwnerAgreedDiscount() {
        RetailAssistantBill bill = RetailAssistantBill.builder()
                .deviceId("assistant-device-1")
                .customerName("Customer")
                .customerPhone("9876543210")
                .subtotal(new BigDecimal("1398.00"))
                .discountAmount(new BigDecimal("139.80"))
                .netAmount(new BigDecimal("1258.20"))
                .lines(List.of(RetailAssistantBillLine.builder()
                        .itemId(42)
                        .barcode("8901234567890")
                        .itemName("T-Shirt")
                        .quantity(new BigDecimal("2"))
                        .mrp(new BigDecimal("699"))
                        .enteredSalePrice(new BigDecimal("699"))
                        .discountPercent(new BigDecimal("10"))
                        .discountAmount(new BigDecimal("139.80"))
                        .netAmount(new BigDecimal("1258.20"))
                        .build()))
                .build();

        assertTrue(RetailAssistantBillValidator.validate(bill).isEmpty());
    }

    @Test
    void acceptsFixedWholeBillDiscountSeparatelyFromLineDiscounts() {
        RetailAssistantBill bill = RetailAssistantBill.builder()
                .deviceId("assistant-device-1")
                .subtotal(new BigDecimal("300.00"))
                .discountAmount(new BigDecimal("50.00"))
                .basketDiscountAmount(new BigDecimal("50.00"))
                .netAmount(new BigDecimal("250.00"))
                .lines(List.of(RetailAssistantBillLine.builder()
                        .barcode("8901234567890")
                        .quantity(BigDecimal.ONE)
                        .mrp(new BigDecimal("300"))
                        .enteredSalePrice(new BigDecimal("300"))
                        .discountPercent(BigDecimal.ZERO)
                        .discountAmount(BigDecimal.ZERO)
                        .netAmount(new BigDecimal("300.00"))
                        .build()))
                .build();

        assertTrue(RetailAssistantBillValidator.validate(bill).isEmpty());
    }

    @Test
    void rejectsPriceAboveMrpAndInvalidDiscount() {
        RetailAssistantBill bill = RetailAssistantBill.builder()
                .deviceId("assistant-device-1")
                .lines(List.of(RetailAssistantBillLine.builder()
                        .barcode("8901234567890")
                        .quantity(BigDecimal.ONE)
                        .mrp(new BigDecimal("100"))
                        .enteredSalePrice(new BigDecimal("101"))
                        .discountPercent(new BigDecimal("101"))
                        .build()))
                .build();

        var errors = RetailAssistantBillValidator.validate(bill);
        assertTrue(errors.stream().anyMatch(e -> e.contains("cannot exceed MRP")));
        assertTrue(errors.stream().anyMatch(e -> e.contains("between 0 and 100")));
    }

    @Test
    void rejectsZeroPriceRetailLines() {
        RetailAssistantBill bill = RetailAssistantBill.builder()
                .deviceId("assistant-device-1")
                .lines(List.of(RetailAssistantBillLine.builder()
                        .barcode("8901234567890")
                        .quantity(BigDecimal.ONE)
                        .mrp(BigDecimal.ZERO)
                        .enteredSalePrice(BigDecimal.ZERO)
                        .build()))
                .build();

        var errors = RetailAssistantBillValidator.validate(bill);
        assertTrue(errors.stream().anyMatch(e -> e.contains("MRP must be greater than zero")));
        assertTrue(errors.stream().anyMatch(e -> e.contains("sale price must be greater than zero")));
    }

    @Test
    void rejectsTamperedBillTotals() {
        RetailAssistantBill bill = RetailAssistantBill.builder()
                .deviceId("assistant-device-1")
                .subtotal(new BigDecimal("1.00"))
                .discountAmount(BigDecimal.ZERO)
                .netAmount(new BigDecimal("1.00"))
                .lines(List.of(RetailAssistantBillLine.builder()
                        .barcode("8901234567890")
                        .quantity(BigDecimal.ONE)
                        .mrp(new BigDecimal("100"))
                        .enteredSalePrice(new BigDecimal("100"))
                        .discountPercent(BigDecimal.ZERO)
                        .build()))
                .build();

        assertTrue(RetailAssistantBillValidator.validate(bill).stream()
                .anyMatch(e -> e.contains("subtotal does not match")));
    }
}
