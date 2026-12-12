package com.saitech.pos.service;

import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Validation rules shared by the future mobile API and desktop importer. */
public final class RetailAssistantBillValidator {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private RetailAssistantBillValidator() {
    }

    public static List<String> validate(RetailAssistantBill bill) {
        List<String> errors = new ArrayList<>();
        if (bill == null) {
            errors.add("Bill is required");
            return errors;
        }
        if (bill.getRequestId() == null) errors.add("Request id is required");
        if (isBlank(bill.getDeviceId())) errors.add("Device id is required");
        if (bill.getLines() == null || bill.getLines().isEmpty()) {
            errors.add("At least one product is required");
        } else {
            for (int i = 0; i < bill.getLines().size(); i++) {
                validateLine(bill.getLines().get(i), i + 1, errors);
            }
            validateTotals(bill, errors);
        }
        if (!isBlank(bill.getCustomerPhone()) &&
                !bill.getCustomerPhone().matches("^[0-9+()\\- ]{7,20}$")) {
            errors.add("Customer mobile number is invalid");
        }
        return errors;
    }

    private static void validateTotals(RetailAssistantBill bill, List<String> errors) {
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        for (RetailAssistantBillLine line : bill.getLines()) {
            if (line == null || line.getQuantity() == null || line.getMrp() == null
                    || line.getEnteredSalePrice() == null || line.getDiscountPercent() == null) continue;
            BigDecimal gross = line.getEnteredSalePrice().multiply(line.getQuantity());
            BigDecimal roundedGross = money(gross);
            BigDecimal lineDiscount = money(roundedGross.multiply(line.getDiscountPercent())
                    .divide(HUNDRED, 8, RoundingMode.HALF_UP));
            BigDecimal lineNet = money(roundedGross.subtract(lineDiscount));
            subtotal = subtotal.add(gross);
            discount = discount.add(lineDiscount);
            if (line.getDiscountAmount() != null && money(line.getDiscountAmount()).compareTo(lineDiscount) != 0) {
                errors.add("Line discount total does not match the line inputs");
            }
            if (line.getNetAmount() != null && money(line.getNetAmount()).compareTo(lineNet) != 0) {
                errors.add("Line net total does not match the line inputs");
            }
        }
        BigDecimal expectedSubtotal = money(subtotal);
        BigDecimal expectedDiscount = money(discount);
        BigDecimal basketDiscount = bill.getBasketDiscountAmount() == null
                ? BigDecimal.ZERO : money(bill.getBasketDiscountAmount());
        if (basketDiscount.compareTo(BigDecimal.ZERO) < 0) {
            errors.add("Whole bill discount cannot be negative");
            basketDiscount = BigDecimal.ZERO;
        }
        BigDecimal lineNetBeforeBasket = expectedSubtotal.subtract(expectedDiscount).max(BigDecimal.ZERO);
        if (basketDiscount.compareTo(lineNetBeforeBasket) > 0) {
            errors.add("Whole bill discount cannot exceed the bill total after line discounts");
        }
        expectedDiscount = money(expectedDiscount.add(basketDiscount));
        BigDecimal expectedNet = money(expectedSubtotal.subtract(expectedDiscount).max(BigDecimal.ZERO));
        if (bill.getSubtotal() == null || money(bill.getSubtotal()).compareTo(expectedSubtotal) != 0) {
            errors.add("Bill subtotal does not match its lines");
        }
        if (bill.getDiscountAmount() == null || money(bill.getDiscountAmount()).compareTo(expectedDiscount) != 0) {
            errors.add("Bill discount total does not match its lines");
        }
        if (bill.getNetAmount() == null || money(bill.getNetAmount()).compareTo(expectedNet) != 0) {
            errors.add("Bill net total does not match its lines");
        }
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static void validateLine(RetailAssistantBillLine line, int lineNo, List<String> errors) {
        String prefix = "Line " + lineNo + ": ";
        if (line == null) {
            errors.add(prefix + "product is required");
            return;
        }
        if (line.getItemId() <= 0 && isBlank(line.getBarcode())) errors.add(prefix + "barcode or product id is required");
        if (line.getQuantity() == null || line.getQuantity().compareTo(BigDecimal.ZERO) <= 0) errors.add(prefix + "quantity must be greater than zero");
        if (line.getMrp() == null || line.getMrp().compareTo(BigDecimal.ZERO) <= 0) errors.add(prefix + "MRP must be greater than zero");
        if (line.getEnteredSalePrice() == null || line.getEnteredSalePrice().compareTo(BigDecimal.ZERO) <= 0) errors.add(prefix + "sale price must be greater than zero");
        if (line.getMrp() != null && line.getEnteredSalePrice() != null && line.getEnteredSalePrice().compareTo(line.getMrp()) > 0) errors.add(prefix + "sale price cannot exceed MRP");
        if (line.getDiscountPercent() != null && (line.getDiscountPercent().compareTo(BigDecimal.ZERO) < 0 || line.getDiscountPercent().compareTo(HUNDRED) > 0)) errors.add(prefix + "discount must be between 0 and 100 percent");
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
