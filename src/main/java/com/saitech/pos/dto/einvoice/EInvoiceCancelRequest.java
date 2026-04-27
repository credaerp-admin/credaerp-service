package com.saitech.pos.dto.einvoice;

import lombok.Data;

@Data
public class EInvoiceCancelRequest {
    private String Irn;
    private String CnlRsn; // 1: Duplicate, 2: Data Entry Mistake, 3: Order Cancelled, 4: Others
    private String CnlRem;
}
