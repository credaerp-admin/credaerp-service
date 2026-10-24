package com.saitech.pos.service;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import java.io.File;
import java.nio.file.Files;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GeminiVisionClient {
    private static final Logger logger = LoggerFactory.getLogger(GeminiVisionClient.class);
    private static final Gson gson = new Gson();

    public static InvoiceExtractedData parseImage(File file, String apiKey) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Gemini API Key is not configured.");
        }

        // 1. Read file and encode to Base64
        byte[] fileBytes = Files.readAllBytes(file.toPath());
        String base64Image = Base64.getEncoder().encodeToString(fileBytes);

        // Determine Mime Type
        String fileName = file.getName().toLowerCase();
        String mimeType = "image/jpeg";
        if (fileName.endsWith(".png")) {
            mimeType = "image/png";
        } else if (fileName.endsWith(".webp")) {
            mimeType = "image/webp";
        }

        // 2. Build Gemini API Request Payload
        JsonObject requestJson = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject contentObj = new JsonObject();
        JsonArray parts = new JsonArray();

        // Text prompt part
        JsonObject textPart = new JsonObject();
        textPart.addProperty("text", 
            "Extract structured data from this invoice image. Find the vendor name, vendor GSTIN (15 character Indian tax number starting with digits), vendor address, vendor phone/mobile number, invoice number, invoice date, subtotal, tax amount, grand total, and line items.\n" +
            "For each line item, extract: product name, HSN code, batch number, expiry date (format DD/MM/YYYY or MM/YY), quantity, purchase rate, MRP, GST percent, CGST percent, SGST percent, IGST percent, and cess percent.\n" +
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
            "- Return JSON only. No code blocks or markdown wrappers."
        );
        parts.add(textPart);

        // Image inlineData part
        JsonObject imagePart = new JsonObject();
        JsonObject inlineData = new JsonObject();
        inlineData.addProperty("mimeType", mimeType);
        inlineData.addProperty("data", base64Image);
        imagePart.add("inlineData", inlineData);
        parts.add(imagePart);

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
        logger.info("Sending invoice photo to Gemini Vision API: {}", file.getName());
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

        logger.info("Gemini Vision OCR extraction successful for: {}", file.getName());
        
        // Deserialize extracted details into InvoiceExtractedData
        InvoiceExtractedData data = gson.fromJson(extractedJsonText, InvoiceExtractedData.class);
        data.setFilePath(file.getAbsolutePath());
        data.setPdf(false);

        // Ensure items is not null
        if (data.getItems() == null) {
            data.setItems(java.util.Collections.emptyList());
        }

        return data;
    }
}
