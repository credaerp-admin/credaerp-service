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
import java.util.List;

final class GstInvoiceFxRenderer {
    private static final double A4_PAGE_WIDTH = 794d;
    private static final double A4_INNER_WIDTH = 768d;
    private static final double THERMAL_PAGE_WIDTH = 308d;
    private static final double THERMAL_INNER_WIDTH = 284d;
    private static final double FIRST_PAGE_ITEM_BUDGET = 520d;
    private static final double CONTINUATION_ITEM_BUDGET = 700d;

    private static final String FONT_BODY = "Arial";
    private static final String FONT_HEAD = "Arial";
    private static final String COLOR_TEXT = "#000000";
    private static final String COLOR_MUTED = "#000000";
    private static final String COLOR_BORDER = "#000000";
    private static final String COLOR_SURFACE = "#eef2f5";

    private GstInvoiceFxRenderer() {
    }

    static Node buildPreview(GstInvoiceDocument document, CompanySettings settings) {
        List<Node> pages = buildPages(document, settings);
        VBox stack = new VBox(22);
        stack.setStyle("-fx-background-color: " + COLOR_SURFACE + "; -fx-padding: 24;");
        for (Node page : pages) {
            stack.getChildren().add(new StackPane(page));
        }
        return stack;
    }

    static List<Node> buildPages(GstInvoiceDocument document, CompanySettings settings) {
        GstInvoiceDocument safeDocument = document != null ? document : GstInvoiceDocumentFactory.from(null, settings);

        // Thermal: keep JavaFX native layout
        if (isThermal(settings)) {
            return List.of(buildThermalPage(safeDocument));
        }

        // A4: use the invoice HTML template so the preview and PDF share one layout.
        // The WebView wrapper exposes a load latch for the PDF snapshot pipeline.
        return List.of(buildHtmlPage(safeDocument, settings));
    }

    /**
     * Renders the invoice as a JavaFX WebView containing the styled HTML template.
     * This is used for A4 print, preview, and PDF export.
     */
    private static Node buildHtmlPage(GstInvoiceDocument document, CompanySettings settings) {
        String html = GstInvoiceHtmlRenderer.render(document, settings);

        javafx.scene.web.WebView webView = new javafx.scene.web.WebView();
        webView.setPrefWidth(A4_PAGE_WIDTH);
        webView.setPrefHeight(1123); // A4 height at 96dpi
        webView.setMaxWidth(A4_PAGE_WIDTH);
        webView.setMaxHeight(Double.MAX_VALUE);
        webView.getEngine().setJavaScriptEnabled(true);

        // Create wrapper first so it can be referenced inside the load listener
        final double[] computedHeight = {1123};
        javafx.scene.layout.StackPane wrapper = new javafx.scene.layout.StackPane(webView);
        wrapper.setPrefWidth(A4_PAGE_WIDTH);
        wrapper.setPrefHeight(1123);
        wrapper.setStyle("-fx-background-color: white;");

        // Pass a latch to the background thread to await loading before snapshotting
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        wrapper.setUserData(latch);

        // Fit content height after page fully loads
        webView.getEngine().getLoadWorker().stateProperty().addListener((obs, old, state) -> {
            if (state == javafx.concurrent.Worker.State.SUCCEEDED) {
                try {
                    Object heightObj = webView.getEngine().executeScript(
                            "Math.max(document.body.scrollHeight, document.documentElement.scrollHeight)");
                    if (heightObj instanceof Number num) {
                        double h = num.doubleValue() + 32;
                        computedHeight[0] = h;
                        webView.setPrefHeight(h);
                        webView.setMaxHeight(h);
                        wrapper.setPrefHeight(h);
                        wrapper.setMaxHeight(h);
                    }
                } catch (Exception ignored) {}
                latch.countDown();
            } else if (state == javafx.concurrent.Worker.State.FAILED || state == javafx.concurrent.Worker.State.CANCELLED) {
                latch.countDown();
            }
        });

        webView.getEngine().loadContent(html, "text/html");
        return wrapper;
    }



    private static boolean isThermal(CompanySettings settings) {
        String paperSize = settings != null ? settings.getPaperSize() : null;
        return paperSize != null && paperSize.toLowerCase().startsWith("thermal");
    }

    private static Node buildA4Page(GstInvoiceDocument document,
                                    ItemSlice slice,
                                    int pageNumber,
                                    int totalPages,
                                    boolean firstPage,
                                    boolean lastPage) {
        VBox root = createRoot(A4_PAGE_WIDTH, 12);
        root.getChildren().add(createTitleBar(document.title()));
        root.getChildren().add(createHeaderRow(document, pageNumber, totalPages));
        root.getChildren().add(createPartyRow(document, firstPage));
        if (document.eInvoice().isPresent()) {
            root.getChildren().add(createEInvoiceRow(document));
        }
        root.getChildren().add(createA4Table(document, slice.items()));

        if (lastPage) {
            root.getChildren().add(createBottomSummary(document));
            root.getChildren().add(createSignatureRow(document.footer().signatureLabel(), document.footer().signatureValue()));
        } else {
            root.getChildren().add(createContinuationRow(pageNumber, totalPages, slice));
        }
        return root;
    }

    private static Node buildThermalPage(GstInvoiceDocument document) {
        VBox root = createRoot(THERMAL_PAGE_WIDTH, 8);
        root.getChildren().add(createThermalTitle(document.title()));
        root.getChildren().add(createThermalSupplier(document.header()));
        root.getChildren().add(createThermalParty(document));
        root.getChildren().add(createThermalItems(document.items()));
        root.getChildren().add(createThermalSummary(document.summary()));
        root.getChildren().add(createThermalFooter(document));
        return root;
    }

    private static VBox createRoot(double width, double padding) {
        VBox root = new VBox(0);
        root.setPrefWidth(width);
        root.setMinWidth(width);
        root.setMaxWidth(width);
        root.setPadding(new Insets(padding));
        root.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1;" +
                "-fx-font-family: '" + FONT_BODY + "';");
        return root;
    }

    private static Node createTitleBar(String title) {
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER);
        row.setPadding(new Insets(4, 6, 4, 6));
        row.setStyle(separatorTop(false));
        row.getChildren().add(text(GstInvoiceSupport.safe(title, "GST INVOICE"), FONT_HEAD, 11, true, Pos.CENTER, COLOR_TEXT));
        return row;
    }

    private static Node createHeaderRow(GstInvoiceDocument document, int pageNumber, int totalPages) {
        HBox row = new HBox();
        row.setStyle(separatorTop(true));

        VBox supplier = new VBox(2);
        supplier.setPadding(new Insets(6, 8, 6, 8));
        HBox.setHgrow(supplier, Priority.ALWAYS);
        supplier.getChildren().add(text(document.header().pharmacyName().toUpperCase(), FONT_HEAD, 14, true, Pos.CENTER_LEFT, COLOR_TEXT));
        supplier.getChildren().add(small(document.header().address()));
        supplier.getChildren().add(small("Phone : " + document.header().phone()));
        if (!"-".equals(document.header().email())) {
            supplier.getChildren().add(small("Email : " + document.header().email()));
        }
        String gstin = document.header().gstin();
        if (!"-".equals(gstin)) {
            if (gstin.toUpperCase().startsWith("GST")) {
                supplier.getChildren().add(small(gstin));
            } else {
                supplier.getChildren().add(small("GSTIN : " + gstin));
            }
        }
        if (!document.header().drugLicenses().isEmpty()) {
            String dl = String.join(" / ", document.header().drugLicenses());
            if (dl.toUpperCase().startsWith("DL")) {
                supplier.getChildren().add(small(dl));
            } else {
                supplier.getChildren().add(small("DL No. : " + dl));
            }
        }

        VBox meta = keyValuePanel(
                248,
                List.of(
                        rowPair("INVOICE NO", document.metadata().invoiceNumber()),
                        rowPair("DATE & TIME", document.metadata().issuedAt()),
                        rowPair("DOC TYPE", document.metadata().documentType()),
                        rowPair("REVERSE CHG", document.metadata().reverseCharge()),
                        rowPair("USER", document.metadata().cashierName()),
                        rowPair("REFERENCE", document.metadata().referenceId()),
                        rowPair("PAGE", pageNumber + " / " + totalPages)));

        row.getChildren().addAll(supplier, meta);
        return row;
    }

    private static Node createPartyRow(GstInvoiceDocument document, boolean firstPage) {
        HBox row = new HBox();
        row.setStyle(separatorTop(true));

        VBox customer = new VBox(2);
        customer.setPadding(new Insets(6, 8, 6, 8));
        HBox.setHgrow(customer, Priority.ALWAYS);
        customer.getChildren().add(small("Customer : " + document.customer().name()));
        customer.getChildren().add(small("Address  : " + document.customer().address()));
        customer.getChildren().add(small("Mobile   : " + document.customer().mobile()));

        List<RowPair> metaPairs = new java.util.ArrayList<>();
        if (!"-".equals(document.customer().gstin()) && !document.customer().gstin().isBlank()) {
            metaPairs.add(rowPair("CUSTOMER GST", document.customer().gstin()));
        }
        if (com.saitech.pos.util.FeatureFlags.isDoctorEnabled()) {
            metaPairs.add(rowPair("DOCTOR", document.customer().doctorName()));
        }
        metaPairs.add(rowPair("POS", document.customer().placeOfSupply()));
        metaPairs.add(rowPair("BILL TYPE", firstPage ? "GST INVOICE" : "CONTINUATION"));

        VBox secondary = keyValuePanel(248, metaPairs);

        row.getChildren().addAll(customer, secondary);
        return row;
    }

    private static Node createA4Table(GstInvoiceDocument document, List<GstInvoiceDocument.ItemLine> items) {
        VBox table = new VBox(0);
        table.setStyle(separatorTop(true));

        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        List<ColumnSpec> columns;
        if (isPharmacy) {
            columns = List.of(
                    new ColumnSpec("SR", 26, false),
                    new ColumnSpec("DESCRIPTION", 212, false),
                    new ColumnSpec("HSN", 50, false),
                    new ColumnSpec("MFG", 78, false),
                    new ColumnSpec("QTY", 40, true),
                    new ColumnSpec("PACK SIZE", 56, false),
                    new ColumnSpec("BATCH", 56, false),
                    new ColumnSpec("EXPDT", 50, false),
                    new ColumnSpec("MRP", 58, true),
                    new ColumnSpec("DISC%", 50, true),
                    new ColumnSpec("CGST%", 52, true),
                    new ColumnSpec("SGST%", 52, true),
                    new ColumnSpec("IGST%", 52, true),
                    new ColumnSpec("AMOUNT", 76, true));
        } else {
            columns = List.of(
                    new ColumnSpec("SR", 30, false),
                    new ColumnSpec("DESCRIPTION", 350, false),
                    new ColumnSpec("HSN", 60, false),
                    new ColumnSpec("QTY", 50, true),
                    new ColumnSpec("PACK SIZE", 56, false),
                    new ColumnSpec("MRP", 70, true),
                    new ColumnSpec("DISC%", 50, true),
                    new ColumnSpec("CGST%", 55, true),
                    new ColumnSpec("SGST%", 55, true),
                    new ColumnSpec("IGST%", 55, true),
                    new ColumnSpec("AMOUNT", 90, true));
        }
        List<Double> widths = normalize(columns, A4_INNER_WIDTH);

        table.getChildren().add(tableRow(columns, widths, columns.stream().map(ColumnSpec::title).toList(), true));
        if (items == null || items.isEmpty()) {
            table.getChildren().add(emptyRow(widths, "No billed items available."));
            return table;
        }

        for (GstInvoiceDocument.ItemLine item : items) {
            List<String> values = new java.util.ArrayList<>();
            values.add(String.valueOf(item.serialNo()));
            values.add(item.itemName());
            values.add(item.hsnCode());
            if (isPharmacy) {
                values.add(item.manufacturerName());
            }
            values.add(item.quantityText());
            values.add(shortUnit(item.unitText()));
            if (isPharmacy) {
                values.add(item.batchNumber());
                values.add(item.expiryDate());
            }
            values.add(GstInvoiceSupport.currency(item.mrp()));
            values.add(percentText(item.discountDisplay()));
            values.add(percentText(item.cgstRate()));
            values.add(percentText(item.sgstRate()));
            values.add(percentText(item.igstRate()));
            values.add(GstInvoiceSupport.currency(item.finalAmount()));

            table.getChildren().add(tableRow(columns, widths, values, false));
        }

        return table;
    }

    private static Node createEInvoiceRow(GstInvoiceDocument document) {
        HBox row = new HBox(12);
        row.setPadding(new Insets(4, 8, 4, 8));
        row.setStyle(separatorTop(true));
        row.setAlignment(Pos.CENTER_LEFT);

        VBox left = new VBox(1);
        HBox.setHgrow(left, Priority.ALWAYS);
        
        Label irnLabel = text("IRN: " + document.eInvoice().irn(), FONT_BODY, 7.5, false, Pos.CENTER_LEFT, COLOR_TEXT);
        irnLabel.setWrapText(true);
        left.getChildren().add(irnLabel);
        
        if (document.eInvoice().ackNo() != null && !"-".equals(document.eInvoice().ackNo())) {
            left.getChildren().add(small("Ack No: " + document.eInvoice().ackNo() + "  Date: " + document.eInvoice().ackDate()));
        }

        if (document.eInvoice().signedQrCode() != null && !"-".equals(document.eInvoice().signedQrCode())) {
            ImageView qrView = new ImageView(com.saitech.pos.util.GstEInvoiceUtil.generateQrCodeFx(document.eInvoice().signedQrCode(), 64, 64));
            row.getChildren().add(qrView);
        }

        row.getChildren().add(0, left);
        return row;
    }

    private static Node createBottomSummary(GstInvoiceDocument document) {
        HBox row = new HBox();
        row.setStyle(separatorTop(true));

        VBox notes = new VBox(3);
        notes.setPadding(new Insets(6, 8, 6, 8));
        HBox.setHgrow(notes, Priority.ALWAYS);
        notes.getChildren().add(small("Amount in Words : " + document.summary().amountInWords()));
        notes.getChildren().add(small("Terms & Conditions : " + document.footer().termsAndConditions()));
        notes.getChildren().add(small("Return Policy : " + document.footer().returnPolicy()));
        if (document.summary().cgstTotal().compareTo(java.math.BigDecimal.ZERO) > 0
                || document.summary().sgstTotal().compareTo(java.math.BigDecimal.ZERO) > 0
                || document.summary().igstTotal().compareTo(java.math.BigDecimal.ZERO) > 0) {
            notes.getChildren().add(small("CGST : " + GstInvoiceSupport.currency(document.summary().cgstTotal())
                    + "   SGST : " + GstInvoiceSupport.currency(document.summary().sgstTotal())
                    + "   IGST : " + GstInvoiceSupport.currency(document.summary().igstTotal())));
        }

        VBox totals = keyValuePanel(
                248,
                List.of(
                        rowPair("NO OF ITEMS", String.valueOf(document.summary().totalItems())),
                        rowPair("MRP VALUE", GstInvoiceSupport.currency(document.summary().totalMrpValue())),
                        rowPair("DISCOUNT", GstInvoiceSupport.currency(document.summary().totalDiscount())),
                        rowPair("TAXABLE", GstInvoiceSupport.currency(document.summary().taxableAmount())),
                        rowPair("CGST", GstInvoiceSupport.currency(document.summary().cgstTotal())),
                        rowPair("SGST", GstInvoiceSupport.currency(document.summary().sgstTotal())),
                        rowPair("IGST", GstInvoiceSupport.currency(document.summary().igstTotal())),
                        rowPair("ROUND OFF", GstInvoiceSupport.currency(document.summary().roundOff())),
                        rowPair("NET VALUE", GstInvoiceSupport.currency(document.summary().grandTotal()))));

        row.getChildren().addAll(notes, totals);
        return row;
    }

    private static Node createSignatureRow(String label, String value) {
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 8, 10, 8));
        row.setStyle(separatorTop(true));

        Label forStore = text("For : " + GstInvoiceSupport.safe(value, "Authorised Signatory"),
                FONT_BODY, 9, true, Pos.CENTER_LEFT, COLOR_TEXT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label signatory = text(GstInvoiceSupport.safe(label, "Authorised Signatory"),
                FONT_BODY, 9, false, Pos.CENTER_RIGHT, COLOR_TEXT);
        row.getChildren().addAll(forStore, spacer, signatory);
        return row;
    }

    private static Node createContinuationRow(int pageNumber, int totalPages, ItemSlice slice) {
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 8, 10, 8));
        row.setStyle(separatorTop(true));
        row.getChildren().add(small("Continued on next page  |  Page " + pageNumber + " / " + totalPages
                + "  |  Rows " + slice.startRow() + " - " + slice.endRow()));
        return row;
    }

    private static Node createThermalTitle(String title) {
        VBox box = new VBox(2);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(4, 4, 4, 4));
        box.getChildren().add(text(GstInvoiceSupport.safe(title, "GST INVOICE"), FONT_HEAD, 10, true, Pos.CENTER, COLOR_TEXT));
        return box;
    }

    private static Node createThermalSupplier(GstInvoiceDocument.HeaderSection header) {
        VBox box = new VBox(2);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(4, 4, 6, 4));
        box.setStyle(separatorTop(true));
        box.getChildren().add(text(header.pharmacyName().toUpperCase(), FONT_HEAD, 11, true, Pos.CENTER, COLOR_TEXT));
        box.getChildren().add(thermalLine(header.address()));
        
        String gstin = header.gstin();
        if (!"-".equals(gstin)) {
            if (gstin.toUpperCase().startsWith("GST")) {
                box.getChildren().add(thermalLine(gstin));
            } else {
                box.getChildren().add(thermalLine("GSTIN : " + gstin));
            }
        }
        
        if (!header.drugLicenses().isEmpty()) {
            String dl = String.join(" / ", header.drugLicenses());
            if (dl.toUpperCase().startsWith("DL")) {
                box.getChildren().add(thermalLine(dl));
            } else {
                box.getChildren().add(thermalLine("DL : " + dl));
            }
        }
        return box;
    }

    private static Node createThermalParty(GstInvoiceDocument document) {
        VBox box = new VBox(2);
        box.setPadding(new Insets(6, 4, 6, 4));
        box.setStyle(separatorTop(true));
        box.getChildren().add(thermalLine("INV : " + document.metadata().invoiceNumber()));
        box.getChildren().add(thermalLine("DT  : " + document.metadata().issuedAt()));
        box.getChildren().add(thermalLine("CUS : " + document.customer().name()));
        box.getChildren().add(thermalLine("MOB : " + document.customer().mobile()));
        if (!"-".equals(document.customer().doctorName())) {
            box.getChildren().add(thermalLine("DR  : " + document.customer().doctorName()));
        }
        return box;
    }

    private static Node createThermalItems(List<GstInvoiceDocument.ItemLine> items) {
        VBox box = new VBox(0);
        box.setStyle(separatorTop(true));

        List<ColumnSpec> columns = List.of(
                new ColumnSpec("ITEM", 172, false),
                new ColumnSpec("QTY", 40, true),
                new ColumnSpec("AMOUNT", 72, true));
        List<Double> widths = normalize(columns, THERMAL_INNER_WIDTH);
        box.getChildren().add(tableRow(columns, widths, columns.stream().map(ColumnSpec::title).toList(), true));

        if (items == null || items.isEmpty()) {
            box.getChildren().add(emptyRow(widths, "No items"));
            return box;
        }

        for (GstInvoiceDocument.ItemLine item : items) {
            String itemText;
            if (com.saitech.pos.util.FeatureFlags.isPharmacy()) {
                itemText = item.itemName()
                        + "\nHSN:" + item.hsnCode()
                        + " MFG:" + item.manufacturerName()
                        + "\nB:" + item.batchNumber()
                        + " E:" + item.expiryDate()
                        + "\nMRP:" + GstInvoiceSupport.currency(item.mrp())
                        + " D:" + percentText(item.discountDisplay())
                        + "% C:" + percentText(item.cgstRate())
                        + "% S:" + percentText(item.sgstRate()) + "%";
            } else {
                itemText = item.itemName()
                        + "\nHSN:" + item.hsnCode()
                        + "\nMRP:" + GstInvoiceSupport.currency(item.mrp())
                        + " D:" + percentText(item.discountDisplay())
                        + "% C:" + percentText(item.cgstRate())
                        + "% S:" + percentText(item.sgstRate()) + "%";
            }
            box.getChildren().add(tableRow(columns, widths, List.of(
                    itemText,
                    item.quantityText() + " " + shortUnit(item.unitText()),
                    GstInvoiceSupport.currency(item.finalAmount())), false));
        }
        return box;
    }

    private static Node createThermalSummary(GstInvoiceDocument.SummarySection summary) {
        VBox box = new VBox(2);
        box.setPadding(new Insets(6, 4, 6, 4));
        box.setStyle(separatorTop(true));
        box.getChildren().add(thermalLine("Items    : " + summary.totalItems()));
        box.getChildren().add(thermalLine("MRP Value: " + GstInvoiceSupport.currency(summary.totalMrpValue())));
        box.getChildren().add(thermalLine("Discount : " + GstInvoiceSupport.currency(summary.totalDiscount())));
        box.getChildren().add(thermalLine("Taxable  : " + GstInvoiceSupport.currency(summary.taxableAmount())));
        box.getChildren().add(thermalLine("CGST     : " + GstInvoiceSupport.currency(summary.cgstTotal())));
        box.getChildren().add(thermalLine("SGST     : " + GstInvoiceSupport.currency(summary.sgstTotal())));
        box.getChildren().add(thermalLine("IGST     : " + GstInvoiceSupport.currency(summary.igstTotal())));
        box.getChildren().add(thermalLine("Round Off: " + GstInvoiceSupport.currency(summary.roundOff())));
        box.getChildren().add(text("NET VALUE : " + GstInvoiceSupport.currency(summary.grandTotal()),
                FONT_BODY, 9.5, true, Pos.CENTER_LEFT, COLOR_TEXT));
        if (summary.totalDiscount() != null && summary.totalDiscount().compareTo(java.math.BigDecimal.ZERO) > 0) {
            box.getChildren().add(text("YOU SAVED : " + GstInvoiceSupport.currency(summary.totalDiscount()),
                    FONT_BODY, 8.5, true, Pos.CENTER_LEFT, COLOR_TEXT));
        }
        return box;
    }

    private static Node createThermalFooter(GstInvoiceDocument document) {
        VBox box = new VBox(2);
        box.setPadding(new Insets(6, 4, 8, 4));
        box.setStyle(separatorTop(true));
        box.getChildren().add(thermalLine(document.summary().amountInWords()));
        box.getChildren().add(thermalLine(document.footer().termsAndConditions()));
        box.getChildren().add(thermalLine(document.footer().returnPolicy()));
        box.getChildren().add(thermalLine(document.footer().signatureLabel() + " : " + document.footer().signatureValue()));
        return box;
    }

    private static VBox keyValuePanel(double prefWidth, List<RowPair> pairs) {
        VBox box = new VBox(0);
        box.setPrefWidth(prefWidth);
        box.setMinWidth(prefWidth);
        box.setMaxWidth(prefWidth);
        box.setPadding(new Insets(4, 6, 4, 6));
        box.setStyle("-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 0 0 0 1;");
        for (RowPair pair : pairs) {
            HBox row = new HBox(8);
            row.setAlignment(Pos.TOP_LEFT);
            Label label = text(pair.label(), FONT_BODY, 8.2, true, Pos.CENTER_LEFT, COLOR_TEXT);
            label.setPrefWidth(92);
            label.setMinWidth(92);
            label.setMaxWidth(92);
            Label value = text(pair.value(), FONT_BODY, 8.2, false, Pos.CENTER_LEFT, COLOR_TEXT);
            value.setWrapText(true);
            HBox.setHgrow(value, Priority.ALWAYS);
            row.getChildren().addAll(label, value);
            box.getChildren().add(row);
        }
        return box;
    }

    private static Node tableRow(List<ColumnSpec> columns, List<Double> widths, List<String> values, boolean header) {
        HBox row = new HBox(0);
        row.setAlignment(Pos.TOP_LEFT);
        if (!header) {
            row.setStyle(separatorTop(true));
        }

        for (int index = 0; index < columns.size(); index++) {
            ColumnSpec column = columns.get(index);
            String value = index < values.size() ? values.get(index) : "";
            double width = widths.get(index);

            Label label = text(value, FONT_BODY, header ? 8.1 : 8.3, header, column.numeric ? Pos.TOP_RIGHT : Pos.TOP_LEFT, COLOR_TEXT);
            label.setWrapText(true);
            label.setPadding(new Insets(header ? 5 : 4, 4, header ? 5 : 4, 4));
            label.setPrefWidth(width - 1);
            label.setMinWidth(width - 1);
            label.setMaxWidth(width - 1);

            StackPane cell = new StackPane(label);
            cell.setAlignment(column.numeric ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
            cell.setPrefWidth(width);
            cell.setMinWidth(width);
            cell.setMaxWidth(width);
            if (index < columns.size() - 1) {
                cell.setStyle("-fx-border-color: transparent " + COLOR_BORDER + " transparent transparent;" +
                        "-fx-border-width: 0 1 0 0;");
            }
            row.getChildren().add(cell);
        }
        return row;
    }

    private static Node emptyRow(List<Double> widths, String text) {
        HBox row = new HBox();
        row.setStyle(separatorTop(true));
        Label label = text(text, FONT_BODY, 8.2, false, Pos.CENTER_LEFT, COLOR_MUTED);
        double width = widths.stream().mapToDouble(Double::doubleValue).sum();
        label.setPadding(new Insets(6, 4, 6, 4));
        label.setPrefWidth(width);
        label.setMinWidth(width);
        label.setMaxWidth(width);
        row.getChildren().add(label);
        return row;
    }

    private static List<ItemSlice> paginate(List<GstInvoiceDocument.ItemLine> items) {
        if (items == null || items.isEmpty()) {
            return List.of(new ItemSlice(List.of(), 0, 0));
        }

        List<ItemSlice> pages = new ArrayList<>();
        List<GstInvoiceDocument.ItemLine> current = new ArrayList<>();
        double budget = FIRST_PAGE_ITEM_BUDGET;
        double used = 0d;
        int startRow = 1;

        for (GstInvoiceDocument.ItemLine item : items) {
            double rowHeight = estimateRowHeight(item);
            if (!current.isEmpty() && used + rowHeight > budget) {
                pages.add(new ItemSlice(List.copyOf(current), startRow, startRow + current.size() - 1));
                startRow += current.size();
                current = new ArrayList<>();
                used = 0d;
                budget = CONTINUATION_ITEM_BUDGET;
            }
            current.add(item);
            used += rowHeight;
        }

        if (!current.isEmpty()) {
            pages.add(new ItemSlice(List.copyOf(current), startRow, startRow + current.size() - 1));
        }
        return pages;
    }

    private static double estimateRowHeight(GstInvoiceDocument.ItemLine item) {
        int descriptionLines = wrappedLines(item.itemName(), 28);
        int manufacturerLines = wrappedLines(item.manufacturerName(), 12);
        return 24d + (Math.max(descriptionLines, manufacturerLines) - 1) * 10d;
    }

    private static int wrappedLines(String text, int approxCharsPerLine) {
        if (text == null || text.isBlank()) {
            return 1;
        }
        int lines = 0;
        for (String line : text.split("\n")) {
            lines += Math.max(1, (int) Math.ceil((double) line.length() / Math.max(1, approxCharsPerLine)));
        }
        return Math.max(1, lines);
    }

    private static List<Double> normalize(List<ColumnSpec> columns, double availableWidth) {
        double total = columns.stream().mapToDouble(ColumnSpec::weight).sum();
        List<Double> widths = new ArrayList<>();
        for (ColumnSpec column : columns) {
            widths.add((column.weight() / total) * availableWidth);
        }
        return widths;
    }

    private static String discountShort(String discount) {
        String value = GstInvoiceSupport.safe(discount, "-");
        return value.length() > 20 ? value.substring(0, 20) : value;
    }

    private static String percentText(String value) {
        String safe = GstInvoiceSupport.safe(value, "0");
        return safe.endsWith("%") ? safe.substring(0, safe.length() - 1) : safe;
    }

    private static String percentText(java.math.BigDecimal value) {
        return GstInvoiceSupport.amount(value).stripTrailingZeros().toPlainString();
    }

    private static String shortUnit(String unit) {
        String safe = GstInvoiceSupport.safe(unit, "Unit").toUpperCase();
        return safe
                .replace("STRIP + PCS", "STR+PCS")
                .replace("STRIP", "STR")
                .replace("PIECES", "PCS")
                .replace("PIECE", "PCS")
                .replace("UNITS", "UNIT");
    }

    private static String separatorTop(boolean top) {
        return "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: " + (top ? "1" : "0") + " 0 0 0;";
    }

    private static Label small(String value) {
        return text(value, FONT_BODY, 8.4, false, Pos.CENTER_LEFT, COLOR_TEXT);
    }

    private static Label thermalLine(String value) {
        Label label = text(value, FONT_BODY, 7.8, false, Pos.CENTER_LEFT, COLOR_TEXT);
        label.setWrapText(true);
        return label;
    }

    private static Label text(String value,
                              String fontFamily,
                              double size,
                              boolean bold,
                              Pos alignment,
                              String color) {
        Label label = new Label(GstInvoiceSupport.safe(value, "-"));
        label.setWrapText(true);
        label.setTextFill(Color.web(color));
        label.setAlignment(alignment);
        label.setFont(Font.font(fontFamily, FontWeight.BOLD, size));
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    private static RowPair rowPair(String label, String value) {
        return new RowPair(label, GstInvoiceSupport.safe(value, "-"));
    }

    private record ColumnSpec(String title, double weight, boolean numeric) {
    }

    private record RowPair(String label, String value) {
    }

    private record ItemSlice(List<GstInvoiceDocument.ItemLine> items, int startRow, int endRow) {
    }
}
