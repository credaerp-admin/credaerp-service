package com.saitech.pos.event;

/**
 * Published on the EventBus when a paired mobile device requests saving the active cart
 * as a Quotation or Proforma Invoice.
 *
 * @param deviceId      The paired device's unique ID
 * @param quotationType "QUOTATION" or "PROFORMA"
 * @param customerPhone Optional customer phone number
 * @param customerName  Optional customer name
 * @param customerGstin Optional customer GSTIN
 * @param notes         Optional terms/notes
 */
public record SaveQuotationRequestEvent(
        String deviceId,
        String quotationType,
        String customerPhone,
        String customerName,
        String customerGstin,
        String notes
) {
    public SaveQuotationRequestEvent(String deviceId, String quotationType, String customerPhone, String customerName) {
        this(deviceId, quotationType, customerPhone, customerName, null, null);
    }
}
