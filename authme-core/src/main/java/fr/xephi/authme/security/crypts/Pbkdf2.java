package fr.xephi.authme.security.crypts;

import com.google.common.primitives.Ints;
import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.security.crypts.description.Recommendation;
import fr.xephi.authme.security.crypts.description.Usage;
import fr.xephi.authme.settings.Settings;
import org.bouncycastle.util.encoders.Hex;

import javax.inject.Inject;

@Recommendation(Usage.RECOMMENDED)
public class Pbkdf2 extends AbstractPbkdf2 {

    private static final int DEFAULT_ROUNDS = 10_000;
    private final ConsoleLogger logger = ConsoleLoggerFactory.get(Pbkdf2.class);

    @Inject
    Pbkdf2(Settings settings) {
        super(settings, DEFAULT_ROUNDS);
    }

    @Override
    public String computeHash(String password, String salt, String name) {
        return "pbkdf2_sha256$" + numberOfRounds + "$" + salt + "$"
            + Hex.toHexString(deriveKey(password, salt.getBytes(), numberOfRounds, 64)).toUpperCase();
    }

    @Override
    public boolean comparePassword(String password, HashedPassword hashedPassword, String unusedName) {
        String encoded = hashedPassword.getHash();
        if (encoded == null || encoded.length() > 256) {
            return false;
        }
        String[] line = encoded.split("\\$", -1);
        if (line.length != 4 || !"pbkdf2_sha256".equals(line[0])
            || !line[3].matches("[0-9a-fA-F]{128}")) {
            return false;
        }
        Integer iterations = Ints.tryParse(line[1]);
        if (iterations == null || !isValidIterationCount(iterations)) {
            return false;
        }
        byte[] expectedKey = null;
        try {
            expectedKey = Hex.decode(line[3]);
            return verifyKey(password, line[2].getBytes(), iterations, expectedKey);
        } catch (IllegalArgumentException e) {
            return false;
        } finally {
            if (expectedKey != null) {
                java.util.Arrays.fill(expectedKey, (byte) 0);
            }
        }
    }

    @Override
    public int getSaltLength() {
        return 16;
    }

}
