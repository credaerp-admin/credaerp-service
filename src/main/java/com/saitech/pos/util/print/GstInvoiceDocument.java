package com.saitech.pos.util.print;

import java.math.BigDecimal;
import java.util.List;

public record GstInvoiceDocument(
        String title,
        HeaderSection header,
        CustomerSection customer,
        MetadataSection metadata,
        List<ItemLine> items,
        SummarySection summary,
        FooterSection footer,
        EInvoiceSection eInvoice,
        String billingMode,
        String salesChannel) {

    public GstInvoiceDocument {
        title = title == null || title.isBlank() ? "GST Invoice" : title;
        items = items == null ? List.of() : List.copyOf(items);
        summary = summary == null ? new SummarySection(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "Rupees Zero Only") : summary;
        billingMode = "SMART".equalsIgnoreCase(billingMode) ? "SMART" : "NORMAL";
        salesChannel = "WHOLESALE".equalsIgnoreCase(salesChannel) ? "WHOLESALE" : "RETAIL";
    }

    public boolean isSmartRetail() {
        return !com.saitech.pos.util.FeatureFlags.isPharmacy() && "SMART".equalsIgnoreCase(billingMode);
    }

    public record HeaderSection(
            String pharmacyName,
            String address,
            String phone,
            String email,
            String gstin,
            List<String> drugLicenses) {
        public HeaderSection {
            pharmacyName = GstInvoiceSupport.safe(pharmacyName, com.saitech.pos.util.FeatureFlags.getBrandName());
            address = GstInvoiceSupport.safe(address, "-");
            phone = GstInvoiceSupport.safe(phone, "-");
            email = GstInvoiceSupport.safe(email, "-");
            gstin = GstInvoiceSupport.safe(gstin, "-");
            drugLicenses = drugLicenses == null ? List.of() : drugLicenses.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .toList();
        }
    }

    public record CustomerSection(
            String name,
            String address,
            String mobile,
            String gstin,
            String doctorName,
            String placeOfSupply) {
        public CustomerSection {
            name = GstInvoiceSupport.safe(name, "Walk-in Customer");
            address = GstInvoiceSupport.safe(address, "-");
            mobile = GstInvoiceSupport.safe(mobile, "-");
            gstin = GstInvoiceSupport.safe(gstin, "-");
            doctorName = GstInvoiceSupport.safe(doctorName, "-");
            placeOfSupply = GstInvoiceSupport.safe(placeOfSupply, "-");
        }
    }

    public record MetadataSection(
            String invoiceNumber,
            String issuedAt,
            String cashierName,
            String referenceId,
            String documentType,
            String paymentMode,
            String reverseCharge,
            String paymentStatus,
            BigDecimal paidAmount,
            BigDecimal balanceDue,
            String creditDueDate) {
        public MetadataSection {
            invoiceNumber = GstInvoiceSupport.safe(invoiceNumber, "-");
            issuedAt = GstInvoiceSupport.safe(issuedAt, "-");
            cashierName = GstInvoiceSupport.safe(cashierName, "System");
            referenceId = GstInvoiceSupport.safe(referenceId, "-");
            documentType = GstInvoiceSupport.safe(documentType, "INV");
            paymentMode = GstInvoiceSupport.safe(paymentMode, "-");
            reverseCharge = GstInvoiceSupport.safe(reverseCharge, "No");
            paymentStatus = GstInvoiceSupport.safe(paymentStatus, "Paid");
            paidAmount = GstInvoiceSupport.amount(paidAmount);
            balanceDue = GstInvoiceSupport.amount(balanceDue);
            creditDueDate = GstInvoiceSupport.safe(creditDueDate, "-");
        }

        public MetadataSection(
                String invoiceNumber,
                String issuedAt,
                String cashierName,
                String referenceId,
                String documentType,
                String paymentMode,
                String reverseCharge) {
            this(invoiceNumber, issuedAt, cashierName, referenceId, documentType, paymentMode, reverseCharge, "Paid", BigDecimal.ZERO, BigDecimal.ZERO, "-");
        }
    }

    public record ItemLine(
            int serialNo,
            String itemName,
            String hsnCode,
            String manufacturerName,
            String netContent,
            String quantityText,
            String unitText,
            String sku,
            String batchNumber,
            String expiryDate,
            BigDecimal itemTotal,
            BigDecimal mrp,
            String discountDisplay,
            BigDecimal discountValue,
            BigDecimal taxableValue,
            BigDecimal cgstRate,
            BigDecimal sgstRate,
            BigDecimal igstRate,
            BigDecimal finalAmount) {
        public ItemLine {
            itemName = GstInvoiceSupport.safe(itemName, "Item");
            hsnCode = GstInvoiceSupport.safe(hsnCode, "-");
            manufacturerName = GstInvoiceSupport.safe(manufacturerName, "-");
            netContent = GstInvoiceSupport.safe(netContent, "-");
            quantityText = GstInvoiceSupport.safe(quantityText, "0");
            unitText = GstInvoiceSupport.safe(unitText, "Unit");
            sku = GstInvoiceSupport.safe(sku, "-");
            batchNumber = GstInvoiceSupport.safe(batchNumber, "-");
            expiryDate = GstInvoiceSupport.safe(expiryDate, "-");
            itemTotal = GstInvoiceSupport.amount(itemTotal);
            mrp = GstInvoiceSupport.amount(mrp);
            discountDisplay = GstInvoiceSupport.safe(discountDisplay, "-");
            discountValue = GstInvoiceSupport.amount(discountValue);
            taxableValue = GstInvoiceSupport.amount(taxableValue);
            cgstRate = GstInvoiceSupport.amount(cgstRate);
            sgstRate = GstInvoiceSupport.amount(sgstRate);
            igstRate = GstInvoiceSupport.amount(igstRate);
            finalAmount = GstInvoiceSupport.amount(finalAmount);
        }
    }

    public record SummarySection(
            int totalItems,
            BigDecimal totalMrpValue,
            BigDecimal totalDiscount,
            BigDecimal taxableAmount,
            BigDecimal cgstTotal,
            BigDecimal sgstTotal,
            BigDecimal igstTotal,
            BigDecimal roundOff,
            BigDecimal grandTotal,
            String amountInWords) {
        public SummarySection {
            totalMrpValue = GstInvoiceSupport.amount(totalMrpValue);
            totalDiscount = GstInvoiceSupport.amount(totalDiscount);
            taxableAmount = GstInvoiceSupport.amount(taxableAmount);
            cgstTotal = GstInvoiceSupport.amount(cgstTotal);
            sgstTotal = GstInvoiceSupport.amount(sgstTotal);
            igstTotal = GstInvoiceSupport.amount(igstTotal);
            roundOff = GstInvoiceSupport.amount(roundOff);
            grandTotal = GstInvoiceSupport.amount(grandTotal);
            amountInWords = GstInvoiceSupport.safe(amountInWords, "Rupees Zero Only");
        }
    }

    public record FooterSection(
            String termsAndConditions,
            String returnPolicy,
            String signatureLabel,
            String signatureValue) {
        public FooterSection {
            termsAndConditions = GstInvoiceSupport.safe(termsAndConditions, "-");
            returnPolicy = GstInvoiceSupport.safe(returnPolicy, "-");
            signatureLabel = GstInvoiceSupport.safe(signatureLabel, "Authorised Signatory");
            signatureValue = GstInvoiceSupport.safe(signatureValue, "Authorised Signatory");
        }
    }

    public record EInvoiceSection(
            String irn,
            String ackNo,
            String ackDate,
            String signedQrCode) {
        public EInvoiceSection {
            irn = GstInvoiceSupport.safe(irn, null);
            ackNo = GstInvoiceSupport.safe(ackNo, null);
            ackDate = GstInvoiceSupport.safe(ackDate, null);
            signedQrCode = GstInvoiceSupport.safe(signedQrCode, null);
        }

        public boolean isPresent() {
            return irn != null && !irn.isBlank();
        }
    }
}
