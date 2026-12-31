package fr.xephi.authme.premium;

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
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client for Mojang's {@code hasJoined} session endpoint.
 */
public class MojangSessionClient {

    private static final String HAS_JOINED_URL = "https://sessionserver.mojang.com/session/minecraft/hasJoined";
    private static final Pattern UUID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");
    private static final int MAX_RESPONSE_CHARS = 64 * 1024;

    private final Consumer<String> warningLogger;

    public MojangSessionClient(Consumer<String> warningLogger) {
        this.warningLogger = warningLogger;
    }

    /**
     * Checks that the player has joined the server with the given server id.
     *
     * @param username the player name
     * @param serverId the server id derived from the login handshake
     * @return the Mojang UUID on a valid session, or empty on any failure
     */
    public Optional<UUID> hasJoined(String username, String serverId) {
        HttpURLConnection connection = null;
        try {
            String query = "?username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&serverId=" + URLEncoder.encode(serverId, StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(HAS_JOINED_URL + query).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setUseCaches(false);
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_NO_CONTENT || code == HttpURLConnection.HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            if (code != HttpURLConnection.HTTP_OK) {
                warningLogger.accept("Mojang hasJoined returned " + code + " for '" + username + "'");
                return Optional.empty();
            }
            if (connection.getContentLengthLong() > MAX_RESPONSE_CHARS) {
                throw new IOException("Mojang session response exceeds the allowed size limit");
            }
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                return parseUuid(readBody(reader), username);
            }
        } catch (IOException e) {
            warningLogger.accept("Failed to contact Mojang session server for '" + username + "': " + e.getMessage());
            return Optional.empty();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private Optional<UUID> parseUuid(String body, String username) {
        Matcher matcher = UUID_PATTERN.matcher(body);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String raw = matcher.group(1);
        String dashed = raw.substring(0, 8) + "-" + raw.substring(8, 12) + "-"
            + raw.substring(12, 16) + "-" + raw.substring(16, 20) + "-" + raw.substring(20);
        try {
            return Optional.of(UUID.fromString(dashed));
        } catch (IllegalArgumentException e) {
            warningLogger.accept("Mojang returned an unparseable UUID for '" + username + "': " + raw);
            return Optional.empty();
        }
    }

    static String readBody(Reader reader) throws IOException {
        StringBuilder builder = new StringBuilder();
        char[] buffer = new char[2048];
        int read;
        while ((read = reader.read(buffer)) != -1) {
            if (read > MAX_RESPONSE_CHARS - builder.length()) {
                throw new IOException("Mojang session response exceeds the allowed size limit");
            }
            builder.append(buffer, 0, read);
        }
        return builder.toString();
    }
}
