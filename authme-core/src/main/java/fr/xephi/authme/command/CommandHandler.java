package fr.xephi.authme.command;

import ch.jalu.injector.factory.Factory;
import fr.xephi.authme.command.executable.authme.ConverterCommand;
import fr.xephi.authme.command.executable.authme.IpAccessCommand;
import fr.xephi.authme.command.executable.authme.debug.DebugCommand;
import fr.xephi.authme.command.help.HelpProvider;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.message.Messages;
import fr.xephi.authme.permission.PermissionsManager;
import fr.xephi.authme.util.StringUtils;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import javax.inject.Inject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The AuthMe command handler, responsible for invoking the correct {@link ExecutableCommand} based on incoming
 * command labels or for displaying a help message for unknown command labels.
 */
public class CommandHandler {

    /**
     * The threshold for suggesting a similar command. If the difference is below this value, we will
     * ask the player whether he meant the similar command.
     */
    private static final double SUGGEST_COMMAND_THRESHOLD = 0.75;

    private final CommandMapper commandMapper;
    private final PermissionsManager permissionsManager;
    private final Messages messages;
    private final HelpProvider helpProvider;

    /**
     * Map with ExecutableCommand children. The key is the type of the value.
     */
    private Map<Class<? extends ExecutableCommand>, ExecutableCommand> commands = new HashMap<>();

    @Inject
    CommandHandler(Factory<ExecutableCommand> commandFactory, CommandMapper commandMapper,
                   PermissionsManager permissionsManager, Messages messages, HelpProvider helpProvider) {
        this.commandMapper = commandMapper;
        this.permissionsManager = permissionsManager;
        this.messages = messages;
        this.helpProvider = helpProvider;
        initializeCommands(commandFactory, commandMapper.getCommandClasses());
    }

    /**
     * Map a command that was invoked to the proper {@link CommandDescription} or return a useful error
     * message upon failure.
     *
     * @param sender             The command sender.
     * @param bukkitCommandLabel The command label (Bukkit).
     * @param bukkitArgs         The command arguments (Bukkit).
     *
     * @return True if the command was executed, false otherwise.
     */
    public boolean processCommand(CommandSender sender, String bukkitCommandLabel, String[] bukkitArgs) {
        // Add the Bukkit command label to the front so we get a list like [authme, register, bobby, mysecret]
        List<String> parts = skipEmptyArguments(bukkitArgs);
        parts.add(0, bukkitCommandLabel);

        return processCommand(sender, parts);
    }

    /**
     * Returns permission-aware, argument-aware completions for registered commands.
     *
     * @param sender the command sender
     * @param commandLabel the root Bukkit command label
     * @param arguments command arguments, including the current partial argument
     * @return matching suggestions, or null when this handler does not own the command
     */
    public List<String> tabComplete(final CommandSender sender,
                                    final String commandLabel,
                                    final String[] arguments) {
        CommandDescription base = commandMapper.getBaseCommandDescription(commandLabel);
        if (base == null) {
            return null;
        }
        if (!permissionsManager.hasPermission(sender, base.getPermission())) {
            return Collections.emptyList();
        }

        if (arguments.length == 0) {
            return Collections.emptyList();
        }

        if (arguments.length == 1) {
            return filterCompletions(getPermittedChildLabels(sender, base), arguments[0]);
        }

        CommandDescription child = findPermittedChild(sender, base, arguments[0]);
        if (child == null) {
            return Collections.emptyList();
        }

        List<String> commandArguments = Arrays.asList(arguments).subList(1, arguments.length);
        if (child.getExecutableCommand() == IpAccessCommand.class) {
            IpAccessCommand ipAccessCommand = (IpAccessCommand) commands.get(IpAccessCommand.class);
            return ipAccessCommand == null ? Collections.emptyList()
                : ipAccessCommand.getTabCompletions(commandArguments);
        }

        int argumentIndex = commandArguments.size() - 1;
        if (child.getExecutableCommand() == DebugCommand.class && argumentIndex == 0) {
            DebugCommand debugCommand = (DebugCommand) commands.get(DebugCommand.class);
            return debugCommand == null ? Collections.emptyList()
                : filterCompletions(debugCommand.getTabCompletions(sender), commandArguments.get(0));
        }
        if (child.getExecutableCommand() == ConverterCommand.class && argumentIndex == 0) {
            ConverterCommand converterCommand = (ConverterCommand) commands.get(ConverterCommand.class);
            return converterCommand == null ? Collections.emptyList()
                : filterCompletions(converterCommand.getTabCompletions(), commandArguments.get(0));
        }
        if (argumentIndex < 0 || argumentIndex >= child.getArguments().size()) {
            return Collections.emptyList();
        }
        String partial = commandArguments.get(argumentIndex);
        return filterCompletions(getArgumentSuggestions(child.getArguments().get(argumentIndex), partial),
            partial);
    }

    /**
     * Returns completions for a Brigadier input string.
     *
     * @param sender the command sender
     * @param parts command input split into its root label and arguments
     * @return matching suggestions
     */
    public List<String> tabComplete(final CommandSender sender,
                                    final List<String> parts) {
        if (parts.isEmpty()) {
            return Collections.emptyList();
        }
        String[] arguments = parts.subList(1, parts.size()).toArray(new String[0]);
        return tabComplete(sender, parts.get(0), arguments);
    }

    /**
     * Checks whether a sender may use a registered command.
     *
     * @param sender the command sender
     * @param command the command description
     * @return true if the sender has permission
     */
    public boolean hasPermission(CommandSender sender, CommandDescription command) {
        return permissionsManager.hasPermission(sender, command.getPermission());
    }

    private List<String> getPermittedChildLabels(CommandSender sender, CommandDescription base) {
        List<String> labels = new ArrayList<>();
        for (CommandDescription child : base.getChildren()) {
            if (permissionsManager.hasPermission(sender, child.getPermission())) {
                labels.addAll(child.getLabels());
            }
        }
        return labels;
    }

    private CommandDescription findPermittedChild(CommandSender sender, CommandDescription base, String label) {
        for (CommandDescription child : base.getChildren()) {
            if (child.hasLabel(label)
                && permissionsManager.hasPermission(sender, child.getPermission())) {
                return child;
            }
        }
        return null;
    }

    private static List<String> getArgumentSuggestions(CommandArgumentDescription argument, String partial) {
        String name = argument.getName().toLowerCase(Locale.ROOT);
        String description = argument.getDescription().toLowerCase(Locale.ROOT);
        if (name.equals("player") || name.equals("player/*")) {
            List<String> players = new ArrayList<>();
            if (name.equals("player/*")) {
                players.add("*");
            }
            if (description.contains("online")) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    players.add(player.getName());
                }
            } else if (partial.length() >= 3) {
                // Bukkit's offline-player index is the available non-blocking source for
                // previously known names; AuthMe's datasource does not expose name enumeration.
                for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
                    String playerName = player.getName();
                    if (playerName != null && playerName.toLowerCase(Locale.ROOT)
                        .startsWith(partial.toLowerCase(Locale.ROOT))) {
                        players.add(playerName);
                        if (players.size() >= 100) {
                            break;
                        }
                    }
                }
            }
            return players;
        }
        if (name.equals("options")) {
            return Collections.singletonList("force");
        }
        if (name.equals("mode")) {
            return Arrays.asList("on", "off");
        }
        return Collections.emptyList();
    }

    private static List<String> filterCompletions(final List<String> candidates,
                                                  final String input) {
        String prefix = input.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix) && !matches.contains(candidate)) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    /**
     * Processes a command represented as pre-split parts.
     *
     * @param sender the command sender
     * @param parts the command input split into label and arguments
     * @return true if the command was executed, false otherwise
     */
    public boolean processCommand(CommandSender sender, List<String> parts) {
        FoundCommandResult result = commandMapper.mapPartsToCommand(sender, parts);
        handleCommandResult(sender, result);
        return !FoundResultStatus.MISSING_BASE_COMMAND.equals(result.getResultStatus());
    }

    /**
     * Processes the given {@link FoundCommandResult} for the provided command sender.
     *
     * @param sender the command sender who executed the command
     * @param result the command mapping result
     */
    private void handleCommandResult(CommandSender sender, FoundCommandResult result) {
        switch (result.getResultStatus()) {
            case SUCCESS:
                executeCommand(sender, result);
                break;
            case MISSING_BASE_COMMAND:
                messages.send(sender, MessageKey.COMMAND_FAILED_TO_PARSE);
                break;
            case INCORRECT_ARGUMENTS:
                sendImproperArgumentsMessage(sender, result);
                break;
            case UNKNOWN_LABEL:
                sendUnknownCommandMessage(sender, result);
                break;
            case NO_PERMISSION:
                messages.send(sender, MessageKey.NO_PERMISSION);
                break;
            default:
                throw new IllegalStateException("Unknown result status '" + result.getResultStatus() + "'");
        }
    }

    /**
     * Initialize all required ExecutableCommand objects.
     *
     * @param commandFactory factory to create command objects
     * @param commandClasses the classes to instantiate
     */
    private void initializeCommands(Factory<ExecutableCommand> commandFactory,
                                    Set<Class<? extends ExecutableCommand>> commandClasses) {
        for (Class<? extends ExecutableCommand> clazz : commandClasses) {
            commands.put(clazz, commandFactory.newInstance(clazz));
        }
    }

    /**
     * Execute the command for the given command sender.
     *
     * @param sender The sender which initiated the command
     * @param result The mapped result
     */
    private void executeCommand(CommandSender sender, FoundCommandResult result) {
        ExecutableCommand executableCommand = commands.get(result.getCommandDescription().getExecutableCommand());
        List<String> arguments = result.getArguments();
        executableCommand.executeCommand(sender, arguments);
    }

    /**
     * Skip all entries of the given array that are simply whitespace.
     *
     * @param args The array to process
     * @return List of the items that are not empty
     */
    private static List<String> skipEmptyArguments(String[] args) {
        List<String> cleanArguments = new ArrayList<>();
        for (String argument : args) {
            if (!StringUtils.isBlank(argument)) {
                cleanArguments.add(argument);
            }
        }
        return cleanArguments;
    }

    /**
     * Show an "unknown command" message to the user and suggest an existing command if its similarity is within
     * the defined threshold.
     *
     * @param sender The command sender
     * @param result The command that was found during the mapping process
     */
    private void sendUnknownCommandMessage(CommandSender sender, FoundCommandResult result) {
        messages.send(sender, MessageKey.UNKNOWN_COMMAND);

        // Show a command suggestion if available and the difference isn't too big
        if (result.getDifference() <= SUGGEST_COMMAND_THRESHOLD && result.getCommandDescription() != null) {
            messages.send(sender, MessageKey.COMMAND_DID_YOU_MEAN,
                CommandUtils.constructCommandPath(result.getCommandDescription()));
        }

        messages.send(sender, MessageKey.COMMAND_SEE_HELP, result.getLabels().get(0) + " help");
    }

    private void sendImproperArgumentsMessage(CommandSender sender, FoundCommandResult result) {
        CommandDescription command = result.getCommandDescription();
        if (!permissionsManager.hasPermission(sender, command.getPermission())) {
            messages.send(sender, MessageKey.NO_PERMISSION);
            return;
        }

        ExecutableCommand executableCommand = commands.get(command.getExecutableCommand());
        MessageKey usageMessage = executableCommand.getArgumentsMismatchMessage();
        if (usageMessage == null) {
            showHelpForCommand(sender, result);
        } else {
            messages.send(sender, usageMessage);
        }
    }

    private void showHelpForCommand(CommandSender sender, FoundCommandResult result) {
        messages.send(sender, MessageKey.COMMAND_INCORRECT_ARGUMENTS);
        helpProvider.outputHelp(sender, result, HelpProvider.SHOW_ARGUMENTS);

        List<String> labels = result.getLabels();
        String childLabel = labels.size() >= 2 ? labels.get(1) : "";
        String cmdPath = childLabel.isEmpty() ? labels.get(0) + " help" : labels.get(0) + " help " + childLabel;
        messages.send(sender, MessageKey.COMMAND_DETAILED_HELP, cmdPath);
    }
}
