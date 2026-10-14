package com.saitech.pos.util;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** Machine-bound AES-GCM protection for local configuration secrets. */
public final class SecretProtector {
    private SecretProtector() {}
    private static SecretKeySpec key() throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest((Constants.APP_NAME + ":owner-report:" + LicenseManager.getHardwareFingerprint()).getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(digest, "AES");
    }
    public static String encrypt(String value) throws Exception {
        if (value == null || value.isBlank()) return null;
        byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key(),new GCMParameterSpec(128,iv));
        byte[] encrypted=c.doFinal(value.getBytes(StandardCharsets.UTF_8)); byte[] all=new byte[iv.length+encrypted.length];
        System.arraycopy(iv,0,all,0,iv.length);System.arraycopy(encrypted,0,all,iv.length,encrypted.length);return Base64.getEncoder().encodeToString(all);
    }
    public static String decrypt(String value) throws Exception {
        if(value==null||value.isBlank())return "";byte[] all=Base64.getDecoder().decode(value);byte[] iv=java.util.Arrays.copyOf(all,12);byte[] data=java.util.Arrays.copyOfRange(all,12,all.length);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,iv));return new String(c.doFinal(data),StandardCharsets.UTF_8);
    }
}
