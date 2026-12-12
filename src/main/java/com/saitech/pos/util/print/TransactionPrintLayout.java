package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class TransactionPrintLayout {
    private static final double PAGE_WIDTH = 794;
    private static final double A4_PAGE_HEIGHT = PAGE_WIDTH * (841.89 / 595.28);
    /**
     * Transaction documents are designed for the upper half of an A4 sheet.
     * Keeping one shared height is important: invoice-like documents must
     * produce the same paper geometry whether they are invoices, returns,
     * purchase documents, receipts, or payment acknowledgements.
     */
    private static final double TRANSACTION_PAGE_HEIGHT = 560;
    private static final double CONTENT_WIDTH = PAGE_WIDTH - 24;
    private static final double FIRST_PAGE_ROW_BUDGET = 520;
    private static final double CONTINUATION_ROW_BUDGET = 680;
    private static final String COLOR_TEXT = "#000000";
    private static final String COLOR_MUTED = "#000000";
    private static final String COLOR_BORDER = "#000000";
    private static final String COLOR_SOFT = "#f3f3f3";

    private TransactionPrintLayout() {
    }

    public static List<Node> buildPages(TransactionPrintDocument document, CompanySettings settings) {
        List<Node> pages = new ArrayList<>();
        if (document == null) {
            return pages;
        }

        List<Double> widths = normalizeWidths(document.columns(), CONTENT_WIDTH);
        List<PageSlice> slices = paginate(document, widths);
        if (slices.isEmpty()) {
            slices.add(new PageSlice(List.of(), 0, 0));
        }

        for (int i = 0; i < slices.size(); i++) {
            PageSlice slice = slices.get(i);
            boolean firstPage = i == 0;
            boolean lastPage = i == slices.size() - 1;
            pages.add(isAdvanceOrder(document)
                    ? buildAdvanceOrderPage(document, settings, widths, slice.rows(),
                    i + 1, slices.size(), slice.startRow(), slice.endRow(), firstPage, lastPage)
                    : isPurchaseOrder(document)
                    ? buildPurchaseOrderPage(document, settings, widths, slice.rows(),
                    i + 1, slices.size(), slice.startRow(), slice.endRow(), firstPage, lastPage)
                    : isInvoice(document)
                    ? buildInvoicePage(document, settings, widths, slice.rows(),
                    i + 1, slices.size(), slice.startRow(), slice.endRow(), firstPage, lastPage)
                    : isCreditNote(document)
                    ? buildCreditNotePage(document, settings, widths, slice.rows(),
                    i + 1, slices.size(), slice.startRow(), slice.endRow(), firstPage, lastPage)
                    : buildPage(document, settings, widths, slice.rows(), i + 1, slices.size(),
                    slice.startRow(), slice.endRow(), firstPage, lastPage));
        }
        return pages;
    }

    private static boolean isAdvanceOrder(TransactionPrintDocument document) {
        return document != null && "ADVANCE ORDER RECEIPT".equalsIgnoreCase(document.title());
    }

    private static boolean isPurchaseOrder(TransactionPrintDocument document) {
        return document != null && "PURCHASE ORDER RECEIPT".equalsIgnoreCase(document.title());
    }

    private static boolean isInvoice(TransactionPrintDocument document) {
        return document != null && "GST Invoice".equalsIgnoreCase(document.title());
    }

    private static boolean isCreditNote(TransactionPrintDocument document) {
        return document != null && "Credit Note".equalsIgnoreCase(document.title());
    }

    private static Node buildInvoicePage(TransactionPrintDocument document,
                                         CompanySettings settings,
                                         List<Double> widths,
                                         List<List<String>> rows,
                                         int pageNumber,
                                         int totalPages,
                                         int startRow,
                                         int endRow,
                                         boolean firstPage,
                                         boolean lastPage) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        // Pharmacy invoices use the upper half of an A4 sheet, matching the
        // compact reference format and leaving the lower half available.
        root.setMinHeight(TRANSACTION_PAGE_HEIGHT);
        root.setPrefHeight(TRANSACTION_PAGE_HEIGHT);

        Map<String, String> fields = new HashMap<>();
        document.infoFields().forEach(field -> fields.put(field.label(), field.value()));
        root.getChildren().add(createInvoiceHeader(settings, fields, document.signedQrCode(), invoiceTitle(fields)));
        root.getChildren().add(createInvoicePatientRow(fields));

        String caption = startRow > 0
                ? String.format("Items  |  Rows %d-%d of %d", startRow, endRow, document.rows().size())
                : "Items";
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                caption, createWrappedTable(document.columns(), rows, widths)));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        root.getChildren().add(spacer);

        if (lastPage) {
            root.getChildren().add(createInvoiceSummary(document, settings));
        } else {
            root.getChildren().add(PrintDesignSupport.createFooterPanel(
                    "Continuation", List.of("This document continues on the next page.",
                            "Page " + pageNumber + " of " + totalPages)));
        }
        root.getChildren().add(PrintDesignSupport.createBrandFooter());
        return root;
    }

    private static Node buildCreditNotePage(TransactionPrintDocument document,
                                            CompanySettings settings,
                                            List<Double> widths,
                                            List<List<String>> rows,
                                            int pageNumber,
                                            int totalPages,
                                            int startRow,
                                            int endRow,
                                            boolean firstPage,
                                            boolean lastPage) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        root.setMinHeight(TRANSACTION_PAGE_HEIGHT);
        root.setPrefHeight(TRANSACTION_PAGE_HEIGHT);

        Map<String, String> fields = new HashMap<>();
        document.infoFields().forEach(field -> fields.put(field.label(), field.value()));
        root.getChildren().add(createInvoiceHeader(settings, fields, document.signedQrCode(), "Credit Note"));

        HBox referenceRow = new HBox(12);
        referenceRow.setPadding(new Insets(4, 6, 4, 6));
        referenceRow.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");
        referenceRow.getChildren().addAll(
                invoiceMetaLine("REFERENCE INVOICE", fields.get("Reference Invoice")),
                invoiceMetaLine("CUSTOMER", fields.get("Customer")),
                invoiceMetaLine("CREDIT STATUS", fields.get("Credit Status")),
                invoiceMetaLine("REDEEMABLE", fields.get("Redeemable")));
        root.getChildren().add(referenceRow);

        String caption = startRow > 0
                ? String.format("Returned Items  |  Rows %d-%d of %d", startRow, endRow, document.rows().size())
                : "Returned Items";
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                caption, createWrappedTable(document.columns(), rows, widths)));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        root.getChildren().add(spacer);

        if (lastPage) {
            List<String> noteLines = new ArrayList<>();
            if (document.noteLines() != null && !document.noteLines().isEmpty()) {
                noteLines.addAll(document.noteLines());
            } else if (document.noticeBody() != null && !document.noticeBody().isBlank()) {
                noteLines.add(document.noticeBody());
            }
            VBox notes = PrintDesignSupport.createFooterPanel(document.notesTitle() != null ? document.notesTitle() : "Return Notes", noteLines);
            VBox taxBox = PrintDesignSupport.createFooterPanel("Tax Summary", document.totals().stream()
                    .map(line -> line.label() + "    " + PrintDesignSupport.formatCurrency(line.amount()))
                    .toList());
            VBox credited = PrintDesignSupport.createTotalsCard(List.of(), "Total Credited",
                    document.emphasisValue(), document.accentColor());
            notes.setPrefWidth(270);
            taxBox.setPrefWidth(260);
            credited.setPrefWidth(240);
            HBox summary = new HBox(0, notes, taxBox, credited);
            root.getChildren().add(summary);
        } else {
            root.getChildren().add(PrintDesignSupport.createFooterPanel(
                    "Continuation", List.of("This document continues on the next page.",
                            "Page " + pageNumber + " of " + totalPages)));
        }
        root.getChildren().add(PrintDesignSupport.createBrandFooter());
        return root;
    }

    private static Node createInvoiceHeader(CompanySettings settings,
                                             Map<String, String> fields,
                                             String signedQrCode,
                                             String documentTitle) {
        HBox header = new HBox(12);
        header.setPadding(new Insets(4, 6, 6, 6));
        header.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");

        VBox brand = new VBox(2);
        HBox.setHgrow(brand, Priority.ALWAYS);
        Label name = invoiceText(PrintDesignSupport.safe(settings != null ? settings.getPharmacyName() : null, "Pharmacy"), 19, true);
        Label address = invoiceText(PrintDesignSupport.safe(settings != null ? settings.getFullAddress() : null, ""), 8.5, false);
        Label phone = invoiceText("Phone: " + PrintDesignSupport.safe(settings != null ? settings.getPhone() : null, "-"), 8.5, false);
        brand.getChildren().addAll(name, address, phone);

        // ── Compliance IDs — rendered centrally from CompanySettings for every receipt type ──
        if (settings != null) {
            String dl1 = settings.getEffectiveDl();
            String dl2 = settings.getEffectiveDl2();
            String gstin = settings.getEffectiveGstin();
            // Also check the fields map in case a specific layout passed it (e.g. SaleInvoicePrintLayout)
            if (gstin == null || gstin.isBlank()) gstin = fields.get("GSTIN");
            String fssai = settings.getEffectiveFssai();
            String cin   = settings.getEffectiveCin();
            String pan   = settings.getEffectivePan();

            if (hasValue(dl1))    brand.getChildren().add(invoiceText("DL No.: " + dl1, 7.5, false));
            if (hasValue(dl2))    brand.getChildren().add(invoiceText("DL No.2: " + dl2, 7.5, false));
            if (hasValue(gstin))  brand.getChildren().add(invoiceText("GSTIN: " + gstin, 7.5, false));
            if (hasValue(fssai))  brand.getChildren().add(invoiceText("FSSAI: " + fssai, 7.5, false));
            if (hasValue(cin))    brand.getChildren().add(invoiceText("CIN: " + cin, 7.5, false));
            if (hasValue(pan))    brand.getChildren().add(invoiceText("PAN: " + pan, 7.5, false));
        } else if (hasValue(fields.get("GSTIN"))) {
            brand.getChildren().add(invoiceText("GSTIN: " + fields.get("GSTIN"), 7.5, false));
        }


        VBox meta = new VBox(2);
        meta.setAlignment(Pos.TOP_RIGHT);
        Label title = invoiceText(documentTitle, 20, true);
        title.setAlignment(Pos.TOP_RIGHT);
        title.setMaxWidth(Double.MAX_VALUE);
        meta.getChildren().add(title);
        boolean creditNote = "Credit Note".equals(documentTitle);
        boolean advanceOrder = "Advance Order Receipt".equals(documentTitle);
        meta.getChildren().add(invoiceMetaLine(creditNote ? "Credit Note No" : advanceOrder ? "Order No" : "Bill No",
                creditNote ? fields.get("Credit Note No") : fields.get("Invoice No")));
        meta.getChildren().add(invoiceMetaLine(creditNote ? "Reference" : advanceOrder ? "Payment" : "Payment",
                creditNote ? fields.get("Reference Invoice") : fields.get("Payment")));
        meta.getChildren().add(invoiceMetaLine("Date", fields.get("Issued On")));
        meta.getChildren().add(invoiceMetaLine("Cashier", fields.get("Cashier")));

        if (signedQrCode != null && !signedQrCode.isBlank()) {
            ImageView qr = new ImageView(com.saitech.pos.util.GstEInvoiceUtil.generateQrCodeFx(signedQrCode, 58, 58));
            meta.getChildren().add(qr);
        }
        header.getChildren().addAll(brand, meta);
        return header;
    }

    private static Node createInvoicePatientRow(Map<String, String> fields) {
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        HBox row = new HBox(12);
        row.setPadding(new Insets(4, 6, 4, 6));
        row.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");
        row.getChildren().add(invoiceMetaLine(isPharmacy ? "PATIENT NAME" : "CUSTOMER", fields.get("Customer")));
        if (hasValue(fields.get("Mobile"))) {
            row.getChildren().add(invoiceMetaLine("MOBILE", fields.get("Mobile")));
        }
        if (isPharmacy && hasValue(fields.get("Doctor"))) {
            row.getChildren().add(invoiceMetaLine("REF. BY", fields.get("Doctor")));
        }
        if (hasValue(fields.get("POS"))) {
            row.getChildren().add(invoiceMetaLine("POS", fields.get("POS")));
        }
        if (hasValue(fields.get("Customer GSTIN"))) {
            row.getChildren().add(invoiceMetaLine("GSTIN", fields.get("Customer GSTIN")));
        }
        return row;
    }

    private static String invoiceTitle(Map<String, String> fields) {
        return hasValue(fields.get("GSTIN")) || hasValue(fields.get("Customer GSTIN"))
                ? "GST Invoice" : "Invoice";
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank() && !"-".equals(value.trim());
    }

    private static Node createInvoiceSummary(TransactionPrintDocument document, CompanySettings settings) {
        HBox summary = new HBox(0);
        List<String> terms = document.noteLines().stream()
                .filter(line -> line.startsWith("Terms:") || line.startsWith("Return Policy:"))
                .map(line -> line.substring(line.indexOf(':') + 1).trim())
                .toList();
        VBox termsBox = PrintDesignSupport.createFooterPanel("Terms & Conditions", terms);
        VBox taxBox = PrintDesignSupport.createFooterPanel("Tax Summary", document.totals().stream()
                .filter(line -> !"Total Discount".equalsIgnoreCase(line.label()))
                .map(line -> line.label() + "    " + PrintDesignSupport.formatCurrency(line.amount()))
                .toList());
        VBox payable = PrintDesignSupport.createTotalsCard(List.of(), "Net Payable", document.emphasisValue(), document.accentColor());
        termsBox.setPrefWidth(270);
        taxBox.setPrefWidth(260);
        payable.setPrefWidth(240);
        summary.getChildren().addAll(termsBox, taxBox, payable);
        return summary;
    }

    private static Label invoiceText(String value, double size, boolean bold) {
        Label label = new Label(value == null ? "-" : value);
        label.setFont(Font.font("Arial", FontWeight.BOLD, size));
        label.setTextFill(Color.web(COLOR_TEXT));
        label.setWrapText(true);
        return label;
    }

    private static Label invoiceMetaLine(String label, String value) {
        Label field = invoiceText(label + ": " + PrintDesignSupport.safe(value, "-"), 8.3, false);
        field.setAlignment(Pos.CENTER_LEFT);
        return field;
    }

    private static Node buildAdvanceOrderPage(TransactionPrintDocument document,
                                              CompanySettings settings,
                                              List<Double> widths,
                                              List<List<String>> rows,
                                              int pageNumber,
                                              int totalPages,
                                              int startRow,
                                              int endRow,
                                              boolean firstPage,
                                              boolean lastPage) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        root.setMinHeight(TRANSACTION_PAGE_HEIGHT);
        root.setPrefHeight(TRANSACTION_PAGE_HEIGHT);

        Map<String, String> fields = new HashMap<>();
        document.infoFields().forEach(field -> fields.put(field.label(), field.value()));
        root.getChildren().add(createInvoiceHeader(settings, fields, document.signedQrCode(), "Advance Order Receipt"));
        root.getChildren().add(createAdvanceOrderRow(fields));

        String tableTitle = document.tableTitle() != null && !document.tableTitle().isBlank()
                ? document.tableTitle()
                : (com.saitech.pos.util.FeatureFlags.isPharmacy() ? "Ordered Medicines" : "Ordered Items");
        String caption = startRow > 0
                ? String.format("%s  |  Rows %d-%d of %d", tableTitle, startRow, endRow, document.rows().size())
                : tableTitle;
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                caption, createWrappedTable(document.columns(), rows, widths)));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        root.getChildren().add(spacer);

        if (lastPage) {
            HBox footer = new HBox(0);
            VBox terms = PrintDesignSupport.createFooterPanel("Order Terms", document.noteLines());
            VBox payment = PrintDesignSupport.createFooterPanel("Payment Summary", List.of(
                    "Estimated Order Total    " + PrintDesignSupport.formatCurrency(document.totals().get(0).amount()),
                    "Advance Amount Paid      " + PrintDesignSupport.formatCurrency(document.totals().get(1).amount())));
            VBox balance = PrintDesignSupport.createTotalsCard(List.of(), document.emphasisLabel(),
                    document.emphasisValue(), document.accentColor());
            terms.setPrefWidth(300);
            payment.setPrefWidth(250);
            balance.setPrefWidth(210);
            footer.getChildren().addAll(terms, payment, balance);
            root.getChildren().add(footer);
        } else {
            root.getChildren().add(PrintDesignSupport.createFooterPanel(
                    "Continuation", List.of("This document continues on the next page.",
                            "Page " + pageNumber + " of " + totalPages)));
        }
        root.getChildren().add(PrintDesignSupport.createBrandFooter());
        return root;
    }

    private static Node buildPurchaseOrderPage(TransactionPrintDocument document,
                                               CompanySettings settings,
                                               List<Double> widths,
                                               List<List<String>> rows,
                                               int pageNumber,
                                               int totalPages,
                                               int startRow,
                                               int endRow,
                                               boolean firstPage,
                                               boolean lastPage) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        root.setMinHeight(TRANSACTION_PAGE_HEIGHT);
        root.setPrefHeight(TRANSACTION_PAGE_HEIGHT);

        Map<String, String> fields = new HashMap<>();
        document.infoFields().forEach(field -> fields.put(field.label(), field.value()));
        root.getChildren().add(createInvoiceHeader(settings, fields, document.signedQrCode(), "Purchase Order Receipt"));

        HBox vendorRow = new HBox(12);
        vendorRow.setPadding(new Insets(4, 6, 4, 6));
        vendorRow.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");
        vendorRow.getChildren().addAll(
                invoiceMetaLine("VENDOR", fields.get("Vendor")),
                invoiceMetaLine("MOBILE", fields.get("Mobile")),
                invoiceMetaLine("PAYMENT", fields.get("Payment")),
                invoiceMetaLine("POS", fields.get("POS")));
        root.getChildren().add(vendorRow);

        String caption = startRow > 0
                ? String.format("Ordered Items  |  Rows %d-%d of %d", startRow, endRow, document.rows().size())
                : "Ordered Items";
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                caption, createWrappedTable(document.columns(), rows, widths)));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        root.getChildren().add(spacer);

        if (lastPage) {
            HBox footer = new HBox(0);
            VBox note = PrintDesignSupport.createFooterPanel(document.noticeTitle(), List.of(document.noticeBody()));
            VBox terms = PrintDesignSupport.createFooterPanel(document.notesTitle(), document.noteLines());
            VBox total = PrintDesignSupport.createTotalsCard(List.of(), document.emphasisLabel(),
                    document.emphasisValue(), document.accentColor());
            note.setPrefWidth(270);
            terms.setPrefWidth(270);
            total.setPrefWidth(230);
            footer.getChildren().addAll(note, terms, total);
            root.getChildren().add(footer);
        } else {
            root.getChildren().add(PrintDesignSupport.createFooterPanel(
                    "Continuation", List.of("This document continues on the next page.",
                            "Page " + pageNumber + " of " + totalPages)));
        }
        root.getChildren().add(PrintDesignSupport.createBrandFooter());
        return root;
    }

    private static Node createAdvanceOrderRow(Map<String, String> fields) {
        HBox row = new HBox(12);
        row.setPadding(new Insets(4, 6, 4, 6));
        row.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");
        row.getChildren().addAll(
                invoiceMetaLine("CUSTOMER", fields.get("Customer")),
                invoiceMetaLine("MOBILE", fields.get("Mobile")));
        if (com.saitech.pos.util.FeatureFlags.isPharmacy() && hasValue(fields.get("Doctor"))) {
            row.getChildren().add(invoiceMetaLine("REF. BY", fields.get("Doctor")));
        }
        row.getChildren().add(invoiceMetaLine("STATUS", fields.get("Status")));
        return row;
    }

    public static VBox buildPreview(TransactionPrintDocument document, CompanySettings settings) {
        List<Node> pages = buildPages(document, settings);
        VBox stack = new VBox(18);
        stack.setStyle("-fx-background-color: #efefef; -fx-padding: 18;");
        for (Node page : pages) {
            // The transaction node intentionally contains only the upper half
            // of the document. The preview must still show the complete A4
            // sheet, including the blank lower half used by the printer.
            StackPane pageFrame = new StackPane();
            pageFrame.setAlignment(Pos.TOP_CENTER);
            pageFrame.setMinSize(PAGE_WIDTH, A4_PAGE_HEIGHT);
            pageFrame.setPrefSize(PAGE_WIDTH, A4_PAGE_HEIGHT);
            pageFrame.setMaxSize(PAGE_WIDTH, A4_PAGE_HEIGHT);
            pageFrame.setStyle("-fx-background-color: white; -fx-border-color: #777; -fx-border-width: 1;");
            if (page instanceof Region region) {
                // Prevent StackPane from stretching the compact transaction
                // node to the full A4 frame. Its flexible spacer must resolve
                // within the upper half, otherwise totals move to the bottom.
                region.setMaxHeight(TRANSACTION_PAGE_HEIGHT);
            }
            pageFrame.getChildren().add(page);
            StackPane.setAlignment(page, Pos.TOP_CENTER);
            stack.getChildren().add(pageFrame);
        }
        return stack;
    }

    private static Node buildPage(TransactionPrintDocument document,
                                  CompanySettings settings,
                                  List<Double> widths,
                                  List<List<String>> rows,
                                  int pageNumber,
                                  int totalPages,
                                  int startRow,
                                  int endRow,
                                  boolean firstPage,
                                  boolean lastPage) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        // Keep every non-thermal transaction document on the same upper-half
        // A4 canvas as invoices and credit notes. Reports use a separate
        // renderer and intentionally remain full-page documents.
        root.setMinHeight(TRANSACTION_PAGE_HEIGHT);
        root.setPrefHeight(TRANSACTION_PAGE_HEIGHT);
        root.getChildren().add(PrintDesignSupport.createHeader(settings, document.title(), document.accentColor()));

        List<PrintDesignSupport.InfoRow> infoRows = firstPage
                ? toInfoRows(document.infoFields())
                : continuationInfoRows(document.infoFields(), pageNumber, totalPages);
        if (!infoRows.isEmpty()) {
            root.getChildren().add(PrintDesignSupport.createInfoGrid(infoRows));
        }

        if (document.hasTable()) {
            String caption = document.tableTitle();
            if (startRow > 0 && endRow >= startRow) {
                caption = String.format("%s  |  Rows %d-%d of %d",
                        caption,
                        startRow,
                        endRow,
                        document.rows().size());
            }
            root.getChildren().add(PrintDesignSupport.createItemsSection(
                    caption,
                    createWrappedTable(document.columns(), rows, widths)));
        }

        if (lastPage) {
            if (!document.totals().isEmpty() || document.emphasisValue() != null) {
                root.getChildren().add(PrintDesignSupport.createTotalsCard(
                        document.totals().stream()
                                .map(line -> new PrintDesignSupport.TotalLine(line.label(), line.amount()))
                                .toList(),
                        document.emphasisLabel(),
                        document.emphasisValue(),
                        document.accentColor()));
            }

            VBox left = new VBox(16);
            if (document.hasNotice()) {
                left.getChildren().add(PrintDesignSupport.createWarningPanel(
                        document.noticeTitle(),
                        document.noticeBody(),
                        document.accentColor()));
            }
            if (document.hasNotes()) {
                left.getChildren().add(PrintDesignSupport.createFooterPanel(document.notesTitle(), document.noteLines()));
            }
            Node right = PrintDesignSupport.createSignaturePanel(
                    "Document Control",
                    "Authorised Signatory",
                    settings != null ? settings.getPharmacyName() : "Authorised Signatory");

            if (document.signedQrCode() != null && !document.signedQrCode().isBlank()) {
                javafx.scene.image.ImageView qrView = new javafx.scene.image.ImageView(
                        com.saitech.pos.util.GstEInvoiceUtil.generateQrCodeFx(document.signedQrCode(), 72, 72));
                VBox qrBox = new VBox(4, qrView, new Label("E-Invoice QR"));
                qrBox.setAlignment(Pos.CENTER);
                ((Label)qrBox.getChildren().get(1)).setFont(Font.font("Arial", FontWeight.BOLD, 7));
                HBox footerWithQr = new HBox(15, left.getChildren().isEmpty() ? new Region() : left, qrBox, right);
                HBox.setHgrow(left, Priority.ALWAYS);
                root.getChildren().add(footerWithQr);
            } else if (!left.getChildren().isEmpty() || right != null) {
                root.getChildren().add(PrintDesignSupport.createFooterColumns(
                        left.getChildren().isEmpty() ? null : left,
                        right));
            }
        } else {
            root.getChildren().add(PrintDesignSupport.createFooterPanel(
                    "Continuation",
                    List.of(
                            "This document continues on the next page.",
                            "Page " + pageNumber + " of " + totalPages)));
        }
        root.getChildren().add(PrintDesignSupport.createBrandFooter());
        return root;
    }

    private static VBox createWrappedTable(List<TransactionPrintDocument.Column> columns,
                                           List<List<String>> rows,
                                           List<Double> widths) {
        VBox table = new VBox();
        table.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";");
        table.getChildren().add(createTableRow(columns, widths, columns.stream().map(TransactionPrintDocument.Column::title).toList(), true, -1));

        if (rows.isEmpty()) {
            table.getChildren().add(createEmptyRow(widths));
            return table;
        }

        for (int i = 0; i < rows.size(); i++) {
            table.getChildren().add(createTableRow(columns, widths, rows.get(i), false, i));
        }
        return table;
    }

    private static Node createEmptyRow(List<Double> widths) {
        HBox row = new HBox();
        row.setStyle("-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");
        Label label = new Label("No line items available.");
        label.setFont(Font.font("Arial", FontWeight.BOLD, 8.6));
        label.setTextFill(Color.web(COLOR_MUTED));
        label.setWrapText(true);
        label.setPadding(new Insets(6, 6, 6, 6));
        label.setPrefWidth(sum(widths));
        label.setMinWidth(sum(widths));
        row.getChildren().add(label);
        return row;
    }

    private static Node createTableRow(List<TransactionPrintDocument.Column> columns,
                                       List<Double> widths,
                                       List<String> values,
                                       boolean header,
                                       int rowIndex) {
        HBox row = new HBox();
        row.setAlignment(Pos.TOP_LEFT);
        row.setStyle(header
                ? "-fx-background-color: " + COLOR_SOFT + ";"
                : "-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");

        for (int i = 0; i < columns.size(); i++) {
            TransactionPrintDocument.Column column = columns.get(i);
            double width = widths.get(i);
            String text = i < values.size() ? values.get(i) : "";
            if (header) {
                text = text == null ? "" : text.toUpperCase();
            }

            Label label = new Label(text == null || text.isBlank() ? "-" : text);
            label.setWrapText(true);
            label.setFont(Font.font("Arial", FontWeight.BOLD, header ? 8.6 : 8.5));
            label.setTextFill(Color.web(COLOR_TEXT));
            label.setPadding(new Insets(header ? 5 : 4, 5, header ? 5 : 4, 5));
            label.setMaxWidth(width - 2);
            label.setMinWidth(width - 2);
            label.setPrefWidth(width - 2);

            StackPane cell = new StackPane(label);
            cell.setAlignment(column.numeric() ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
            cell.setPrefWidth(width);
            cell.setMinWidth(width);
            cell.setMaxWidth(width);
            String borderStyle = i < columns.size() - 1
                    ? "-fx-border-color: transparent " + COLOR_BORDER + " transparent transparent;"
                    : "";
            cell.setStyle(borderStyle);
            row.getChildren().add(cell);
        }
        return row;
    }

    private static List<PageSlice> paginate(TransactionPrintDocument document, List<Double> widths) {
        if (!document.hasTable()) {
            return new ArrayList<>(List.of(new PageSlice(List.of(), 0, 0)));
        }

        List<PageSlice> pages = new ArrayList<>();
        List<List<String>> currentRows = new ArrayList<>();
        double usedHeight = 0d;
        double firstPageBudget = (isInvoice(document) || isCreditNote(document)) ? 250d : Math.max(300d,
                FIRST_PAGE_ROW_BUDGET - Math.max(0, document.infoFields().size() - 8) * 18d);
        double currentBudget = firstPageBudget;
        int startRow = 1;

        for (List<String> row : document.rows()) {
            double rowHeight = estimateRowHeight(row, widths);
            if (!currentRows.isEmpty() && usedHeight + rowHeight > currentBudget) {
                pages.add(new PageSlice(List.copyOf(currentRows), startRow, startRow + currentRows.size() - 1));
                startRow += currentRows.size();
                currentRows = new ArrayList<>();
                usedHeight = 0d;
                currentBudget = (isInvoice(document) || isCreditNote(document)) ? 350d : CONTINUATION_ROW_BUDGET;
            }
            currentRows.add(row);
            usedHeight += rowHeight;
        }

        if (!currentRows.isEmpty()) {
            pages.add(new PageSlice(List.copyOf(currentRows), startRow, startRow + currentRows.size() - 1));
        }
        return pages;
    }

    private static double estimateRowHeight(List<String> row, List<Double> widths) {
        int maxLines = 1;
        for (int i = 0; i < widths.size(); i++) {
            String text = i < row.size() ? row.get(i) : "";
            int lines = estimateWrappedLines(text, widths.get(i) - 20);
            maxLines = Math.max(maxLines, lines);
        }
        return Math.max(26d, 8d + (maxLines * 10d));
    }

    private static int estimateWrappedLines(String text, double usableWidth) {
        if (text == null || text.isBlank()) {
            return 1;
        }

        int capacity = Math.max(8, (int) Math.floor(usableWidth / 6.2d));
        int lines = 0;
        for (String paragraph : text.split("\n")) {
            if (paragraph.isBlank()) {
                lines++;
                continue;
            }

            int currentLength = 0;
            for (String word : paragraph.trim().split("\\s+")) {
                if (currentLength == 0) {
                    currentLength = word.length();
                    lines++;
                    continue;
                }
                if (currentLength + 1 + word.length() <= capacity) {
                    currentLength += 1 + word.length();
                } else {
                    currentLength = word.length();
                    lines++;
                }
            }
        }
        return Math.max(1, lines);
    }

    private static List<Double> normalizeWidths(List<TransactionPrintDocument.Column> columns, double availableWidth) {
        List<Double> widths = new ArrayList<>();
        if (columns == null || columns.isEmpty()) {
            return widths;
        }

        double totalWeight = columns.stream().mapToDouble(TransactionPrintDocument.Column::widthWeight).sum();
        for (TransactionPrintDocument.Column column : columns) {
            widths.add((column.widthWeight() / totalWeight) * availableWidth);
        }
        return widths;
    }

    private static List<PrintDesignSupport.InfoRow> toInfoRows(List<TransactionPrintDocument.InfoField> fields) {
        return fields.stream()
                .map(field -> new PrintDesignSupport.InfoRow(field.label(), field.value()))
                .toList();
    }

    private static List<PrintDesignSupport.InfoRow> continuationInfoRows(List<TransactionPrintDocument.InfoField> fields,
                                                                         int pageNumber,
                                                                         int totalPages) {
        List<PrintDesignSupport.InfoRow> rows = new ArrayList<>();
        int limit = Math.min(fields.size(), 4);
        for (int i = 0; i < limit; i++) {
            TransactionPrintDocument.InfoField field = fields.get(i);
            rows.add(new PrintDesignSupport.InfoRow(field.label(), field.value()));
        }
        rows.add(new PrintDesignSupport.InfoRow("Page", pageNumber + " / " + totalPages));
        rows.add(new PrintDesignSupport.InfoRow("Status", "Continuation page"));
        return rows;
    }

    private static double sum(List<Double> values) {
        double total = 0d;
        for (Double value : values) {
            total += value;
        }
        return total;
    }

    private record PageSlice(List<List<String>> rows, int startRow, int endRow) {
    }
}
