import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

public class TestDecode {
    private static final String RSA_PUBLIC_KEY = 
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAkkfC99qHyNZ/6b/Bex3+1fnE0Lj7AloT" +
        "82ZjvP3oPeIXUMY7iWKBVDfTx/anowszKOmhCDSmPv1YPTIjXluOyrXbxsvyDCmFrKiHLad0vGFO" +
        "JUwjC70Gf+lc5DOlsUWMOhauHIDiLiJRFNDVHiEjv/Xc2mpJK1/QP1ImCP4AtjqTrOP/H2zvRKkS" +
        "/hEB8x1JsBlKqaEsTGukjYaifdIvJv9ywjrvFOGYRsPp+pIbK6iAP1eKpv7g3Vbpk6x/2vxENacj" +
        "vnMUPerpDCkgsai4X3bx4QrRcyJQm/H3d/gYtGIV8N+42W7N3+MFt/g14/F5yTVRoowOcDsUAiSG" +
        "1S2AIwIDAQAB";

    public static void main(String[] args) {
        String licenseKey = "QXJvZ3lhIFBoYXJtYWN5fGEzZmQ1YjZkYmQyZDEzYjIxOGMxNzZhMzQ5MzdhMjE5fDIwMjctMDQtMTJ8UFJFTUlVTXwxfFNJR3xFb0svT0RFV3ZVK21vbytWQW5DMG1zNG14eGg4QnNqQjQ4MEVsb0VpNGpqWVhXMFpRck9HM1E5SlljTlU1QzE4a2pEeXJQa2c2MXFRbEh4ODUweFMrd2dsMnA4NXcrQzBuaVRndVBCdEpLejZGRy9UTlhJS3U5ckVpL0ZLRHdTRW5Ba05jb21scXpxVFRzU3dwd0VBNzVUa0RuV3cyZnA1bmFZU3A0cWx5WDI2T2VObWNrOHF5VWRPSURiYngrUHVWQzFpbDN3UjhlY2Z6MW5pc1dyNmZnL1BKT1h5akRqQS9XTTVOYS9rZVE0elB3SVh4MmJqaCtwa0J5bjFkaFZxU2IrdUZZdEN6NmwvZmFuNm1PSGhQcm9VeGpUQVlveWp4Zi9oeVNVVWFFVU0zamRmK2MvcmExN0FqSlBtZVB2RTlNMDN2Yk1idHZBaURpK0xBNmxtcFE9PQ==";
        try {
            String decoded = new String(Base64.getDecoder().decode(licenseKey), java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("Decoded base64: " + decoded);
            String[] parts = decoded.split("\\|SIG\\|");
            if (parts.length != 2) {
                System.out.println("Invalid split: " + parts.length);
                return;
            }
            String payload = parts[0];
            String providedSignature = parts[1];
            System.out.println("Payload: " + payload);
            System.out.println("Signature: " + providedSignature);

            byte[] publicBytes = Base64.getDecoder().decode(RSA_PUBLIC_KEY);
            X509EncodedKeySpec keySpec = new X509EncodedKeySpec(publicBytes);
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            PublicKey publicKey = keyFactory.generatePublic(keySpec);

            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(publicKey);
            sig.update(payload.getBytes(StandardCharsets.UTF_8));
            boolean ok = sig.verify(Base64.getDecoder().decode(providedSignature));
            System.out.println("Signature Match: " + ok);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
