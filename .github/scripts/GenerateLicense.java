import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.nio.file.Files;
import java.nio.file.Path;

public class GenerateLicense {
    public static void main(String[] args) throws Exception {
        if (args.length < 6) {
            System.err.println("Usage: java GenerateLicense.java <PharmacyName> <MachineID> <ValidityDays> <Plan> <Users> <PrivateKeyBase64>");
            System.exit(1);
        }

        String pharmacyName = args[0];
        String hardwareFingerprint = args[1];
        int validityDays = Integer.parseInt(args[2]);
        String licenseType = args[3];
        int maxUsers = Integer.parseInt(args[4]);
        String privateKeyValue = args[5];

        LocalDate expiryDate = LocalDate.now().plusDays(validityDays);
        String payload = pharmacyName + "|" + hardwareFingerprint + "|" +
                expiryDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + "|" +
                licenseType + "|" + maxUsers;

        byte[] privateBytes = Base64.getDecoder().decode(privateKeyValue);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(privateBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PrivateKey privateKey = keyFactory.generatePrivate(keySpec);

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(privateKey);
        sig.update(payload.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(sig.sign());

        String combined = payload + "|SIG|" + signature;
        String licenseKey = Base64.getEncoder().encodeToString(combined.getBytes(StandardCharsets.UTF_8));

        System.out.println("--- GENERATED LICENSE KEY ---");
        System.out.println(licenseKey);
        
        Files.writeString(Path.of("license_key.txt"), licenseKey);
    }
}
