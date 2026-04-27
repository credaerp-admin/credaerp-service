package com.saitech.pos.service.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.SessionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Implementation of PhonePe integration supporting both Cloud API and Local Bridge modes.
 */
public class PhonePePaymentService implements PaymentService {
    private static final Logger logger = LoggerFactory.getLogger(PhonePePaymentService.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static final Duration HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration LOCAL_BRIDGE_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration CLOUD_REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration STATUS_POLL_TIMEOUT = Duration.ofSeconds(10);
    private static final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(HTTP_CONNECT_TIMEOUT)
            .build();

    private final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    @Override
    public PaymentResponse processPayment(PaymentRequest request) {
        PaymentResponse validationFailure = validateRequest(request);
        if (validationFailure != null) {
            return validationFailure;
        }

        if (SessionManager.isTrainingMode()) {
            logger.info("Training mode active. Simulating PhonePe payment for Rs. {}", request.getAmount());
            return runSimulation(request);
        }

        CompanySettings settings = settingsDAO.getSettings();
        if (settings == null) {
            return PaymentResponse.builder()
                    .success(false)
                    .message("Payment settings are not configured.")
                    .build();
        }
        
        if (settings.getPedConnectionMode() != null && "LOCAL".equalsIgnoreCase(settings.getPedConnectionMode())) {
            return processLocalPayment(request, settings);
        } else {
            return processCloudPayment(request, settings);
        }
    }

    /**
     * Local Bridge Mode: Communicates with a local PhonePe Bridge service (usually on port 8011/8012)
     * This works for wired/USB PEDs even in offline scenarios (bridged via local app).
     */
    private PaymentResponse processLocalPayment(PaymentRequest request, CompanySettings settings) {
        logger.info("Initializing Local PhonePe Bridge Payment for Rs. {}", request.getAmount());

        PaymentResponse settingsFailure = validateLocalSettings(settings);
        if (settingsFailure != null) {
            return settingsFailure;
        }

        try {
            // Local bridge usually runs on localhost:8011 or similar
            String bridgeUrl = "http://" + (settings.getPedIpAddress() != null ? settings.getPedIpAddress() : "localhost") + ":8011/v1/terminal/transaction";

            Map<String, Object> payload = new HashMap<>();
            payload.put("merchantId", settings.getPhonepeMerchantId());
            payload.put("terminalId", settings.getPhonepeTerminalId());
            payload.put("merchantTransactionId", "T" + System.currentTimeMillis());
            payload.put("amount", request.getAmount().multiply(BigDecimal.valueOf(100)).longValue()); // in paise

            String jsonPayload = objectMapper.writeValueAsString(payload);

            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(bridgeUrl))
                    .timeout(LOCAL_BRIDGE_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());

            if (response.statusCode() == 200 && root.path("status").asText().contains("SUCCESS")) {
                return PaymentResponse.builder()
                        .success(true)
                        .transactionId(root.path("merchantTransactionId").asText())
                        .terminalId(settings.getPhonepeTerminalId())
                        .message("Payment Successful")
                        .gatewayResponse(response.body())
                        .build();
            } else {
                return PaymentResponse.builder()
                        .success(false)
                        .message("Local Bridge Error: " + root.path("message").asText())
                        .gatewayResponse(response.body())
                        .build();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("PhonePe Local Bridge payment interrupted");
            return PaymentResponse.builder()
                    .success(false)
                    .message("Payment terminal communication was interrupted.")
                    .build();
        } catch (Exception e) {
            logger.error("Error in Local PhonePe Bridge communication", e);
            return PaymentResponse.builder()
                    .success(false)
                    .message("Could not connect to PhonePe Local Bridge. Ensure the bridge software is running.")
                    .build();
        }
    }

    private PaymentResponse processCloudPayment(PaymentRequest request, CompanySettings settings) {
        PaymentResponse settingsFailure = validateCloudSettings(settings);
        if (settingsFailure != null) {
            return settingsFailure;
        }

        try {
            String merchantId = settings.getPhonepeMerchantId();
            String saltKey = settings.getPhonepeSaltKey();
            int saltIndex = settings.getPhonepeSaltIndex();
            
            // 1. Prepare Request Body
            Map<String, Object> payload = new HashMap<>();
            payload.put("merchantId", merchantId);
            payload.put("merchantTransactionId", "T" + System.currentTimeMillis());
            payload.put("amount", request.getAmount().multiply(BigDecimal.valueOf(100)).longValue()); // in paise
            payload.put("terminalId", settings.getPhonepeTerminalId()); // Use Terminal ID for Cloud
            
            String jsonPayload = objectMapper.writeValueAsString(payload);
            String base64Payload = Base64.getEncoder().encodeToString(jsonPayload.getBytes(StandardCharsets.UTF_8));
            
            // 2. Generate X-VERIFY Header
            String apiEndPoint = "/v1/terminal/transaction";
            String checksum = generateChecksum(base64Payload, apiEndPoint, saltKey, saltIndex);

            // 3. Execute HTTP POST
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.phonepe.com/apis/hermes" + apiEndPoint))
                    .timeout(CLOUD_REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("X-VERIFY", checksum)
                    .POST(HttpRequest.BodyPublishers.ofString("{\"request\":\"" + base64Payload + "\"}"))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());

            if (response.statusCode() == 200 && root.path("success").asBoolean()) {
                String subMerchantTransactionId = root.path("data").path("merchantTransactionId").asText();
                return pollForStatus(subMerchantTransactionId, merchantId, saltKey, saltIndex, settings.getPhonepeTerminalId());
            } else {
                return PaymentResponse.builder()
                        .success(false)
                        .message("API Error: " + root.path("message").asText())
                        .gatewayResponse(response.body())
                        .build();
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("PhonePe cloud payment interrupted");
            return PaymentResponse.builder()
                    .success(false)
                    .message("Payment terminal communication was interrupted.")
                    .build();
        } catch (Exception e) {
            logger.error("PhonePe API implementation error", e);
            return PaymentResponse.builder()
                    .success(false)
                    .message("Connectivity error: " + e.getMessage())
                    .build();
        }
    }

    private PaymentResponse pollForStatus(String transactionId, String merchantId, String saltKey, int saltIndex, String terminalId) {
        int maxAttempts = 30; // 30 x 2 seconds = 60 seconds timeout
        for (int i = 0; i < maxAttempts; i++) {
            try {
                if (Thread.currentThread().isInterrupted()) {
                    return PaymentResponse.builder()
                            .success(false)
                            .message("Payment status check was interrupted.")
                            .build();
                }
                TimeUnit.SECONDS.sleep(2);

                String apiEndPoint = "/v1/terminal/transaction/" + transactionId + "/status";
                String checksum = generateChecksum("", apiEndPoint, saltKey, saltIndex);

                HttpRequest httpRequest = HttpRequest.newBuilder()
                        .uri(URI.create("https://api.phonepe.com/apis/hermes" + apiEndPoint))
                        .timeout(STATUS_POLL_TIMEOUT)
                        .header("X-VERIFY", checksum)
                        .header("X-MERCHANT-ID", merchantId)
                        .GET()
                        .build();

                HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
                JsonNode root = objectMapper.readTree(response.body());

                String code = root.path("code").asText();
                if ("PAYMENT_SUCCESS".equals(code)) {
                    return PaymentResponse.builder()
                            .success(true)
                            .transactionId(transactionId)
                            .terminalId(terminalId)
                            .message("Payment Successful")
                            .gatewayResponse(response.body())
                            .build();
                } else if ("PAYMENT_ERROR".equals(code) || "PAYMENT_DECLINED".equals(code)) {
                    return PaymentResponse.builder()
                            .success(false)
                            .message("Payment Declined: " + root.path("message").asText())
                            .build();
                }

                logger.info("Polling for status... Attempt {}: {}", (i + 1), code);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                logger.warn("PhonePe status polling interrupted");
                return PaymentResponse.builder()
                        .success(false)
                        .message("Payment status check was interrupted.")
                        .build();
            } catch (Exception e) {
                logger.error("Error polling status", e);
            }
        }
        return PaymentResponse.builder().success(false).message("Timeout waiting for terminal response").build();
    }

    private String generateChecksum(String payload, String endpoint, String saltKey, int saltIndex) throws Exception {
        String dataToHash = payload + endpoint + saltKey;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(dataToHash.getBytes(StandardCharsets.UTF_8));
        
        StringBuilder hexString = new StringBuilder();
        for (byte b : hash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        
        return hexString.toString() + "###" + saltIndex;
    }

    private PaymentResponse runSimulation(PaymentRequest request) {
        try {
            TimeUnit.SECONDS.sleep(3);
            return PaymentResponse.builder()
                    .success(true)
                    .transactionId("SIM-" + System.currentTimeMillis())
                    .terminalId("SIMULATOR")
                    .message("SIMULATION: Payment Successful")
                    .gatewayResponse("{\"status\":\"SIMULATED\", \"provider\":\"PhonePe\"}")
                    .build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PaymentResponse.builder().success(false).message("Simulated transaction failed").build();
        }
    }

    private PaymentResponse validateRequest(PaymentRequest request) {
        if (request == null || request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return PaymentResponse.builder()
                    .success(false)
                    .message("Invalid payment request amount.")
                    .build();
        }
        return null;
    }

    private PaymentResponse validateLocalSettings(CompanySettings settings) {
        if (isBlank(settings.getPhonepeMerchantId()) || isBlank(settings.getPhonepeTerminalId())) {
            return PaymentResponse.builder()
                    .success(false)
                    .message("PhonePe terminal settings are incomplete. Configure Merchant ID and Terminal ID before using integrated payments.")
                    .build();
        }
        return null;
    }

    private PaymentResponse validateCloudSettings(CompanySettings settings) {
        if (isBlank(settings.getPhonepeMerchantId())
                || isBlank(settings.getPhonepeTerminalId())
                || isBlank(settings.getPhonepeSaltKey())
                || settings.getPhonepeSaltIndex() <= 0) {
            return PaymentResponse.builder()
                    .success(false)
                    .message("PhonePe settings are incomplete. Configure Merchant ID, Terminal ID, Salt Key, and Salt Index before using integrated Card/UPI.")
                    .build();
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    @Override
    public boolean cancelTransaction(String transactionId) {
        return false;
    }
}
