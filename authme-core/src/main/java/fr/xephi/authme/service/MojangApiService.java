package fr.xephi.authme.service;

import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.util.UuidUtils;

import javax.inject.Inject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Centralized HTTP client for Mojang API calls used by the premium feature.
 */
public class MojangApiService {

    private static final String PROFILE_URL = "https://api.mojang.com/users/profiles/minecraft/";
    private static final Pattern UUID_PATTERN =
        Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");
    private static final int MAX_RESPONSE_CHARS = 64 * 1024;

    private final ConsoleLogger logger = ConsoleLoggerFactory.get(MojangApiService.class);

    @Inject
    MojangApiService() {
    }

    /**
     * Queries the Mojang API to resolve the online UUID for a given username.
     *
     * @param username the player name to look up
     * @return the Mojang online UUID, or empty if the account does not exist or an error occurred
     */
    public Optional<UUID> fetchUuidByName(String username) {
        if (username == null || !username.matches("[A-Za-z0-9_]{1,16}")) {
            return Optional.empty();
        }
        HttpURLConnection conn = null;
        try {
            conn = openGet(PROFILE_URL + URLEncoder.encode(username, StandardCharsets.UTF_8));
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NO_CONTENT || code == HttpURLConnection.HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            if (code == 429) {
                logger.warning("Mojang profile API rate-limited (429) for '" + username + "'; try again later");
                return Optional.empty();
            }
            if (code != HttpURLConnection.HTTP_OK) {
                logger.warning("Mojang profile API returned " + code + " for '" + username + "'");
                return Optional.empty();
            }
            if (conn.getContentLengthLong() > MAX_RESPONSE_CHARS) {
                throw new IOException("Mojang profile response exceeds the allowed size limit");
            }
            try (Reader reader = new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)) {
                return parseUuid(readBody(reader), username);
            }
        } catch (IOException e) {
            logger.warning("Failed to contact Mojang profile API for '" + username + "': " + e.getMessage());
            return Optional.empty();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private HttpURLConnection openGet(String urlStr) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        conn.setUseCaches(false);
        return conn;
    }

    private Optional<UUID> parseUuid(String body, String username) {
        Matcher matcher = UUID_PATTERN.matcher(body);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String raw = matcher.group(1);
        String dashed = raw.substring(0, 8) + "-" + raw.substring(8, 12) + "-"
            + raw.substring(12, 16) + "-" + raw.substring(16, 20) + "-" + raw.substring(20);
        UUID uuid = UuidUtils.parseUuidSafely(dashed);
        if (uuid == null) {
            logger.warning("Mojang returned an unparseable UUID for '" + username + "': " + raw);
        }
        return Optional.ofNullable(uuid);
    }

    static String readBody(Reader reader) throws IOException {
        StringBuilder builder = new StringBuilder();
        char[] buffer = new char[2048];
        int read;
        while ((read = reader.read(buffer)) != -1) {
            if (read > MAX_RESPONSE_CHARS - builder.length()) {
                throw new IOException("Mojang profile response exceeds the allowed size limit");
            }
            builder.append(buffer, 0, read);
        }
        return builder.toString();
    }
}
