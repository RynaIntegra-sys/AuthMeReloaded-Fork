package fr.xephi.authme.settings.properties;

import ch.jalu.configme.Comment;
import ch.jalu.configme.SettingsHolder;
import ch.jalu.configme.properties.Property;

import java.util.List;

import static ch.jalu.configme.properties.PropertyInitializer.newListProperty;
import static ch.jalu.configme.properties.PropertyInitializer.newProperty;


public final class ProtectionSettings implements SettingsHolder {

    @Comment("Enable some servers protection (country based login, antibot)")
    public static final Property<Boolean> ENABLE_PROTECTION =
        newProperty("Protection.enableProtection", false);

    @Comment("Apply the protection also to registered usernames")
    public static final Property<Boolean> ENABLE_PROTECTION_REGISTERED =
        newProperty("Protection.enableProtectionRegistered", true);

    @Comment("Enable GeoIp database")
    public static final Property<Boolean> ENABLE_GEOIP =
        newProperty("Protection.geoIpDatabase.enabled", true);

    @Comment({"The MaxMind clientId used to download the GeoIp database,",
        "get one at https://www.maxmind.com/en/accounts/current/license-key",
        "The EssentialsX project has a very useful tutorial on how to generate",
        "the license key: https://github.com/EssentialsX/Wiki/blob/master/GeoIP.md"})
    public static final Property<String> MAXMIND_API_CLIENT_ID =
        newProperty("Protection.geoIpDatabase.clientId", "");

    @Comment("The MaxMind licenseKey used to download the GeoIp database.")
    public static final Property<String> MAXMIND_API_LICENSE_KEY =
        newProperty("Protection.geoIpDatabase.licenseKey", "");

    @Comment({
        "Countries allowed to join the server and register. For country codes, see",
        "https://dev.maxmind.com/geoip/legacy/codes/iso3166/",
        "Use \"LOCALHOST\" for local addresses.",
        "PLEASE USE QUOTES!"})
    public static final Property<List<String>> COUNTRIES_WHITELIST =
        newListProperty("Protection.countries", "US", "GB", "LOCALHOST");

    @Comment({
        "Countries not allowed to join the server and register",
        "PLEASE USE QUOTES!"})
    public static final Property<List<String>> COUNTRIES_BLACKLIST =
        newListProperty("Protection.countriesBlacklist", "A1");

    @Comment({"IP access control is independent of Protection.enableProtection.",
        "Enable the IP whitelist. When enabled, only matching addresses may connect."})
    public static final Property<Boolean> IP_WHITELIST_ENABLED =
        newProperty("Protection.ipAccessControl.whitelist.enabled", false);

    @Comment({"IP addresses or CIDR networks allowed to connect when the IP whitelist is enabled.",
        "Supports IPv4 and IPv6. Entries must be numeric; hostnames are not resolved."})
    public static final Property<List<String>> IP_WHITELIST_ENTRIES =
        newListProperty("Protection.ipAccessControl.whitelist.entries");

    @Comment({"IP addresses or CIDR networks denied at login.",
        "The blacklist takes precedence over the whitelist.",
        "Supports IPv4 and IPv6. Entries must be numeric; hostnames are not resolved."})
    public static final Property<List<String>> IP_BLACKLIST_ENTRIES =
        newListProperty("Protection.ipAccessControl.blacklist.entries");

    @Comment({"Temporary blacklist entries in the format address|expiry|reason.",
        "Expiry must be an ISO-8601 UTC instant, e.g. 2027-01-01T00:00:00Z. Reason is optional."})
    public static final Property<List<String>> IP_BLACKLIST_TEMPORARY_ENTRIES =
        newListProperty("Protection.ipAccessControl.blacklist.temporaryEntries");

    @Comment({"Paper/Purpur/Folia native whitelist integration: COMBINED requires both whitelists;",
        "REPLACE overrides only the native whitelist denial when the IP whitelist is enabled.",
        "At least one valid entry is required; otherwise the native whitelist stays active."})
    public static final Property<String> PAPER_WHITELIST_MODE =
        newProperty("Protection.ipAccessControl.paperWhitelistMode", "COMBINED");

    @Comment("Do we need to enable automatic antibot system?")
    public static final Property<Boolean> ENABLE_ANTIBOT =
        newProperty("Protection.enableAntiBot", true);

    @Comment("The interval in seconds")
    public static final Property<Integer> ANTIBOT_INTERVAL =
        newProperty("Protection.antiBotInterval", 5);

    @Comment({
        "Max number of players allowed to login in the interval",
        "before the AntiBot system is enabled automatically"})
    public static final Property<Integer> ANTIBOT_SENSIBILITY =
        newProperty("Protection.antiBotSensibility", 10);

    @Comment("Duration in minutes of the antibot automatic system")
    public static final Property<Integer> ANTIBOT_DURATION =
        newProperty("Protection.antiBotDuration", 10);

    @Comment("Delay in seconds before the antibot activation")
    public static final Property<Integer> ANTIBOT_DELAY =
        newProperty("Protection.antiBotDelay", 60);

    @Comment("Kicks the player that issued a command before the defined time after the join process")
    public static final Property<Integer> QUICK_COMMANDS_DENIED_BEFORE_MILLISECONDS =
        newProperty("Protection.quickCommands.denyCommandsBeforeMilliseconds", 1000);

    private ProtectionSettings() {
    }

}
