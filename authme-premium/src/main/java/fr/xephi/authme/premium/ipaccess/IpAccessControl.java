package fr.xephi.authme.premium.ipaccess;

import java.net.InetAddress;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Immutable IP blacklist and optional whitelist policy. */
public final class IpAccessControl {

    private static final String BLACKLIST_MESSAGE = "This IP address is blacklisted.";
    private static final String WHITELIST_MESSAGE = "This IP address is not whitelisted.";
    private static final String UNRESOLVED_MESSAGE = "Unable to determine the connecting IP address.";

    private final boolean whitelistEnabled;
    private final List<IpAddressMatcher> whitelist;
    private final List<IpAddressMatcher> blacklist;
    private final List<TemporaryEntry> temporaryBlacklist;

    private IpAccessControl(boolean whitelistEnabled, List<IpAddressMatcher> whitelist,
                            List<IpAddressMatcher> blacklist, List<TemporaryEntry> temporaryBlacklist) {
        this.whitelistEnabled = whitelistEnabled;
        this.whitelist = List.copyOf(whitelist);
        this.blacklist = List.copyOf(blacklist);
        this.temporaryBlacklist = List.copyOf(temporaryBlacklist);
    }

    /** Builds a policy, ignoring invalid entries and reporting each one to the warning consumer. */
    public static IpAccessControl create(boolean whitelistEnabled, List<String> whitelistEntries,
                                         List<String> blacklistEntries, List<String> temporaryBlacklistEntries,
                                         Consumer<String> warningConsumer) {
        Consumer<String> warnings = warningConsumer == null ? ignored -> { } : warningConsumer;
        List<IpAddressMatcher> whitelist = parseMatchers(whitelistEntries, "whitelist", warnings);
        List<IpAddressMatcher> blacklist = parseMatchers(blacklistEntries, "blacklist", warnings);
        List<TemporaryEntry> temporaryEntries = parseTemporaryEntries(temporaryBlacklistEntries, warnings);
        return new IpAccessControl(whitelistEnabled, whitelist, blacklist, temporaryEntries);
    }

    /** Evaluates the policy at the supplied instant. */
    public Decision check(InetAddress address, Instant now) {
        if (address == null) {
            boolean hasActiveTemporaryEntry = temporaryBlacklist.stream()
                .anyMatch(entry -> entry.expiresAt.isAfter(now));
            if (whitelistEnabled || !blacklist.isEmpty() || hasActiveTemporaryEntry) {
                return Decision.deny(UNRESOLVED_MESSAGE);
            }
            return Decision.allow();
        }

        for (IpAddressMatcher matcher : blacklist) {
            if (matcher.matches(address)) {
                return Decision.deny(BLACKLIST_MESSAGE);
            }
        }
        for (TemporaryEntry entry : temporaryBlacklist) {
            if (entry.expiresAt.isAfter(now) && entry.matcher.matches(address)) {
                return Decision.deny(entry.reason.isBlank() ? BLACKLIST_MESSAGE : entry.reason);
            }
        }
        if (whitelistEnabled && whitelist.stream().noneMatch(matcher -> matcher.matches(address))) {
            return Decision.deny(WHITELIST_MESSAGE);
        }
        return Decision.allow();
    }

    public boolean isWhitelistEnabled() {
        return whitelistEnabled;
    }

    /** Returns whether at least one valid whitelist matcher was loaded. */
    public boolean hasWhitelistEntries() {
        return !whitelist.isEmpty();
    }

    private static List<IpAddressMatcher> parseMatchers(List<String> entries, String listName,
                                                         Consumer<String> warningConsumer) {
        List<IpAddressMatcher> matchers = new ArrayList<>();
        if (entries == null) {
            return matchers;
        }
        for (String entry : entries) {
            try {
                matchers.add(IpAddressMatcher.parse(entry));
            } catch (IllegalArgumentException e) {
                warningConsumer.accept("Ignoring invalid IP " + listName + " entry '" + entry + "': " + e.getMessage());
            }
        }
        return matchers;
    }

    private static List<TemporaryEntry> parseTemporaryEntries(List<String> entries, Consumer<String> warningConsumer) {
        List<TemporaryEntry> parsed = new ArrayList<>();
        if (entries == null) {
            return parsed;
        }
        for (String entry : entries) {
            String[] parts = entry == null ? new String[0] : entry.split("\\|", 3);
            if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
                warningConsumer.accept("Ignoring invalid temporary IP blacklist entry '" + entry
                    + "': expected address|expiry|reason");
                continue;
            }
            try {
                IpAddressMatcher matcher = IpAddressMatcher.parse(parts[0]);
                Instant expiry = Instant.parse(parts[1]);
                String reason = parts.length == 3 ? parts[2].trim() : "";
                parsed.add(new TemporaryEntry(matcher, expiry, reason));
            } catch (IllegalArgumentException | DateTimeParseException e) {
                warningConsumer.accept("Ignoring invalid temporary IP blacklist entry '" + entry + "': "
                    + e.getMessage());
            }
        }
        return parsed;
    }

    /** Result of an IP access-control check. */
    public static final class Decision {
        private final boolean allowed;
        private final String reason;

        private Decision(boolean allowed, String reason) {
            this.allowed = allowed;
            this.reason = reason;
        }

        public static Decision allow() {
            return new Decision(true, "");
        }

        public static Decision deny(String reason) {
            return new Decision(false, reason);
        }

        public boolean allowed() {
            return allowed;
        }

        public String reason() {
            return reason;
        }
    }

    private static final class TemporaryEntry {
        private final IpAddressMatcher matcher;
        private final Instant expiresAt;
        private final String reason;

        private TemporaryEntry(IpAddressMatcher matcher, Instant expiresAt, String reason) {
            this.matcher = matcher;
            this.expiresAt = expiresAt;
            this.reason = reason;
        }
    }
}
