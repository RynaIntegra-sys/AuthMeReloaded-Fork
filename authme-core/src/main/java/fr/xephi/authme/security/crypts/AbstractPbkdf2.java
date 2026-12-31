package fr.xephi.authme.security.crypts;

import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.SecuritySettings;
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.params.KeyParameter;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

public abstract class AbstractPbkdf2 extends HexSaltedMethod {

    protected static final int MAX_ITERATIONS = 2_000_000;
    protected final int numberOfRounds;

    protected AbstractPbkdf2(Settings settings, int defaultRounds) {
        int configured = settings.getProperty(SecuritySettings.PBKDF2_NUMBER_OF_ROUNDS);
        this.numberOfRounds = configured > 0 ? Math.min(configured, MAX_ITERATIONS) : defaultRounds;
    }

    protected static boolean isValidIterationCount(int iterations) {
        return iterations > 0 && iterations <= MAX_ITERATIONS;
    }

    protected byte[] deriveKey(String password, byte[] saltBytes, int iterations, int keyLength) {
        PKCS5S2ParametersGenerator gen = new PKCS5S2ParametersGenerator(new SHA256Digest());
        byte[] passwordBytes = password.getBytes(StandardCharsets.UTF_8);
        try {
            gen.init(passwordBytes, saltBytes, iterations);
            return ((KeyParameter) gen.generateDerivedMacParameters(keyLength * 8)).getKey();
        } finally {
            java.util.Arrays.fill(passwordBytes, (byte) 0);
            java.util.Arrays.fill(saltBytes, (byte) 0);
        }
    }

    protected boolean verifyKey(String password, byte[] saltBytes, int iterations, byte[] expectedKey) {
        if (!isValidIterationCount(iterations) || (expectedKey.length != 32 && expectedKey.length != 64)) {
            java.util.Arrays.fill(saltBytes, (byte) 0);
            return false;
        }
        byte[] computed = deriveKey(password, saltBytes, iterations, expectedKey.length);
        try {
            return MessageDigest.isEqual(computed, expectedKey);
        } finally {
            java.util.Arrays.fill(computed, (byte) 0);
            java.util.Arrays.fill(saltBytes, (byte) 0);
        }
    }
}
