package com.saitech.pos.service;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.service.TaxCalculationService;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

public class POSCartService {

    private final ObservableList<SaleItem> billItems = FXCollections.observableArrayList();
    private final TaxCalculationService taxCalculationService = new TaxCalculationService();

    public ObservableList<SaleItem> getBillItems() {
        return billItems;
    }

    public void clearCart() {
        billItems.clear();
    }

    public void removeItem(SaleItem item) {
        billItems.remove(item);
    }

    public SaleItem addOrUpdateItem(Item item, ItemBatch batch, ItemVariant variant) {
        Optional<SaleItem> existing = billItems.stream()
                .filter(si -> si.getItemId() == item.getId() &&
                        (variant == null || (si.getVariantId() != null && si.getVariantId().equals(variant.getId()))) &&
                        sameBatchSelection(si, batch))
                .findFirst();

        if (existing.isPresent()) {
            SaleItem existingItem = existing.get();
            // Default behavior: increment quantity
            existingItem.setQuantity(existingItem.getQuantity() + 1);
            recalculateItemTaxes(existingItem);
            
            // Trigger UI update
            int index = billItems.indexOf(existingItem);
            billItems.set(index, existingItem);
            return existingItem;
        } else {
            SaleItem newItem = createSaleItem(item, batch, variant);
            recalculateItemTaxes(newItem);
            billItems.add(newItem);
            return newItem;
        }
    }

    public void recalculateItemTaxes(SaleItem item) {
        recalculateItemTaxes(item, com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings());
    }

    public void recalculateItemTaxes(SaleItem item, com.saitech.pos.model.CompanySettings compSettings) {
        BigDecimal unitRatio = item.getUnitRatio();
        if (unitRatio.compareTo(BigDecimal.ZERO) == 0) unitRatio = BigDecimal.ONE;

        BigDecimal totalPiecesBd = BigDecimal.valueOf(item.getQuantity())
                .multiply(unitRatio)
                .add(BigDecimal.valueOf(item.getLooseQuantity()));

        BigDecimal piecePrice = item.getMrp().divide(unitRatio, 8, RoundingMode.HALF_UP);
        BigDecimal grossTotal = piecePrice.multiply(totalPiecesBd);

        BigDecimal effectiveDiscPct = (item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO)
                .max(item.getSchemeDiscountPercent() != null ? item.getSchemeDiscountPercent() : BigDecimal.ZERO);
        BigDecimal flatDisc = item.getFlatDiscount() != null && item.getFlatDiscount().compareTo(BigDecimal.ZERO) > 0
                ? item.getFlatDiscount() : BigDecimal.ZERO;

        BigDecimal discountAmount = BigDecimal.ZERO;
        if (effectiveDiscPct.compareTo(BigDecimal.ZERO) > 0) {
            discountAmount = grossTotal.multiply(effectiveDiscPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
        discountAmount = discountAmount.add(flatDisc).min(grossTotal).setScale(2, RoundingMode.HALF_UP);

        BigDecimal netTotal = grossTotal.subtract(discountAmount).max(BigDecimal.ZERO);

        BigDecimal effectiveTaxPercent = item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO;
        if (com.saitech.pos.util.Capabilities.supportsVariants()) {
            if (compSettings != null && compSettings.isApparelGstSlabEnabled()) {
                String hsn = item.getHsnCode() != null ? item.getHsnCode().trim() : "";
                if (hsn.isEmpty() || hsn.startsWith("61") || hsn.startsWith("62") || hsn.startsWith("63")) {
                    BigDecimal effectivePackCount = totalPiecesBd.divide(unitRatio, 8, RoundingMode.HALF_UP)
                            .add(BigDecimal.valueOf(Math.max(0, item.getFreeQuantity())));
                    BigDecimal pieces = effectivePackCount.compareTo(BigDecimal.ZERO) > 0 ? effectivePackCount : BigDecimal.ONE;
                    BigDecimal pieceNetPrice = netTotal.divide(pieces, 2, RoundingMode.HALF_UP);
                    BigDecimal thresh = compSettings.getApparelSlabThreshold() != null
                            ? compSettings.getApparelSlabThreshold() : new BigDecimal("2500.00");
                    if (pieceNetPrice.compareTo(thresh) > 0) {
                        effectiveTaxPercent = compSettings.getApparelHigherTaxPercent() != null
                                ? compSettings.getApparelHigherTaxPercent() : new BigDecimal("18.00");
                    } else {
                        effectiveTaxPercent = compSettings.getApparelLowerTaxPercent() != null
                                ? compSettings.getApparelLowerTaxPercent() : new BigDecimal("5.00");
                    }
                    item.setTaxPercent(effectiveTaxPercent);
                }
            }
        }

        boolean isInterstate = false; // Usually fetched from Context/Customer
        TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                netTotal, effectiveTaxPercent, isInterstate, true, item.getCessPercent());

        item.setTaxableValue(breakdown.getTaxableValue());
        item.setCgstAmount(breakdown.getCgst());
        item.setSgstAmount(breakdown.getSgst());
        item.setIgstAmount(breakdown.getIgst());
        item.setTaxAmount(breakdown.getTotalTax());
        item.setCessAmount(breakdown.getCessAmount());
        item.setNetAmount(breakdown.getNetAmount());
        item.setDiscountAmount(discountAmount);
    }

    public SaleItem createSaleItem(Item item, ItemBatch batch, ItemVariant variant) {
        SaleItem saleItem = new SaleItem();
        saleItem.setItemId(item.getId());
        saleItem.setItemName(item.getName());
        saleItem.setGenericName(item.getGenericName());
        saleItem.setHsnCode(item.getHsnCode());
        saleItem.setRackName(item.getRackName());
        saleItem.setGstSupplyCategory(item.getGstSupplyCategory() != null ? item.getGstSupplyCategory() : "TAXABLE");

        boolean isRetail = !com.saitech.pos.util.FeatureFlags.isPharmacy();
        if (variant != null) {
            saleItem.setVariantId(variant.getId());
            saleItem.setVariantName(variant.getVariantName());
            BigDecimal tagMrp = variant.getMrp() != null ? variant.getMrp() : (item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
            BigDecimal rate = (isRetail && variant.getSellingRate() != null && variant.getSellingRate().compareTo(BigDecimal.ZERO) > 0)
                    ? variant.getSellingRate()
                    : tagMrp;
            saleItem.setTagMrp(tagMrp);
            saleItem.setMrp(rate);
            saleItem.setPurchaseRate(variant.getPurchaseRate() != null ? variant.getPurchaseRate() : BigDecimal.ZERO);
            saleItem.setUnitRatio(BigDecimal.ONE);
            saleItem.setQuantity(1);
        } else if (batch != null) {
            saleItem.setBatchId(batch.getId());
            saleItem.setBatchNo(batch.getBatchNo());
            saleItem.setExpiryDate(batch.getExpiryDate());
            BigDecimal tagMrp = batch.getMrp() != null ? batch.getMrp() : (item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
            BigDecimal rate = (isRetail && item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0)
                    ? item.getSellingRate()
                    : tagMrp;
            saleItem.setTagMrp(tagMrp);
            saleItem.setMrp(rate);
            saleItem.setPurchaseRate(batch.getPurchaseRate() != null ? batch.getPurchaseRate() : BigDecimal.ZERO);
            saleItem.setUnitRatio(item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0 ? item.getUnitRatio() : BigDecimal.ONE);
            saleItem.setQuantity(1);
        } else {
            BigDecimal tagMrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
            BigDecimal rate = (isRetail && item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0)
                    ? item.getSellingRate()
                    : tagMrp;
            saleItem.setTagMrp(tagMrp);
            saleItem.setMrp(rate);
            saleItem.setPurchaseRate(item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
            saleItem.setUnitRatio(item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0 ? item.getUnitRatio() : BigDecimal.ONE);
            saleItem.setQuantity(1);
        }

        saleItem.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
        saleItem.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
        return saleItem;
    }

    private boolean sameBatchSelection(SaleItem saleItem, ItemBatch batch) {
        if (saleItem == null || batch == null) return false;
        if (saleItem.getBatchId() > 0 && batch.getId() > 0) return saleItem.getBatchId() == batch.getId();
        return Objects.equals(saleItem.getBatchNo(), batch.getBatchNo());
    }

    public BigDecimal calculateCurrentNetTotal() {
        return billItems.stream()
                .map(SaleItem::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
