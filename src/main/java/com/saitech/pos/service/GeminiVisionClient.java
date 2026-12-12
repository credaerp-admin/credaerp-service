package com.saitech.pos.service;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.util.PharmacyQuantityUtil;
import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GeminiVisionClient {
    private static final Logger logger = LoggerFactory.getLogger(GeminiVisionClient.class);
    private static final Gson gson = new Gson();

    public static InvoiceExtractedData parseImage(File file, String apiKey) throws Exception {
        return parseImages(file != null ? List.of(file) : Collections.emptyList(), apiKey);
    }

    public static InvoiceExtractedData parseImages(List<File> files, String apiKey) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Gemini API Key is not configured.");
        }
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("At least one invoice image file is required.");
        }

        // Build Gemini API Request Payload
        JsonObject requestJson = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject contentObj = new JsonObject();
        JsonArray parts = new JsonArray();

        JsonObject textPart = new JsonObject();
        textPart.addProperty("text", buildInvoicePrompt(com.saitech.pos.util.FeatureFlags.isPharmacy()));
        parts.add(textPart);

        for (File file : files) {
            byte[] fileBytes = Files.readAllBytes(file.toPath());
            String base64Image = Base64.getEncoder().encodeToString(fileBytes);
            String fileName = file.getName().toLowerCase(Locale.ENGLISH);
            String mimeType = "image/jpeg";
            if (fileName.endsWith(".png")) {
                mimeType = "image/png";
            } else if (fileName.endsWith(".webp")) {
                mimeType = "image/webp";
            }
            JsonObject imagePart = new JsonObject();
            JsonObject inlineData = new JsonObject();
            inlineData.addProperty("mimeType", mimeType);
            inlineData.addProperty("data", base64Image);
            imagePart.add("inlineData", inlineData);
            parts.add(imagePart);
        }

        contentObj.add("parts", parts);
        contents.add(contentObj);
        requestJson.add("contents", contents);

        // Add generation config to enforce JSON
        JsonObject generationConfig = new JsonObject();
        generationConfig.addProperty("responseMimeType", "application/json");
        requestJson.add("generationConfig", generationConfig);

        String payload = gson.toJson(requestJson);

        // 3. Build HTTP Request
        com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        String model = (settings != null && settings.getGeminiModel() != null && !settings.getGeminiModel().trim().isEmpty())
                ? settings.getGeminiModel().trim()
                : com.saitech.pos.util.Constants.GEMINI_VISION_MODEL;

        String url =
                "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key="
                        + apiKey;
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .timeout(Duration.ofSeconds(120))
                .build();

        // 4. Execute HTTP Request with Retries
        String firstFileName = files.get(0).getName();
        logger.info("Sending {} invoice page(s) to Gemini Vision API (primary: {})", files.size(), firstFileName);
        HttpResponse<String> response = null;
        int maxRetries = 3;
        int attempt = 0;
        long backoffMillis = 2000;

        while (attempt < maxRetries) {
            attempt++;
            response = client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                break;
            } else if (response.statusCode() == 503 || response.statusCode() == 429) {
                logger.warn("Gemini API returned {}. Attempt {} of {}. Retrying in {}ms...", 
                        response.statusCode(), attempt, maxRetries, backoffMillis);
                if (attempt == maxRetries) {
                    throw new Exception("Gemini API responded with status " + response.statusCode() + " after " + maxRetries + " attempts: " + response.body());
                }
                try {
                    Thread.sleep(backoffMillis);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new Exception("Interrupted during retry backoff", ie);
                }
                backoffMillis *= 2; // Exponential backoff
            } else {
                logger.error("Gemini API call failed with status: {}, response: {}", response.statusCode(), response.body());
                throw new Exception("Gemini API responded with status " + response.statusCode() + ": " + response.body());
            }
        }

        // 5. Parse Gemini API Response
        JsonObject responseJson = gson.fromJson(response.body(), JsonObject.class);
        JsonArray candidates = responseJson.getAsJsonArray("candidates");
        if (candidates == null || candidates.isEmpty()) {
            throw new Exception("No text was extracted by Gemini. Response payload: " + response.body());
        }

        String extractedJsonText = candidates.get(0).getAsJsonObject()
                .getAsJsonObject("content")
                .getAsJsonArray("parts").get(0).getAsJsonObject()
                .get("text").getAsString();

        logger.info("Gemini Vision OCR extraction successful for: {}", firstFileName);

        InvoiceExtractedData data = parseExtractedJson(extractedJsonText);
        data.setFilePath(files.get(0).getAbsolutePath());
        data.setPdf(false);

        return data;
    }

    /** Safely deserializes Gemini JSON while preserving fractional decimal quantities and UOM multipliers. */
    static InvoiceExtractedData parseExtractedJson(String extractedJsonText) {
        JsonObject root = gson.fromJson(extractedJsonText, JsonObject.class);
        if (root == null) {
            return new InvoiceExtractedData();
        }
        java.util.List<BigDecimal> rawDecimalQuantities = new java.util.ArrayList<>();
        if (root.has("items") && root.get("items").isJsonArray()) {
            JsonArray arr = root.getAsJsonArray("items");
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    rawDecimalQuantities.add(null);
                    continue;
                }
                JsonObject obj = el.getAsJsonObject();
                // Gemini is instructed to use genericName, but some responses
                // naturally label the same field as salt/composition. Normalize
                // those aliases before Gson maps the response so extracted
                // pharmacy salts are not silently discarded.
                if ((!obj.has("genericName") || obj.get("genericName").isJsonNull()
                        || obj.get("genericName").getAsString().isBlank())) {
                    for (String alias : List.of("salt", "composition", "saltComposition")) {
                        if (obj.has(alias) && !obj.get(alias).isJsonNull()
                                && !obj.get(alias).getAsString().isBlank()) {
                            obj.addProperty("genericName", obj.get(alias).getAsString());
                            break;
                        }
                    }
                }
                BigDecimal dq = null;
                if (obj.has("quantity") && !obj.get("quantity").isJsonNull()) {
                    try {
                        dq = obj.get("quantity").getAsBigDecimal();
                        obj.addProperty("quantity", dq.intValue());
                    } catch (Exception ignored) {
                        obj.remove("quantity");
                    }
                }
                rawDecimalQuantities.add(dq);
            }
        }

        InvoiceExtractedData data = gson.fromJson(root, InvoiceExtractedData.class);
        if (data.getItems() == null) {
            data.setItems(Collections.emptyList());
        }
        for (int i = 0; i < data.getItems().size() && i < rawDecimalQuantities.size(); i++) {
            InvoiceLineItem item = data.getItems().get(i);
            BigDecimal dq = rawDecimalQuantities.get(i);
            if (dq != null && dq.compareTo(BigDecimal.ZERO) > 0) {
                item.setDecimalQuantity(dq);
            }
            if (item.getUom() == null || item.getUom().isBlank()) {
                item.setUom("PCS");
            } else {
                item.setUom(item.getUom().trim().toUpperCase(Locale.ENGLISH));
            }
            BigDecimal mult = PharmacyQuantityUtil.subUnitMultiplierForUom(item.getUom());
            if (mult.compareTo(BigDecimal.ONE) > 0) {
                item.setEffectivePackSize(mult);
                item.setPackSize(mult);
            }
            populateExtractionMetadata(item);
        }
        return data;
    }

    private static void populateExtractionMetadata(InvoiceLineItem item) {
        if (item == null) return;
        java.util.Map<String, String> provenance = new java.util.HashMap<>();
        BigDecimal score = BigDecimal.ZERO;
        if (item.getItemName() != null && !item.getItemName().isBlank()) { score = score.add(new BigDecimal("0.25")); provenance.put("itemName", "AI"); }
        if (item.getEffectiveDecimalQuantity().compareTo(BigDecimal.ZERO) > 0) { score = score.add(new BigDecimal("0.15")); provenance.put("quantity", "AI"); }
        if (item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) { score = score.add(new BigDecimal("0.15")); provenance.put("purchaseRate", "AI"); }
        if (item.getMrp() != null && item.getMrp().compareTo(BigDecimal.ZERO) > 0) { score = score.add(new BigDecimal("0.15")); provenance.put("mrp", "AI"); }
        if (item.getTaxPercent() != null && item.getTaxPercent().compareTo(BigDecimal.ZERO) > 0) { score = score.add(new BigDecimal("0.10")); provenance.put("taxPercent", "AI"); }
        if (item.getBarcode() != null && !item.getBarcode().isBlank()) { score = score.add(new BigDecimal("0.10")); provenance.put("barcode", "AI"); }
        if (item.getBatchNo() != null && !item.getBatchNo().isBlank()) { score = score.add(new BigDecimal("0.05")); provenance.put("batchNo", "AI"); }
        if (item.getExpiryDate() != null && !item.getExpiryDate().isBlank()) { score = score.add(new BigDecimal("0.05")); provenance.put("expiryDate", "AI"); }
        item.setExtractionConfidence(score.min(BigDecimal.ONE).setScale(2, java.math.RoundingMode.HALF_UP));
        item.setFieldProvenance(provenance);
    }

    static String buildInvoicePrompt(boolean isPharmacy) {
        if (!isPharmacy) {
            return "Extract structured data from this GARMENT / FABRIC / RETAIL WHOLESALE invoice. Find the vendor name, vendor GSTIN (15 character Indian tax number starting with digits), vendor address, vendor phone/mobile number, invoice number, invoice date, eWayBillNo (if present), subtotal, tax amount, otherCharges (post-tax charges such as Bundling/Packing/Freight charges), otherChargesReason, roundOff, grandTotal, and line items.\n" +
                    "For each line item, extract: product/garment/fabric name (merge multi-line sub-descriptions such as color/width/fabric quality, e.g. 'COLOUR FABRICS - 34\" AIRTEX WHITE'), styleCode (design/article/style number if present), size (if present), color (if specified), HSN code (e.g. 60062200, 61178090, 6109, 6203), uom (exact unit of measure such as KGS, NOS, PCS, MTR, LTR, SET, DOZ), quantity (exact numeric/decimal quantity e.g. 100.75 or 0.50 or 500), wholesale/purchase rate per UOM (ex-GST), discountPercent, MRP (if printed, otherwise 0), taxPercent (total GST % like 5, 12, or 18), cgstPercent, sgstPercent, igstPercent, and cessPercent.\n" +
                    "Output MUST be in valid JSON conforming to this schema:\n" +
                    "{\n" +
                    "  \"vendorName\": \"string\",\n" +
                    "  \"vendorGstin\": \"string\",\n" +
                    "  \"vendorAddress\": \"string\",\n" +
                    "  \"vendorPhone\": \"string\",\n" +
                    "  \"invoiceNumber\": \"string\",\n" +
                    "  \"invoiceDate\": \"string\",\n" +
                    "  \"eWayBillNo\": \"string\",\n" +
                    "  \"subTotal\": number,\n" +
                    "  \"taxAmount\": number,\n" +
                    "  \"otherCharges\": number,\n" +
                    "  \"otherChargesReason\": \"string\",\n" +
                    "  \"roundOff\": number,\n" +
                    "  \"grandTotal\": number,\n" +
                    "  \"items\": [\n" +
                    "    {\n" +
                    "      \"itemName\": \"string\",\n" +
                    "      \"styleCode\": \"string\",\n" +
                    "      \"size\": \"string\",\n" +
                    "      \"color\": \"string\",\n" +
                    "      \"hsnCode\": \"string\",\n" +
                    "      \"uom\": \"string\",\n" +
                    "      \"quantity\": number,\n" +
                    "      \"discountPercent\": number,\n" +
                    "      \"purchaseRate\": number,\n" +
                    "      \"mrp\": number,\n" +
                    "      \"taxPercent\": number,\n" +
                    "      \"cgstPercent\": number,\n" +
                    "      \"sgstPercent\": number,\n" +
                    "      \"igstPercent\": number,\n" +
                    "      \"cessPercent\": number\n" +
                    "    }\n" +
                    "  ]\n" +
                    "}\n" +
                    "Rules:\n" +
                    "- This is a RETAIL / WHOLESALE APPAREL & FABRIC business. Do NOT invent batch numbers or expiry dates.\n" +
                    "- Ignore any duplicate e-Way Bill copy pages ('1. e-Way Bill Details', '3. Goods Details') so line items are NEVER double-counted.\n" +
                    "- uom & quantity: Preserve decimal weights/lengths (e.g. uom='KGS', quantity=100.75 or 0.50; uom='NOS', quantity=500).\n" +
                    "- discountPercent: Extract trade discount % per line item if shown (default 0).\n" +
                    "- purchaseRate: Net taxable rate per UOM after trade discount (ex-GST).\n" +
                    "- mrp: Extract MRP if printed on the invoice; if not printed on a B2B/wholesale bill, output 0.\n" +
                    "- otherCharges: Extract post-tax charges like Bundling Charges / Freight / Packing separately from roundOff and items.\n" +
                    "- taxPercent: Extract total GST percentage (e.g., 2.5% CGST + 2.5% SGST = 5; IGST@5% = 5).\n" +
                    "- Return JSON only. No code blocks or markdown wrappers.";
        }

        return "Extract structured data from this invoice image. Find the vendor name, vendor GSTIN (15 character Indian tax number starting with digits), vendor address, vendor phone/mobile number, invoice number, invoice date, subtotal, tax amount, grand total, and line items.\n" +
                "For each line item, extract: product name, barcode/GTIN if printed, generic/salt composition, brand name, manufacturer name, net content/packing (for example 10 TABS or 100 ML), drug schedule (for example H, H1, X) and whether prescription is required, HSN code, batch number, expiry date (format DD/MM/YYYY or MM/YY), quantity, purchase rate, MRP, GST percent, CGST percent, SGST percent, IGST percent, and cess percent.\n" +
                "Output MUST be in valid JSON conforming to this schema:\n" +
                "{\n" +
                "  \"vendorName\": \"string\",\n" +
                "  \"vendorGstin\": \"string\",\n" +
                "  \"vendorAddress\": \"string\",\n" +
                "  \"vendorPhone\": \"string\",\n" +
                "  \"invoiceNumber\": \"string\",\n" +
                "  \"invoiceDate\": \"string\",\n" +
                "  \"subTotal\": number,\n" +
                "  \"taxAmount\": number,\n" +
                "  \"grandTotal\": number,\n" +
                "  \"items\": [\n" +
                    "    {\n" +
                    "      \"itemName\": \"string\",\n" +
                    "      \"barcode\": \"string\",\n" +
                    "      \"genericName\": \"string\",\n" +
                    "      \"brandName\": \"string\",\n" +
                    "      \"manufacturerName\": \"string\",\n" +
                    "      \"netContent\": \"string\",\n" +
                    "      \"drugScheduleName\": \"string\",\n" +
                    "      \"prescriptionRequired\": false,\n" +
                    "      \"hsnCode\": \"string\",\n" +
                "      \"batchNo\": \"string\",\n" +
                "      \"expiryDate\": \"string\",\n" +
                "      \"quantity\": number,\n" +
                "      \"ptr\": number,\n" +
                "      \"discountPercent\": number,\n" +
                "      \"purchaseRate\": number,\n" +
                "      \"mrp\": number,\n" +
                "      \"taxPercent\": number,\n" +
                "      \"cgstPercent\": number,\n" +
                "      \"sgstPercent\": number,\n" +
                "      \"igstPercent\": number,\n" +
                "      \"cessPercent\": number\n" +
                "    }\n" +
                "  ]\n" +
                "}\n" +
                "Rules:\n" +
                "- This is a PHARMACY business. MRP (Maximum Retail Price) is always GST-INCLUSIVE in India by law.\n" +
                "- Copy pharmacy master-data fields only when they are visibly present; never guess a generic, manufacturer, barcode, schedule, or prescription flag.\n" +
                "- For genericName, capture the salt/active ingredient or full composition exactly as printed, including strengths and multiple ingredients. Look for labels such as Salt, Composition, Each tablet contains, or ingredient text in parentheses, including on a continuation line clearly belonging to the item. If no salt/composition is visibly printed, return an empty string; do not infer it from the brand or product name.\n" +
                "- ptr: Extract the PTR (Price to Retailer / Gross Rate per pack before trade discount).\n" +
                "- discountPercent: Extract the Trade Discount % (TD%) per line item if present on the invoice (e.g., 5 for 5%). Default to 0.\n" +
                "- purchaseRate: Net taxable rate per pack after trade discount (ex-GST). If PTR and discountPercent are present, purchaseRate = PTR * (1 - discountPercent/100). If only PTR is shown, purchaseRate = PTR. If only MRP is shown, back-calculate: purchaseRate = MRP / (1 + GST%/100).\n" +
                "- mrp: Extract the MRP as printed on the invoice (this is GST-inclusive). Output it exactly as shown.\n" +
                "- Ensure quantities are integers. You MUST calculate and output the absolute NET QUANTITY (total individual pieces/tablets/capsules/ml).\n" +
                "  - If the invoice's QTY column represents Packs/Strips/Boxes (e.g., QTY is 2, Packing is 15 tablets), you MUST multiply QTY by the packing size to output Net Qty (output 30).\n" +
                "  - If the invoice's QTY column already represents individual pieces (e.g., QTY is 30, Packing is 15 tablets), then output 30.\n" +
                "  - Hint to determine if QTY is Packs or Pieces: check the math! If QTY * Rate equals the Amount, then QTY is Packs. If QTY * Rate is much greater than the Amount (e.g. QTY * Rate == Amount * PackSize), then QTY is Pieces.\n" +
                "  - Always output the calculated Net Qty. Do NOT just blindly extract the printed number if it represents Packs.\n" +
                "- Rates and MRPs must be numbers (per pack, not per unit).\n" +
                "- taxPercent: Extract the total GST percentage (e.g., if CGST is 6% and SGST is 6%, output taxPercent as 12).\n" +
                "- Return JSON only. No code blocks or markdown wrappers.";
    }
}
