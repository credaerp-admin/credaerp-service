package com.saitech.pos.dto.einvoice;

import lombok.Data;
import java.math.BigDecimal;
import java.util.List;

@Data
public class EInvoiceRequest {
    private String Version = "1.1";
    private TranDtls TranDtls;
    private DocDtls DocDtls;
    private PartyDtls SellerDtls;
    private PartyDtls BuyerDtls;
    private List<Item> ItemList;
    private ValDtls ValDtls;

    @Data
    public static class TranDtls {
        private String TaxSch = "GST";
        private String SupTyp; // B2B, B2C, EXP
        private String RegRev = "N";
        private String IgstOnIntra = "N";
    }

    @Data
    public static class DocDtls {
        private String Typ; // INV, CRN, DBN
        private String No;
        private String Dt; // dd/MM/yyyy
    }

    @Data
    public static class PartyDtls {
        private String Gstin;
        private String LglNm;
        private String Addr1;
        private String Loc;
        private Integer Pin;
        private String Stcd;
        private String Pos; // only for buyer
    }

    @Data
    public static class Item {
        private String SlNo;
        private String PrdDesc;
        private String IsServc = "N";
        private String HsnCd;
        private BigDecimal Qty;
        private BigDecimal FreeQty;
        private String Unit;
        private BigDecimal UnitPrice;
        private BigDecimal TotAmt;
        private BigDecimal Discount;
        private BigDecimal AssAmt;
        private BigDecimal GstRt;
        private BigDecimal IgstAmt;
        private BigDecimal CgstAmt;
        private BigDecimal SgstAmt;
        private BigDecimal TotItemVal;
    }

    @Data
    public static class ValDtls {
        private BigDecimal AssVal;
        private BigDecimal CgstVal;
        private BigDecimal SgstVal;
        private BigDecimal IgstVal;
        private BigDecimal TotInvVal;
    }
}
