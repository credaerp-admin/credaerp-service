import com.saitech.pos.util.LicenseManager;

public class TestLicenseVerification {
    public static void main(String[] args) {
        String key = "QXJvZ3lhIFBoYXJtYWN5fGEzZmQ1YjZkYmQyZDEzYjIxOGMxNzZhMzQ5MzdhMjE5fDIwMjctMDQtMTJ8UFJFTUlVTXwxfFNJR3xFb0svT0RFV3ZVK21vbytWQW5DMG1zNG14eGg4QnNqQjQ4MEVsb0VpNGpqWVhXMFpRck9HM1E5SlljTlU1QzE4a2pEeXJQa2c2MXFRbEh4ODUweFMrd2dsMnA4NXcrQzBuaVRndVBCdEpLejZGRy9UTlhJS3U5ckVpL0ZLRHdTRW5Ba05jb21scXpxVFRzU3dwd0VBNzVUa0RuV3cyZnA1bmFZU3A0cWx5WDI2T2VObWNrOHF5VWRPSURiYngrUHVWQzFpbDN3UjhlY2Z6MW5pc1dyNmZnL1BKT1h5akRqQS9XTTVOYS9rZVE0elB3SVh4MmJqaCtwa0J5bjFkaFZxU2IrdUZZdEN6NmwvZmFuNm1PSGhQcm9VeGpUQVlveWp4Zi9oeVNVVWFFVU0zamRmK2MvcmExN0FqSlBtZVB2RTlNMDN2Yk1idHZBaURpK0xBNmxtcFE9PQ==";
        System.out.println("Expected fingerprint in key: a3fd5b6dbd2d13b218c176a34937a219");
        System.out.println("Actual machine fingerprint: " + LicenseManager.getHardwareFingerprint());
        Object result = LicenseManager.activateLicense(key);
        System.out.println("Activation result: " + (result != null ? "SUCCESS" : "FAILED"));
    }
}
