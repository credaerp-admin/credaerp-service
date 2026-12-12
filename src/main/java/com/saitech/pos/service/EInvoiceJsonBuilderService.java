package com.saitech.pos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dto.einvoice.EInvoiceRequest;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.dao.CompanySettingsDAO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class EInvoiceJsonBuilderService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();

    public String buildEInvoiceJson(SaleInvoice invoice) throws Exception {
        EInvoiceRequest request = buildEInvoiceRequest(invoice);
        ObjectMapper mapper = new ObjectMapper();
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(request);
    }

    public EInvoiceRequest buildEInvoiceRequest(SaleInvoice invoice) throws Exception {
        CompanySettings settings = companySettingsDAO.getSettings();
        if (settings == null) {
            throw new Exception("Company settings not found.");
        }

        EInvoiceRequest request = new EInvoiceRequest();
        request.setVersion("1.1");

        // Transaction Details
        EInvoiceRequest.TranDtls tranDtls = new EInvoiceRequest.TranDtls();
        tranDtls.setSupTyp("B2B");
        tranDtls.setRegRev(invoice.isReverseCharge() ? "Y" : "N");
        tranDtls.setIgstOnIntra("N");
        request.setTranDtls(tranDtls);

        // Document Details
        EInvoiceRequest.DocDtls docDtls = new EInvoiceRequest.DocDtls();
        docDtls.setTyp("INV");
        docDtls.setNo(invoice.getInvoiceNo());
        docDtls.setDt(invoice.getInvoiceDate().format(DATE_FORMATTER));
        request.setDocDtls(docDtls);

        // Seller Details
        EInvoiceRequest.PartyDtls seller = new EInvoiceRequest.PartyDtls();
        seller.setGstin(settings.getGstin() != null ? settings.getGstin() : settings.getGstNo());
        seller.setLglNm(settings.getPharmacyName());
        seller.setAddr1(settings.getFullAddress());
        seller.setLoc(settings.getCity() != null ? settings.getCity() : "NA");
        seller.setPin((settings.getPincode() != null && !settings.getPincode().isBlank()) ? Integer.parseInt(settings.getPincode()) : 0);
        seller.setStcd(settings.getStateCode() != null ? settings.getStateCode() : "0");
        request.setSellerDtls(seller);

        // Buyer Details
        EInvoiceRequest.PartyDtls buyer = new EInvoiceRequest.PartyDtls();
        buyer.setGstin(invoice.getCustomerGstin());
        buyer.setLglNm(invoice.getCustomerName());
        buyer.setAddr1(invoice.getCustomerAddress() != null ? invoice.getCustomerAddress() : "NA");
        buyer.setLoc(invoice.getPlaceOfSupplyStateCode()); // Placeholder
        buyer.setPin(999999); // Placeholder
        buyer.setStcd(invoice.getPlaceOfSupplyStateCode());
        buyer.setPos(invoice.getPlaceOfSupplyStateCode());
        request.setBuyerDtls(buyer);

        // Item List
        List<EInvoiceRequest.Item> itemList = new ArrayList<>();
        int slNo = 1;
        for (SaleItem item : invoice.getItems()) {
            EInvoiceRequest.Item i = new EInvoiceRequest.Item();
            i.setSlNo(String.valueOf(slNo++));
            i.setPrdDesc(item.getItemName());
            i.setIsServc("N");
            i.setHsnCd(item.getHsnCode());
            BigDecimal chargeableQty = com.saitech.pos.util.PharmacyQuantityUtil.computeEffectivePackCount(
                    item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
            if (chargeableQty.compareTo(BigDecimal.ZERO) <= 0) {
                chargeableQty = BigDecimal.ONE;
            }
            i.setQty(scale(chargeableQty));
            i.setFreeQty(BigDecimal.valueOf(Math.max(0, item.getFreeQuantity())));
            i.setUnit("NOS");

            BigDecimal assAmt = scale(item.getTaxableValue());
            BigDecimal mrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
            BigDecimal taxPct = item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO;
            BigDecimal taxFactor = BigDecimal.ONE.add(taxPct.divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP));
            BigDecimal grossExGst = mrp.multiply(chargeableQty).divide(taxFactor, 2, RoundingMode.HALF_UP);
            BigDecimal unitPrice = grossExGst.divide(chargeableQty, 2, RoundingMode.HALF_UP);
            BigDecimal totAmt = scale(unitPrice.multiply(chargeableQty));
            if (totAmt.compareTo(assAmt) < 0) {
                totAmt = assAmt;
                unitPrice = totAmt.divide(chargeableQty, 2, RoundingMode.HALF_UP);
                totAmt = scale(unitPrice.multiply(chargeableQty));
            }
            BigDecimal exGstDiscount = scale(totAmt.subtract(assAmt).max(BigDecimal.ZERO));

            i.setUnitPrice(scale(unitPrice));
            i.setTotAmt(totAmt);
            i.setDiscount(exGstDiscount);
            i.setAssAmt(assAmt);
            i.setGstRt(scale(item.getTaxPercent()));
            i.setIgstAmt(scale(item.getIgstAmount()));
            i.setCgstAmt(scale(item.getCgstAmount()));
            i.setSgstAmt(scale(item.getSgstAmount()));
            i.setTotItemVal(scale(item.getNetAmount()));
            itemList.add(i);
        }
        request.setItemList(itemList);

        // Value Details
        EInvoiceRequest.ValDtls valDtls = new EInvoiceRequest.ValDtls();
        valDtls.setAssVal(scale(invoice.getTaxableAmount()));
        valDtls.setCgstVal(scale(invoice.getCgstAmount()));
        valDtls.setSgstVal(scale(invoice.getSgstAmount()));
        valDtls.setIgstVal(scale(invoice.getIgstAmount()));
        valDtls.setTotInvVal(scale(invoice.getNetAmount()));
        request.setValDtls(valDtls);

        return request;
    }

    private BigDecimal scale(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
