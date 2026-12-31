package fr.xephi.authme.security.crypts;

import fr.xephi.authme.security.crypts.description.HasSalt;
import fr.xephi.authme.security.crypts.description.Recommendation;
import fr.xephi.authme.security.crypts.description.SaltType;
import fr.xephi.authme.security.crypts.description.Usage;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.SecuritySettings;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.inject.Inject;

/**
 * Argon2id password hashing using the PHC string format.
 */
@Recommendation(Usage.RECOMMENDED)
@HasSalt(value = SaltType.TEXT, length = 16)
// The salt is embedded in the PHC string, so it is not stored in the separate salt column.
public class Argon2Id extends UnsaltedMethod {

    private final int iterations;
    private final int memoryKb;
    private final int parallelism;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;

    // Bound parameters parsed from database values to prevent attacker-controlled resource exhaustion.
    private static final int MIN_MEMORY_KB = 8192;
    private static final int MAX_MEMORY_KB = 131072;
    private static final int MAX_ITERATIONS = 10;
    private static final int MAX_PARALLELISM = 4;
    private static final int MIN_SALT_BYTES = 8;
    private static final int MAX_SALT_BYTES = 64;
    private static final int MIN_HASH_BYTES = 16;
    private static final int MAX_HASH_BYTES = 64;

    private final SecureRandom random = new SecureRandom();
    // Shared by all Argon2Id instances so the limit applies to the whole plugin, not each instance.

    @Inject
    public Argon2Id(Settings settings) {
        this(settings.getProperty(SecuritySettings.ARGON2_ITERATIONS),
            settings.getProperty(SecuritySettings.ARGON2_MEMORY_KB),
            settings.getProperty(SecuritySettings.ARGON2_PARALLELISM));
    }

    Argon2Id(int iterations, int memoryKb, int parallelism) {
        if (iterations < 1 || iterations > MAX_ITERATIONS) {
            throw new IllegalArgumentException("Argon2id iterations must be between 1 and " + MAX_ITERATIONS);
        }
        if (parallelism < 1 || parallelism > MAX_PARALLELISM) {
            throw new IllegalArgumentException("Argon2id parallelism must be between 1 and " + MAX_PARALLELISM);
        }
        if (memoryKb < MIN_MEMORY_KB || memoryKb > MAX_MEMORY_KB || memoryKb < 8 * parallelism) {
            throw new IllegalArgumentException("Argon2id memory must be between " + MIN_MEMORY_KB + " and "
                + MAX_MEMORY_KB + " KiB and at least 8 KiB per parallel lane");
        }
        this.iterations = iterations;
        this.memoryKb = memoryKb;
        this.parallelism = parallelism;
    }

    @Override
    public String computeHash(String password) {
        byte[] salt = new byte[SALT_BYTES];
        byte[] hash = null;
        try {
            random.nextBytes(salt);
            hash = derive(password, salt, iterations, memoryKb, parallelism, HASH_BYTES);
            Base64.Encoder encoder = Base64.getEncoder().withoutPadding();
            return "$argon2id$v=19$m=" + memoryKb + ",t=" + iterations + ",p=" + parallelism
                + "$" + encoder.encodeToString(salt)
                + "$" + encoder.encodeToString(hash);
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (hash != null) {
                Arrays.fill(hash, (byte) 0);
            }
        }
    }

    @Override
    public boolean comparePassword(String password, HashedPassword hashedPassword, String name) {
        ParsedHash parsed = parse(hashedPassword.getHash());
        if (parsed == null) {
            return false;
        }
        byte[] computed = null;
        try {
            computed = derive(password, parsed.salt, parsed.iterations, parsed.memoryKb,
                parsed.parallelism, parsed.hash.length);
            return MessageDigest.isEqual(computed, parsed.hash);
        } finally {
            if (computed != null) {
                Arrays.fill(computed, (byte) 0);
            }
            parsed.clear();
        }
    }

    @Override
    public boolean needsRehash(HashedPassword hashedPassword) {
        ParsedHash parsed = parse(hashedPassword.getHash());
        if (parsed == null) {
            return true;
        }
        try {
            return parsed.memoryKb < memoryKb || parsed.iterations < iterations
                || parsed.parallelism < parallelism || parsed.salt.length < SALT_BYTES
                || parsed.hash.length < HASH_BYTES;
        } finally {
            parsed.clear();
        }
    }

    private static byte[] derive(String password, byte[] salt, int iterations, int memoryKb, int parallelism,
                                 int hashLength) {
        try (Argon2OperationLimiter.Permit ignored = Argon2OperationLimiter.acquireShared()) {
            char[] passwordChars = password.toCharArray();
            try {
                Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(iterations)
                    .withMemoryAsKB(memoryKb)
                    .withParallelism(parallelism)
                    .withSalt(salt)
                    .build();
                Argon2BytesGenerator generator = new Argon2BytesGenerator();
                generator.init(parameters);
                byte[] result = new byte[hashLength];
                generator.generateBytes(passwordChars, result);
                return result;
            } finally {
                Arrays.fill(passwordChars, '\0');
            }
        }
    }

    /**
     * Parse a bounded Argon2id PHC string. Invalid or excessively expensive parameters are rejected.
     *
     * @param value the encoded hash
     * @return parsed hash data, or null if the value is malformed or outside supported limits
     */
    private static ParsedHash parse(String value) {
        if (value == null || value.length() > 256) {
            return null;
        }
        String[] parts = value.split("\\$", -1);
        if (parts.length != 6 || !parts[0].isEmpty() || !"argon2id".equals(parts[1])
            || !"v=19".equals(parts[2])) {
            return null;
        }

        byte[] salt = null;
        byte[] hash = null;
        boolean transferred = false;
        try {
            int memoryKb = 0;
            int iterations = 0;
            int parallelism = 0;
            boolean memorySet = false;
            boolean iterationsSet = false;
            boolean parallelismSet = false;
            for (String parameter : parts[3].split(",", -1)) {
                String[] pair = parameter.split("=", -1);
                if (pair.length != 2 || !pair[1].matches("[1-9][0-9]*")) {
                    return null;
                }
                int number = Integer.parseInt(pair[1]);
                switch (pair[0]) {
                    case "m":
                        if (memorySet) return null;
                        memoryKb = number;
                        memorySet = true;
                        break;
                    case "t":
                        if (iterationsSet) return null;
                        iterations = number;
                        iterationsSet = true;
                        break;
                    case "p":
                        if (parallelismSet) return null;
                        parallelism = number;
                        parallelismSet = true;
                        break;
                    default:
                        return null;
                }
            }
            if (!memorySet || !iterationsSet || !parallelismSet
                || parallelism < 1 || parallelism > MAX_PARALLELISM
                || memoryKb < Math.max(MIN_MEMORY_KB, 8 * parallelism) || memoryKb > MAX_MEMORY_KB
                || iterations < 1 || iterations > MAX_ITERATIONS) {
                return null;
            }

            salt = decodeCanonicalBase64(parts[4]);
            hash = decodeCanonicalBase64(parts[5]);
            if (salt.length < MIN_SALT_BYTES || salt.length > MAX_SALT_BYTES
                || hash.length < MIN_HASH_BYTES || hash.length > MAX_HASH_BYTES) {
                return null;
            }
            ParsedHash parsed = new ParsedHash(memoryKb, iterations, parallelism, salt, hash);
            transferred = true;
            return parsed;
        } catch (IllegalArgumentException e) {
            return null;
        } finally {
            if (!transferred) {
                if (salt != null) Arrays.fill(salt, (byte) 0);
                if (hash != null) Arrays.fill(hash, (byte) 0);
            }
        }
    }

    private static byte[] decodeCanonicalBase64(String value) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Empty Argon2id field");
        }
        byte[] decoded = Base64.getDecoder().decode(value);
        if (!Base64.getEncoder().withoutPadding().encodeToString(decoded).equals(value)) {
            Arrays.fill(decoded, (byte) 0);
            throw new IllegalArgumentException("Non-canonical Argon2id Base64 field");
        }
        return decoded;
    }

    private static final class ParsedHash {
        private final int memoryKb;
        private final int iterations;
        private final int parallelism;
        private final byte[] salt;
        private final byte[] hash;

        private ParsedHash(int memoryKb, int iterations, int parallelism, byte[] salt, byte[] hash) {
            this.memoryKb = memoryKb;
            this.iterations = iterations;
            this.parallelism = parallelism;
            this.salt = salt;
            this.hash = hash;
        }

        private void clear() {
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(hash, (byte) 0);
        }
    }
}
