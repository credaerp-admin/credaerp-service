package com.saitech.pos.util.print;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.service.TaxCalculationService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Utility to project a SaleInvoice for printing without altering the underlying database or accounting records.
 * Used when a customer accepts a discount at checkout but requires a clean, zero-discount invoice on paper/PDF.
 */
public final class InvoicePrintTransformer {

    private InvoicePrintTransformer() {
    }

    /**
     * Creates a transient deep-copy of the given SaleInvoice where all discounts are zeroed out (0% Disc),
     * and line-item amounts / taxable values / taxes are recalculated from the MRP.
     * The original invoice instance and database remain completely unchanged.
     */
    public static SaleInvoice createUndiscountedProjection(SaleInvoice source) {
        if (source == null) {
            return null;
        }

        SaleInvoice copy = new SaleInvoice();
        // Copy standard metadata
        copy.setId(source.getId());
        copy.setInvoiceNo(source.getInvoiceNo());
        copy.setCustomerId(source.getCustomerId());
        copy.setCustomerName(source.getCustomerName());
        copy.setCustomerPhone(source.getCustomerPhone());
        copy.setCustomerAddress(source.getCustomerAddress());
        copy.setCustomerGstin(source.getCustomerGstin());
        copy.setDocumentType(source.getDocumentType());
        copy.setSupplyType(source.getSupplyType());
        copy.setPlaceOfSupplyStateCode(source.getPlaceOfSupplyStateCode());
        copy.setReverseCharge(source.isReverseCharge());
        copy.setFilingPeriod(source.getFilingPeriod());
        copy.setInvoiceDate(source.getInvoiceDate());
        copy.setPaymentMode(source.getPaymentMode());
        copy.setPaymentStatus(source.getPaymentStatus());
        copy.setDoctorName(source.getDoctorName());
        copy.setStatus(source.getStatus());
        copy.setNotes(source.getNotes());
        copy.setCreatedBy(source.getCreatedBy());
        copy.setCreatedByUsername(source.getCreatedByUsername());
        copy.setCreatedAt(source.getCreatedAt());
        copy.setItemCount(source.getItemCount());
        copy.setReferenceId(source.getReferenceId());
        copy.setTransactionId(source.getTransactionId());
        copy.setSignedQrCode(source.getSignedQrCode());
        copy.setIrn(source.getIrn());
        copy.setAckNo(source.getAckNo());
        copy.setAckDate(source.getAckDate());
        copy.setPayments(source.getPayments());

        // Zero out invoice-level discount
        copy.setDiscountAmount(BigDecimal.ZERO);

        TaxCalculationService taxService = new TaxCalculationService();
        List<SaleItem> projectedItems = new ArrayList<>();

        BigDecimal totalMrp = BigDecimal.ZERO;
        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        if (source.getItems() != null) {
            for (SaleItem item : source.getItems()) {
                if (item == null) continue;
                SaleItem itemCopy = new SaleItem();
                // Copy item identifiers & details
                itemCopy.setId(item.getId());
                itemCopy.setSalesId(item.getSalesId());
                itemCopy.setItemId(item.getItemId());
                itemCopy.setBarcode(item.getBarcode());
                itemCopy.setBatchId(item.getBatchId());
                itemCopy.setVariantId(item.getVariantId());
                itemCopy.setVariantName(item.getVariantName());
                itemCopy.setItemName(item.getItemName());
                itemCopy.setGenericName(item.getGenericName());
                itemCopy.setManufacturerName(item.getManufacturerName());
                itemCopy.setVendorName(item.getVendorName());
                itemCopy.setNetContent(item.getNetContent());
                itemCopy.setBatchNo(item.getBatchNo());
                itemCopy.setHsnCode(item.getHsnCode());
                itemCopy.setExpiryDate(item.getExpiryDate());
                itemCopy.setQuantity(item.getQuantity());
                itemCopy.setLooseQuantity(item.getLooseQuantity());
                itemCopy.setUnitRatio(item.getUnitRatio());
                itemCopy.setLoose(item.isLoose());
                itemCopy.setFreeQuantity(item.getFreeQuantity());
                itemCopy.setMrp(item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                itemCopy.setTaxPercent(item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO);
                itemCopy.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
                itemCopy.setGstSupplyCategory(item.getGstSupplyCategory());
                itemCopy.setInterstate(item.isInterstate());

                // Zero out all discount fields on line item
                itemCopy.setDiscountPercent(BigDecimal.ZERO);
                itemCopy.setFlatDiscount(BigDecimal.ZERO);
                itemCopy.setSchemeDiscountPercent(BigDecimal.ZERO);
                itemCopy.setDiscountAmount(BigDecimal.ZERO);
                itemCopy.setAllocatedDiscount(BigDecimal.ZERO);

                // Calculate chargeable quantity (packs + loose / ratio)
                BigDecimal unitRatio = itemCopy.getUnitRatio();
                if (unitRatio == null || unitRatio.compareTo(BigDecimal.ZERO) <= 0) {
                    unitRatio = BigDecimal.ONE;
                }
                BigDecimal packQty = BigDecimal.valueOf(itemCopy.getQuantity());
                BigDecimal looseQty = BigDecimal.valueOf(itemCopy.getLooseQuantity());
                BigDecimal chargeableQty = packQty.add(looseQty.divide(unitRatio, 4, RoundingMode.HALF_UP));

                // Undiscounted line total = MRP * chargeable quantity
                BigDecimal lineTotal = itemCopy.getMrp().multiply(chargeableQty).setScale(2, RoundingMode.HALF_UP);

                // Back-calculate taxable value and GST from inclusive MRP
                TaxCalculationService.TaxBreakdown breakdown = taxService.calculate(
                        lineTotal,
                        itemCopy.getTaxPercent(),
                        itemCopy.isInterstate(),
                        true,
                        itemCopy.getCessPercent()
                );

                itemCopy.setItemPrice(breakdown.getTaxableValue());
                itemCopy.setTaxableValue(breakdown.getTaxableValue());
                itemCopy.setAdjustedTaxableValue(breakdown.getTaxableValue());
                itemCopy.setCgstAmount(breakdown.getCgst());
                itemCopy.setSgstAmount(breakdown.getSgst());
                itemCopy.setIgstAmount(breakdown.getIgst());
                itemCopy.setTaxAmount(breakdown.getTotalTax());
                itemCopy.setCessAmount(breakdown.getCessAmount());
                itemCopy.setNetAmount(breakdown.getNetAmount());

                totalMrp = totalMrp.add(lineTotal);
                totalTaxable = totalTaxable.add(breakdown.getTaxableValue());
                totalCgst = totalCgst.add(breakdown.getCgst());
                totalSgst = totalSgst.add(breakdown.getSgst());
                totalIgst = totalIgst.add(breakdown.getIgst());
                totalTax = totalTax.add(breakdown.getTotalTax());
                totalNet = totalNet.add(breakdown.getNetAmount());

                projectedItems.add(itemCopy);
            }
        }

        copy.setItems(projectedItems);
        copy.setTotalAmount(totalMrp);
        copy.setTaxableAmount(totalTaxable);
        copy.setCgstAmount(totalCgst);
        copy.setSgstAmount(totalSgst);
        copy.setIgstAmount(totalIgst);
        copy.setTaxAmount(totalTax);

        // Apply round off matching totalNet
        BigDecimal roundedTotal = totalNet.setScale(0, RoundingMode.HALF_UP);
        BigDecimal roundOff = roundedTotal.subtract(totalNet);
        copy.setRoundOff(roundOff);
        copy.setNetAmount(roundedTotal);
        copy.setPaidAmount(roundedTotal);
        copy.setBalanceAmount(BigDecimal.ZERO);

        return copy;
    }
}
