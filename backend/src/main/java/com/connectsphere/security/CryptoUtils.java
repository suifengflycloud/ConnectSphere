package com.connectsphere.security;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Base64;

public final class CryptoUtils {

    private static final String AES_GCM = "AES/GCM/NoPadding";
    private static final String PBKDF2_ALGO = "PBKDF2WithHmacSHA256";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final int PBKDF2_ITERATIONS = 310_000;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private CryptoUtils() {
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        SECURE_RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static byte[] generateAes256Key() {
        return randomBytes(KEY_BITS / 8);
    }

    public static byte[] generateSalt() {
        return randomBytes(SALT_BYTES);
    }

    public static byte[] generateIv() {
        return randomBytes(GCM_IV_BYTES);
    }

    public static SecretKey deriveKeyFromPassphrase(String passphrase, byte[] salt) {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(PBKDF2_ALGO);
            KeySpec spec = new PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS);
            byte[] keyBytes = factory.generateSecret(spec).getEncoded();
            return new SecretKeySpec(keyBytes, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("密钥派生失败: " + e.getMessage(), e);
        }
    }

    public static String encryptWithRawKey(String plainText, byte[] rawKey) {
        try {
            byte[] iv = generateIv();
            Cipher cipher = Cipher.getInstance(AES_GCM);
            SecretKey key = new SecretKeySpec(rawKey, "AES");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherBytes.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherBytes, 0, combined, iv.length, cipherBytes.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("本地数据加密失败: " + e.getMessage(), e);
        }
    }

    public static String decryptWithRawKey(String encodedPayload, byte[] rawKey) {
        try {
            byte[] combined = Base64.getDecoder().decode(encodedPayload);
            if (combined.length <= GCM_IV_BYTES) {
                throw new IllegalArgumentException("加密数据格式损坏");
            }
            byte[] iv = new byte[GCM_IV_BYTES];
            byte[] cipherBytes = new byte[combined.length - GCM_IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_BYTES);
            System.arraycopy(combined, GCM_IV_BYTES, cipherBytes, 0, cipherBytes.length);

            Cipher cipher = Cipher.getInstance(AES_GCM);
            SecretKey key = new SecretKeySpec(rawKey, "AES");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(cipherBytes);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("本地数据解密失败: " + e.getMessage(), e);
        }
    }

    public static byte[] encryptWithPassphrase(String plainText, String passphrase, byte[] salt, byte[] iv) {
        try {
            SecretKey key = deriveKeyFromPassphrase(passphrase, salt);
            Cipher cipher = Cipher.getInstance(AES_GCM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("配置导出加密失败: " + e.getMessage(), e);
        }
    }

    public static String decryptWithPassphrase(byte[] cipherBytes, String passphrase, byte[] salt, byte[] iv) {
        try {
            SecretKey key = deriveKeyFromPassphrase(passphrase, salt);
            Cipher cipher = Cipher.getInstance(AES_GCM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(cipherBytes);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalArgumentException("配置文件解密失败，请检查导入密码是否正确或文件是否损坏");
        }
    }
}
