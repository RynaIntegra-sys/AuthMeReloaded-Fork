package fr.xephi.authme.command.executable.authme;

import fr.xephi.authme.command.ExecutableCommand;
import fr.xephi.authme.premium.ipaccess.IpAddressMatcher;
import fr.xephi.authme.service.ValidationService;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.ProtectionSettings;
import org.bukkit.command.CommandSender;

import javax.inject.Inject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Manages AuthMe's IP whitelist and blacklist at runtime. */
public class IpAccessCommand implements ExecutableCommand {

    /** Number of arguments required by the remove action. */
    private static final int REMOVE_ARGUMENT_COUNT = 3;

    @Inject
    private Settings settings;

    @Inject
    private ValidationService validationService;

    @Override
    public void executeCommand(CommandSender sender, List<String> arguments) {
        if (arguments.size() < 2) {
            sendUsage(sender);
            return;
        }

        String action = arguments.get(0).toLowerCase(Locale.ROOT);
        String list = arguments.get(1).toLowerCase(Locale.ROOT);
        if (!list.equals("whitelist") && !list.equals("blacklist")) {
            sendUsage(sender);
            return;
        }

        if (action.equals("enable") || action.equals("disable")) {
            if (!list.equals("whitelist") || arguments.size() != 2) {
                sendUsage(sender);
                return;
            }
            if (action.equals("enable") && !hasValidWhitelistEntries(getEntries("whitelist"))) {
                sender.sendMessage("Cannot enable an empty or invalid IP whitelist. "
                    + "Add at least one valid IP address or CIDR range first.");
                return;
            }
            settings.setProperty(ProtectionSettings.IP_WHITELIST_ENABLED, action.equals("enable"));
            saveAndReload(sender, "IP whitelist " + (action.equals("enable") ? "enabled" : "disabled") + ".");
            return;
        }

        if (action.equals("list")) {
            if (arguments.size() != 2) {
                sendUsage(sender);
                return;
            }
            List<String> entries = getEntries(list);
            sender.sendMessage("IP " + list + " (" + entries.size() + " entries): "
                + (entries.isEmpty() ? "empty" : String.join(", ", entries)));
            if (list.equals("blacklist")) {
                List<String> temporaryEntries = settings.getProperty(ProtectionSettings.IP_BLACKLIST_TEMPORARY_ENTRIES);
                if (temporaryEntries != null && !temporaryEntries.isEmpty()) {
                    sender.sendMessage("Temporary IP blacklist entries: " + String.join(", ", temporaryEntries));
                }
            }
            if (list.equals("whitelist")) {
                sender.sendMessage("IP whitelist is "
                    + (settings.getProperty(ProtectionSettings.IP_WHITELIST_ENABLED) ? "enabled" : "disabled") + ".");
            }
            return;
        }

        if ((!action.equals("add") && !action.equals("remove")) || arguments.size() != 3) {
            sendUsage(sender);
            return;
        }

        String address = arguments.get(2).trim();
        final IpAddressMatcher requestedMatcher;
        try {
            requestedMatcher = IpAddressMatcher.parse(address);
        } catch (IllegalArgumentException e) {
            sender.sendMessage("Invalid IP address or CIDR range: " + address);
            return;
        }

        List<String> entries = new ArrayList<>(getEntries(list));
        boolean changed = false;
        if (action.equals("add")) {
            for (String entry : entries) {
                try {
                    if (requestedMatcher.equals(IpAddressMatcher.parse(entry))) {
                        sender.sendMessage("That IP address or network already exists in the " + list + ".");
                        return;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Preserve unrelated invalid configuration entries; the policy loader reports them on reload.
                }
            }
            entries.add(requestedMatcher.toString());
            changed = true;
        } else {
            for (int i = 0; i < entries.size(); i++) {
                try {
                    if (requestedMatcher.equals(IpAddressMatcher.parse(entries.get(i)))) {
                        entries.remove(i);
                        changed = true;
                        break;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Invalid existing entries cannot match a valid requested address.
                }
            }
            if (changed && list.equals("whitelist")
                && settings.getProperty(ProtectionSettings.IP_WHITELIST_ENABLED)
                && !hasValidWhitelistEntries(entries)) {
                sender.sendMessage("Cannot remove the last valid entry while the IP whitelist is enabled. "
                    + "Disable it first.");
                return;
            }
        }

        if (!changed) {
            sender.sendMessage("That IP entry was not found.");
            return;
        }

        if (list.equals("whitelist")) {
            settings.setProperty(ProtectionSettings.IP_WHITELIST_ENTRIES, entries);
        } else {
            settings.setProperty(ProtectionSettings.IP_BLACKLIST_ENTRIES, entries);
        }
        saveAndReload(sender, "IP " + list + " entry " + (action.equals("add") ? "added: " : "removed: ")
            + requestedMatcher);
    }

    /**
     * Returns context-sensitive tab completions for the IP access-control
     * command.
     *
     * @param arguments arguments following the ipaccess label, including the
     *                  current partial argument
     * @return matching command arguments
     */
    public List<String> getTabCompletions(final List<String> arguments) {
        if (arguments.isEmpty()) {
            return Collections.emptyList();
        }

        final String action = arguments.get(0).toLowerCase(Locale.ROOT);
        if (arguments.size() == 1) {
            List<String> actions = List.of(
                "add", "remove", "list", "enable", "disable");
            return filterCompletions(actions, arguments.get(0));
        }

        if (arguments.size() == 2) {
            List<String> lists;
            if (action.equals("enable") || action.equals("disable")) {
                lists = Collections.singletonList("whitelist");
            } else if (action.equals("add") || action.equals("remove")
                || action.equals("list")) {
                lists = List.of("whitelist", "blacklist");
            } else {
                return Collections.emptyList();
            }
            return filterCompletions(lists, arguments.get(1));
        }

        if (arguments.size() == REMOVE_ARGUMENT_COUNT
            && action.equals("remove")) {
            String list = arguments.get(1).toLowerCase(Locale.ROOT);
            if (!list.equals("whitelist") && !list.equals("blacklist")) {
                return Collections.emptyList();
            }
            return filterCompletions(getEntries(list), arguments.get(2));
        }

        return Collections.emptyList();
    }

    private static List<String> filterCompletions(final List<String> candidates,
                                                  final String input) {
        String prefix = input.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    private boolean hasValidWhitelistEntries(List<String> entries) {
        for (String entry : entries) {
            try {
                IpAddressMatcher.parse(entry);
                return true;
            } catch (IllegalArgumentException ignored) {
                // Invalid configuration entries do not make the whitelist safe to enable.
            }
        }
        return false;
    }

    private List<String> getEntries(String list) {
        List<String> entries = list.equals("whitelist")
            ? settings.getProperty(ProtectionSettings.IP_WHITELIST_ENTRIES)
            : settings.getProperty(ProtectionSettings.IP_BLACKLIST_ENTRIES);
        return entries == null ? Collections.emptyList() : entries;
    }

    private void saveAndReload(CommandSender sender, String message) {
        settings.save();
        validationService.reload();
        sender.sendMessage(message);
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage("Usage: /authme ipaccess <add|remove|list|enable|disable> <whitelist|blacklist> [IP/CIDR]");
        sender.sendMessage("enable/disable apply only to the whitelist; add/remove/list apply to either list.");
    }
}
