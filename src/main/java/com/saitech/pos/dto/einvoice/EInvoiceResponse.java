package com.saitech.pos.dto.einvoice;

import lombok.Data;
import java.util.List;

@Data
public class EInvoiceResponse {
    private String Irn;
    private Long AckNo;
    private String AckDt;
    private String SignedInvoice;
    private String SignedQRCode;
    private String Status;
    private List<ErrorDetail> ErrorDetails;

    @Data
    public static class ErrorDetail {
        private String ErrorCode;
        private String ErrorMessage;
    }
}
