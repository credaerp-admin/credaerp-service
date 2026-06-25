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
            "- Ensure quantities are integers. Extract the exact billing quantity as written on the invoice (e.g. if the invoice lists a packing size of 15 tablets and quantity of 15, extract 15. Do not scale or divide it by the pack size into boxes/packs, keep the raw quantity value).\n" +
            "- If both packs/boxes and loose quantity are present on the invoice, extract the quantity in loose units (pcs/tabs/caps) as written in the quantity column.\n" +
            "- Rates and MRPs must be numbers.\n" +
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
        String url =
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key="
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

        // 4. Execute HTTP Request
        logger.info("Sending invoice photo to Gemini Vision API: {}", file.getName());
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            logger.error("Gemini API call failed with status: {}, response: {}", response.statusCode(), response.body());
            throw new Exception("Gemini API responded with status " + response.statusCode() + ": " + response.body());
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
