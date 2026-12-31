package fr.xephi.authme.security.crypts;

import com.google.common.primitives.Ints;
import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.security.crypts.description.AsciiRestricted;
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.params.KeyParameter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

@AsciiRestricted
public class Pbkdf2Django extends HexSaltedMethod {

    private static final int DEFAULT_ITERATIONS = 24000;
    private static final int HASH_BYTES = 32;
    private final ConsoleLogger logger = ConsoleLoggerFactory.get(Pbkdf2Django.class);

    @Override
    public String computeHash(String password, String salt, String name) {
        byte[] saltBytes = salt.getBytes(StandardCharsets.US_ASCII);
        byte[] derived = derive(password, saltBytes, DEFAULT_ITERATIONS);
        try {
            return "pbkdf2_sha256$" + DEFAULT_ITERATIONS + "$" + salt + "$"
                + Base64.getEncoder().encodeToString(derived);
        } finally {
            java.util.Arrays.fill(derived, (byte) 0);
        }
    }

    @Override
    public boolean comparePassword(String password, HashedPassword hashedPassword, String unusedName) {
        String encoded = hashedPassword.getHash();
        if (encoded == null || encoded.length() > 256) {
            return false;
        }
        String[] line = encoded.split("\\$", -1);
        if (line.length != 4 || !"pbkdf2_sha256".equals(line[0])) {
            return false;
        }
        Integer iterations = Ints.tryParse(line[1]);
        if (iterations == null || iterations < 1 || iterations > AbstractPbkdf2.MAX_ITERATIONS
            || !line[2].matches("[A-Za-z0-9]{12}")) {
            return false;
        }
        byte[] expected = null;
        byte[] computed = null;
        try {
            expected = Base64.getDecoder().decode(line[3]);
            if (expected.length != HASH_BYTES) {
                return false;
            }
            computed = derive(password, line[2].getBytes(StandardCharsets.US_ASCII), iterations);
            return MessageDigest.isEqual(computed, expected);
        } catch (IllegalArgumentException e) {
            return false;
        } finally {
            if (expected != null) java.util.Arrays.fill(expected, (byte) 0);
            if (computed != null) java.util.Arrays.fill(computed, (byte) 0);
        }
    }

    @Override
    public int getSaltLength() {
        return 12;
    }

    private static byte[] derive(String password, byte[] saltBytes, int iterations) {
        PKCS5S2ParametersGenerator gen = new PKCS5S2ParametersGenerator(new SHA256Digest());
        byte[] passwordBytes = password.getBytes(StandardCharsets.US_ASCII);
        try {
            gen.init(passwordBytes, saltBytes, iterations);
            return ((KeyParameter) gen.generateDerivedMacParameters(HASH_BYTES * 8)).getKey();
        } finally {
            java.util.Arrays.fill(passwordBytes, (byte) 0);
            java.util.Arrays.fill(saltBytes, (byte) 0);
        }
    }
}
