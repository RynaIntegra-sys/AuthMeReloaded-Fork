package fr.xephi.authme.security.crypts;

import fr.xephi.authme.security.crypts.description.HasSalt;
import fr.xephi.authme.security.crypts.description.Recommendation;
import fr.xephi.authme.security.crypts.description.SaltType;
import fr.xephi.authme.security.crypts.description.Usage;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Arrays;

@Recommendation(Usage.RECOMMENDED)
@HasSalt(value = SaltType.TEXT, length = 16)
// Note: Argon2 is actually a salted algorithm but salt generation is handled internally
// and isn't exposed to the outside, so we treat it as an unsalted implementation
public class Argon2 extends UnsaltedMethod {

    private static final int ITERATIONS = 2;
    private static final int MEMORY_KB = 65536;
    private static final int PARALLELISM = 1;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;
    private static final int MIN_MEMORY_KB = 8192;
    private static final int MAX_MEMORY_KB = 131072;
    private static final int MAX_ITERATIONS = 10;
    private static final int MAX_PARALLELISM = 4;
    private static final int MIN_SALT_BYTES = 8;
    private static final int MAX_SALT_BYTES = 64;
    private static final int MIN_HASH_BYTES = 16;
    private static final int MAX_HASH_BYTES = 64;

    private final SecureRandom random = new SecureRandom();

    @Override
    public String computeHash(String password) {
        byte[] salt = new byte[SALT_BYTES];
        byte[] hash = null;
        try {
            random.nextBytes(salt);
            hash = derive(password, salt, ITERATIONS, MEMORY_KB, PARALLELISM, HASH_BYTES);
            Base64.Encoder enc = Base64.getEncoder().withoutPadding();
            return "$argon2i$v=19$m=" + MEMORY_KB + ",t=" + ITERATIONS + ",p=" + PARALLELISM
                + "$" + enc.encodeToString(salt)
                + "$" + enc.encodeToString(hash);
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (hash != null) Arrays.fill(hash, (byte) 0);
        }
    }

    @Override
    public boolean comparePassword(String password, HashedPassword hashedPassword, String name) {
        String encoded = hashedPassword.getHash();
        if (encoded == null || encoded.length() > 256) {
            return false;
        }
        String[] parts = encoded.split("\\$", -1);
        if (parts.length != 6 || !parts[0].isEmpty() || !"argon2i".equals(parts[1])
            || !"v=19".equals(parts[2])) {
            return false;
        }

        byte[] salt = null;
        byte[] expected = null;
        byte[] computed = null;
        try {
            int[] params = parseParams(parts[3]);
            salt = decodeNoPadding(parts[4]);
            expected = decodeNoPadding(parts[5]);
            if (!hasSafeParameters(params[0], params[1], params[2], salt.length, expected.length)) {
                return false;
            }
            computed = derive(password, salt, params[1], params[0], params[2], expected.length);
            return MessageDigest.isEqual(computed, expected);
        } catch (IllegalArgumentException e) {
            return false;
        } finally {
            if (salt != null) Arrays.fill(salt, (byte) 0);
            if (expected != null) Arrays.fill(expected, (byte) 0);
            if (computed != null) Arrays.fill(computed, (byte) 0);
        }
    }

    static boolean hasSafeParameters(int memoryKb, int iterations, int parallelism, int saltLength, int hashLength) {
        return memoryKb >= Math.max(MIN_MEMORY_KB, 8 * parallelism) && memoryKb <= MAX_MEMORY_KB
            && iterations >= 1 && iterations <= MAX_ITERATIONS
            && parallelism >= 1 && parallelism <= MAX_PARALLELISM
            && saltLength >= MIN_SALT_BYTES && saltLength <= MAX_SALT_BYTES
            && hashLength >= MIN_HASH_BYTES && hashLength <= MAX_HASH_BYTES;
    }

    private static byte[] derive(String password, byte[] salt, int iterations, int memoryKb, int parallelism,
                                 int hashLen) {
        try (Argon2OperationLimiter.Permit ignored = Argon2OperationLimiter.acquireShared()) {
            char[] passwordChars = password.toCharArray();
            try {
                Argon2Parameters params = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_i)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(iterations)
                    .withMemoryAsKB(memoryKb)
                    .withParallelism(parallelism)
                    .withSalt(salt)
                    .build();
                Argon2BytesGenerator generator = new Argon2BytesGenerator();
                generator.init(params);
                byte[] result = new byte[hashLen];
                generator.generateBytes(passwordChars, result);
                return result;
            } finally {
                Arrays.fill(passwordChars, '\0');
            }
        }
    }

    /** Parses the PHC parameter tuple and rejects duplicates, unknown values and non-canonical numbers. */
    private static int[] parseParams(String paramStr) {
        int[] result = new int[3];
        boolean[] seen = new boolean[3];
        for (String kv : paramStr.split(",", -1)) {
            String[] pair = kv.split("=", -1);
            if (pair.length != 2 || !pair[1].matches("[1-9][0-9]*")) {
                throw new IllegalArgumentException("Invalid Argon2 parameters");
            }
            int index;
            switch (pair[0]) {
                case "m": index = 0; break;
                case "t": index = 1; break;
                case "p": index = 2; break;
                default: throw new IllegalArgumentException("Unknown Argon2 parameter");
            }
            if (seen[index]) {
                throw new IllegalArgumentException("Duplicate Argon2 parameter");
            }
            seen[index] = true;
            result[index] = Integer.parseInt(pair[1]);
        }
        if (!seen[0] || !seen[1] || !seen[2]) {
            throw new IllegalArgumentException("Missing Argon2 parameter");
        }
        return result;
    }

    /** Decodes canonical unpadded PHC Base64. */
    private static byte[] decodeNoPadding(String value) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Empty Argon2 field");
        }
        byte[] decoded = Base64.getDecoder().decode(value);
        if (!Base64.getEncoder().withoutPadding().encodeToString(decoded).equals(value)) {
            Arrays.fill(decoded, (byte) 0);
            throw new IllegalArgumentException("Non-canonical Argon2 Base64 field");
        }
        return decoded;
    }

}
