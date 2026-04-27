package com.saitech.pos.service;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class EInvoiceValidationService {

    private static final Pattern GSTIN_PATTERN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}$");

    @Data
    @Builder
    public static class ValidationResult {
        private final boolean valid;
        private final List<String> errors;

        public static ValidationResult success() {
            return ValidationResult.builder().valid(true).errors(new ArrayList<>()).build();
        }

        public static ValidationResult failure(List<String> errors) {
            return ValidationResult.builder().valid(false).errors(errors).build();
        }
    }

    public ValidationResult validate(SaleInvoice invoice) {
        List<String> errors = new ArrayList<>();

        // 1. Invoice Basics
        if (invoice.getInvoiceNo() == null || invoice.getInvoiceNo().isBlank()) {
            errors.add("Invoice number is mandatory.");
        }
        if (invoice.getNetAmount().compareTo(BigDecimal.ZERO) <= 0) {
            errors.add("Invoice total must be greater than zero.");
        }

        // 2. GSTIN Validation
        String gstin = invoice.getCustomerGstin();
        if (gstin == null || gstin.isBlank()) {
            errors.add("Buyer GSTIN is mandatory for B2B E-Invoice.");
        } else if (!GSTIN_PATTERN.matcher(gstin).matches()) {
            errors.add("Buyer GSTIN format is invalid.");
        }

        // 3. Item Validations (HSN)
        if (invoice.getItems() == null || invoice.getItems().isEmpty()) {
            errors.add("Invoice must have at least one item.");
        } else {
            for (SaleItem item : invoice.getItems()) {
                if (item.getHsnCode() == null || item.getHsnCode().isBlank()) {
                    errors.add("HSN Code missing for item: " + item.getItemName());
                }
            }
        }

        // 4. Tax Correctness
        // Either IGST OR (CGST + SGST)
        boolean hasIgst = invoice.getIgstAmount().compareTo(BigDecimal.ZERO) > 0;
        boolean hasCgstSgst = invoice.getCgstAmount().compareTo(BigDecimal.ZERO) > 0 || 
                             invoice.getSgstAmount().compareTo(BigDecimal.ZERO) > 0;

        if (hasIgst && hasCgstSgst) {
            errors.add("Invalid tax structure: Both IGST and CGST/SGST present.");
        }

        // 5. Inter-state vs Intra-state logic
        // Assuming the first 2 digits of GSTIN are state code
        com.saitech.pos.model.CompanySettings settings = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
        String sellerState = settings.getStateCode();
        if (sellerState == null || sellerState.isBlank()) {
            sellerState = "19"; // Fallback
        }
        
        String buyerState = gstin != null && gstin.length() >= 2 ? gstin.substring(0, 2) : "";

        if (!buyerState.isEmpty()) {
            boolean isInterstate = !sellerState.equals(buyerState);
            if (isInterstate && !hasIgst && hasCgstSgst) {
                errors.add("Inter-state invoice must have IGST (Seller State: " + sellerState + ", Buyer State: " + buyerState + ").");
            }
            if (!isInterstate && hasIgst && !hasCgstSgst) {
                errors.add("Intra-state invoice must have CGST/SGST (Seller State: " + sellerState + ", Buyer State: " + buyerState + ").");
            }
        }

        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(errors);
    }
}
