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

        public TaxBreakdown(BigDecimal taxableValue, BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal totalTax, BigDecimal netAmount) {
            this.taxableValue = taxableValue;
            this.cgst = cgst;
            this.sgst = sgst;
            this.igst = igst;
            this.totalTax = totalTax;
            this.netAmount = netAmount;
        }

        public BigDecimal getTaxableValue() { return taxableValue; }
        public BigDecimal getCgst() { return cgst; }
        public BigDecimal getSgst() { return sgst; }
        public BigDecimal getIgst() { return igst; }
        public BigDecimal getTotalTax() { return totalTax; }
        public BigDecimal getNetAmount() { return netAmount; }
    }

    /**
     * Calculates tax breakdown for an amount (can be MRP/Net or Taxable Value).
     * 
     * @param amount The base amount
     * @param taxPercent Total GST percentage
     * @param isInterstate True if IGST should be applied
     * @param inclusive True if the amount already includes tax (MRP based)
     * @return TaxBreakdown
     */
    public TaxBreakdown calculate(BigDecimal amount, BigDecimal taxPercent, boolean isInterstate, boolean inclusive) {
        if (amount == null) amount = BigDecimal.ZERO;
        if (taxPercent == null) taxPercent = BigDecimal.ZERO;

        BigDecimal taxableValue;
        BigDecimal totalTax;
        BigDecimal netAmount;

        if (inclusive) {
            // Net Amount = Taxable + Tax
            // Taxable = Net / (1 + Rate/100)
            netAmount = amount.setScale(2, RoundingMode.HALF_UP);
            BigDecimal divisor = BigDecimal.ONE.add(taxPercent.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
            taxableValue = netAmount.divide(divisor, 2, RoundingMode.HALF_UP);
            totalTax = netAmount.subtract(taxableValue);
        } else {
            // Taxable Value is given
            taxableValue = amount.setScale(2, RoundingMode.HALF_UP);
            totalTax = taxableValue.multiply(taxPercent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            netAmount = taxableValue.add(totalTax);
        }

        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;

        if (taxPercent.compareTo(BigDecimal.ZERO) > 0) {
            if (isInterstate) {
                igst = totalTax;
            } else {
                // Split totalTax into CGST and SGST
                // Use residual to ensure precision (CGST + SGST == totalTax)
                cgst = totalTax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                sgst = totalTax.subtract(cgst);
            }
        }

        // Final Rounding Integrity Check (Point 3: taxable + cgst + sgst = netAmount)
        BigDecimal sumOfParts = taxableValue.add(cgst).add(sgst).add(igst);
        if (sumOfParts.compareTo(netAmount) != 0) {
            BigDecimal diff = netAmount.subtract(sumOfParts);
            // Adjust the last tax component by the difference (typically ±0.01)
            if (isInterstate) {
                igst = igst.add(diff);
            } else {
                sgst = sgst.add(diff);
            }
            // Re-sync total tax
            totalTax = cgst.add(sgst).add(igst);
        }

        return new TaxBreakdown(taxableValue, cgst, sgst, igst, totalTax, netAmount);
    }
}
