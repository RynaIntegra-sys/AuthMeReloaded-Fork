package fr.xephi.authme.security.totp;

import fr.xephi.authme.util.FilePermissions;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/** Encrypts stored TOTP seeds using AES-256-GCM and a private per-installation key. */
public final class TotpSecretEncryption {

    public static final String KEY_FILE_NAME = "totp-encryption.key";
    private static final String PREFIX = "enc:v1:";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final String AAD = "AuthMe:TOTP:v1";
    private static final int KEY_LENGTH = 32;
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKey key;
    private final SecureRandom secureRandom;

    private TotpSecretEncryption(byte[] keyBytes, SecureRandom secureRandom) {
        this.key = new SecretKeySpec(keyBytes, "AES");
        this.secureRandom = secureRandom;
    }

    /**
     * Loads the installation key or creates it once. Existing invalid keys are never replaced,
     * because doing so would make previously encrypted TOTP seeds unrecoverable.
     *
     * @param dataFolder plugin data directory
     * @return initialized encryption service
     * @throws IOException if the key cannot be safely created or loaded
     */
    public static TotpSecretEncryption loadOrCreate(File dataFolder) throws IOException {
        Path keyPath = new File(dataFolder, KEY_FILE_NAME).toPath();
        byte[] keyBytes;
        if (Files.exists(keyPath)) {
            if (!FilePermissions.restrictOwnerOnly(keyPath.toFile(), false)) {
                throw new IOException("Cannot secure TOTP encryption key file permissions: " + keyPath);
            }
            keyBytes = Files.readAllBytes(keyPath);
        } else {
            keyBytes = new byte[KEY_LENGTH];
            new SecureRandom().nextBytes(keyBytes);
            try {
                Files.createFile(keyPath);
            } catch (java.nio.file.FileAlreadyExistsException e) {
                Arrays.fill(keyBytes, (byte) 0);
                return loadOrCreate(dataFolder);
            }
            if (!FilePermissions.restrictOwnerOnly(keyPath.toFile(), false)) {
                Arrays.fill(keyBytes, (byte) 0);
                throw new IOException("Cannot secure TOTP encryption key file permissions: " + keyPath);
            }
            try {
                Files.write(keyPath, keyBytes, StandardOpenOption.WRITE);
            } catch (IOException e) {
                Arrays.fill(keyBytes, (byte) 0);
                throw e;
            }
        }

        if (keyBytes.length != KEY_LENGTH) {
            Arrays.fill(keyBytes, (byte) 0);
            throw new IOException("Invalid TOTP encryption key length; expected 32 bytes at " + keyPath);
        }
        TotpSecretEncryption encryption = new TotpSecretEncryption(keyBytes, new SecureRandom());
        Arrays.fill(keyBytes, (byte) 0);
        return encryption;
    }

    /** Encrypts a plaintext TOTP seed. Null and empty values remain unchanged. */
    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty() || isEncrypted(plaintext)) {
            return plaintext;
        }
        byte[] nonce = new byte[NONCE_LENGTH];
        secureRandom.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            cipher.updateAAD(AAD.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] plaintextBytes = plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] encrypted = null;
            byte[] payload = null;
            try {
                encrypted = cipher.doFinal(plaintextBytes);
                payload = new byte[nonce.length + encrypted.length];
                System.arraycopy(nonce, 0, payload, 0, nonce.length);
                System.arraycopy(encrypted, 0, payload, nonce.length, encrypted.length);
                return PREFIX + Base64.getEncoder().encodeToString(payload);
            } finally {
                Arrays.fill(plaintextBytes, (byte) 0);
                if (encrypted != null) {
                    Arrays.fill(encrypted, (byte) 0);
                }
                if (payload != null) {
                    Arrays.fill(payload, (byte) 0);
                }
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt TOTP secret", e);
        } finally {
            Arrays.fill(nonce, (byte) 0);
        }
    }

    /** Decrypts an encrypted seed, while allowing legacy plaintext values for migration. */
    public String decrypt(String storedValue) {
        if (storedValue == null || storedValue.isEmpty() || !isEncrypted(storedValue)) {
            return storedValue;
        }
        byte[] payload;
        try {
            payload = Base64.getDecoder().decode(storedValue.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Stored TOTP secret has invalid encrypted encoding", e);
        }
        if (payload.length < NONCE_LENGTH + 16) {
            Arrays.fill(payload, (byte) 0);
            throw new IllegalStateException("Stored TOTP secret is truncated");
        }
        byte[] nonce = Arrays.copyOfRange(payload, 0, NONCE_LENGTH);
        byte[] ciphertext = Arrays.copyOfRange(payload, NONCE_LENGTH, payload.length);
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            cipher.updateAAD(AAD.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] plaintext = cipher.doFinal(ciphertext);
            try {
                return new String(plaintext, java.nio.charset.StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot decrypt TOTP secret; verify the installation key file", e);
        } finally {
            Arrays.fill(payload, (byte) 0);
            Arrays.fill(nonce, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
        }
    }

    /** Returns whether a value uses this class's encrypted storage format. */
    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }
}
