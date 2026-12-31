package fr.xephi.authme.security.totp;

import com.google.common.primitives.Ints;
import com.warrenstrange.googleauth.GoogleAuthenticator;
import com.warrenstrange.googleauth.GoogleAuthenticatorKey;
import com.warrenstrange.googleauth.GoogleAuthenticatorQRGenerator;
import com.warrenstrange.googleauth.IGoogleAuthenticator;
import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.initialization.HasCleanup;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.PluginSettings;
import org.bukkit.entity.Player;

import javax.inject.Inject;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static fr.xephi.authme.util.Utils.MILLIS_PER_MINUTE;

/**
 * Provides TOTP functions (wrapping a third-party TOTP implementation).
 */
public class TotpAuthenticator implements HasCleanup {

    private static final int CODE_RETENTION_MINUTES = 5;

    private final IGoogleAuthenticator authenticator;
    private final Settings settings;
    private final ConcurrentMap<String, Long> usedCodes = new ConcurrentHashMap<>();

    @Inject
    TotpAuthenticator(Settings settings) {
        this.authenticator = createGoogleAuthenticator();
        this.settings = settings;
    }

    /**
     * @return new Google Authenticator instance
     */
    protected IGoogleAuthenticator createGoogleAuthenticator() {
        return new GoogleAuthenticator();
    }

    public boolean checkCode(PlayerAuth auth, String totpCode) {
        return checkCode(auth.getNickname(), auth.getTotpKey(), totpCode);
    }

    /**
     * Returns whether the given input code matches for the provided TOTP key.
     *
     * @param playerName the player name
     * @param totpKey the key to check with
     * @param inputCode the input code to verify
     * @return true if code is valid, false otherwise
     */
    public boolean checkCode(String playerName, String totpKey, String inputCode) {
        String nameLower = playerName.toLowerCase(Locale.ROOT);
        Integer totpCode = Ints.tryParse(inputCode);
        if (totpCode == null) {
            return false;
        }
        String usedCodeKey = nameLower + '\0' + totpCode;
        if (usedCodes.containsKey(usedCodeKey) || !authenticator.authorize(totpKey, totpCode)) {
            return false;
        }
        // Authentication may run concurrently on async command threads. putIfAbsent makes
        // consuming a time-based code atomic, so only one request can accept the same code.
        return usedCodes.putIfAbsent(usedCodeKey, System.currentTimeMillis()) == null;
    }

    public TotpGenerationResult generateTotpKey(Player player) {
        GoogleAuthenticatorKey credentials = authenticator.createCredentials();
        // The otpauth label is "issuer:account", so the issuer must not contain a colon
        String issuer = settings.getProperty(PluginSettings.SERVER_NAME).replace(':', '-');
        String otpAuthUrl = GoogleAuthenticatorQRGenerator.getOtpAuthTotpURL(issuer, player.getName(), credentials);
        // Never send TOTP secrets to a third-party QR service. Return the otpauth URI so the
        // player can enter it manually or open it with a compatible authenticator app.
        return new TotpGenerationResult(credentials.getKey(), otpAuthUrl);
    }

    @Override
    public void performCleanup() {
        long threshold = System.currentTimeMillis() - CODE_RETENTION_MINUTES * MILLIS_PER_MINUTE;
        usedCodes.entrySet().removeIf(entry -> entry.getValue() < threshold);
    }

    public static final class TotpGenerationResult {
        private final String totpKey;
        private final String otpAuthUri;

        public TotpGenerationResult(String totpKey, String otpAuthUri) {
            this.totpKey = totpKey;
            this.otpAuthUri = otpAuthUri;
        }

        public String getTotpKey() {
            return totpKey;
        }

        public String getOtpAuthUri() {
            return otpAuthUri;
        }

        /**
         * @deprecated The value is an {@code otpauth://} URI, not a QR code URL.
         */
        @Deprecated
        public String getAuthenticatorQrCodeUrl() {
            return otpAuthUri;
        }
    }
}
