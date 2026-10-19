package com.saitech.pos.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class TaxCalculationService {

    public static class TaxBreakdown {
        private final BigDecimal taxableValue;
        private final BigDecimal cgst;
        private final BigDecimal sgst;
        private final BigDecimal igst;
        private final BigDecimal totalTax;
        private final BigDecimal netAmount;
        private final BigDecimal cessAmount;

        public TaxBreakdown(BigDecimal taxableValue, BigDecimal cgst, BigDecimal sgst, BigDecimal igst,
                            BigDecimal totalTax, BigDecimal netAmount, BigDecimal cessAmount) {
            this.taxableValue = taxableValue;
            this.cgst = cgst;
            this.sgst = sgst;
            this.igst = igst;
            this.totalTax = totalTax;
            this.netAmount = netAmount;
            this.cessAmount = cessAmount != null ? cessAmount : BigDecimal.ZERO;
        }

        public BigDecimal getTaxableValue() {
            return taxableValue;
        }

        public BigDecimal getCgst() {
            return cgst;
        }

        public BigDecimal getSgst() {
            return sgst;
        }

        public BigDecimal getIgst() {
            return igst;
        }

        public BigDecimal getTotalTax() {
            return totalTax;
        }

        public BigDecimal getNetAmount() {
            return netAmount;
        }

        /** Ad valorem cess on taxable (0 when not applicable). */
        public BigDecimal getCessAmount() {
            return cessAmount;
        }
    }

    public TaxBreakdown calculate(BigDecimal amount, BigDecimal taxPercent, boolean isInterstate, boolean inclusive) {
        return calculate(amount, taxPercent, isInterstate, inclusive, BigDecimal.ZERO);
    }

    /**
     * @param cessPercent additional ad valorem % on taxable (e.g. compensation cess); 0 for normal GST-only lines.
     */
    public TaxBreakdown calculate(BigDecimal amount, BigDecimal taxPercent, boolean isInterstate, boolean inclusive,
                                  BigDecimal cessPercent) {
        if (amount == null) {
            amount = BigDecimal.ZERO;
        }
        if (taxPercent == null) {
            taxPercent = BigDecimal.ZERO;
        }
        if (cessPercent == null) {
            cessPercent = BigDecimal.ZERO;
        }

        BigDecimal taxableValue;
        BigDecimal totalTax;
        BigDecimal netAmount;
        BigDecimal cessAmount;

        BigDecimal hundred = BigDecimal.valueOf(100);
        if (inclusive) {
            netAmount = amount.setScale(2, RoundingMode.HALF_UP);
            BigDecimal divisor = BigDecimal.ONE
                    .add(taxPercent.divide(hundred, 8, RoundingMode.HALF_UP))
                    .add(cessPercent.divide(hundred, 8, RoundingMode.HALF_UP));
            taxableValue = netAmount.divide(divisor, 2, RoundingMode.HALF_UP);
            
            cessAmount = taxableValue.multiply(cessPercent).divide(hundred, 2, RoundingMode.HALF_UP);
            // C3 Fix: Use proportion rounding for B2C inclusive invoices to prevent portal mismatch
            // Tax is exactly the remainder, ensuring Taxable + Tax + Cess = Net Amount
            totalTax = netAmount.subtract(taxableValue).subtract(cessAmount);
        } else {
            taxableValue = amount.setScale(2, RoundingMode.HALF_UP);
            totalTax = taxableValue.multiply(taxPercent).divide(hundred, 2, RoundingMode.HALF_UP);
            cessAmount = taxableValue.multiply(cessPercent).divide(hundred, 2, RoundingMode.HALF_UP);
            netAmount = taxableValue.add(totalTax).add(cessAmount).setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;

        com.saitech.pos.model.CompanySettings settings = null;
        try {
            if (com.saitech.pos.util.TenantContext.getOptionalTenantId() != null) {
                settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            }
        } catch (Exception ignored) {
        }
        if (settings != null && settings.isCompositionScheme()) {
            return new TaxBreakdown(netAmount, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, netAmount, BigDecimal.ZERO);
        }

        if (taxPercent.compareTo(BigDecimal.ZERO) > 0) {
            if (isInterstate) {
                igst = totalTax;
            } else {
                if (inclusive) {
                    cgst = totalTax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                    sgst = cgst;
                } else {
                    BigDecimal halfRate = taxPercent.divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP);
                    cgst = taxableValue.multiply(halfRate).divide(hundred, 2, RoundingMode.HALF_UP);
                    sgst = cgst;
                    totalTax = cgst.add(sgst);
                    netAmount = taxableValue.add(totalTax).add(cessAmount).setScale(2, RoundingMode.HALF_UP);
                }
            }
        }

        BigDecimal sumParts = taxableValue.add(cgst).add(sgst).add(igst).add(cessAmount);
        if (sumParts.compareTo(netAmount) != 0) {
            BigDecimal diff = netAmount.subtract(sumParts);
            if (isInterstate) {
                igst = igst.add(diff);
            } else {
                taxableValue = taxableValue.add(diff);
            }
        }

        totalTax = cgst.add(sgst).add(igst);
        return new TaxBreakdown(taxableValue, cgst, sgst, igst, totalTax, netAmount, cessAmount);
    }
}
