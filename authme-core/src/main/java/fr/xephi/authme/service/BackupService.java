package fr.xephi.authme.service;

import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.datasource.DataSourceType;
import fr.xephi.authme.initialization.DataFolder;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.mail.EmailService;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.security.totp.TotpSecretEncryption;
import fr.xephi.authme.settings.properties.BackupSettings;
import fr.xephi.authme.settings.properties.DatabaseSettings;
import fr.xephi.authme.util.FileUtils;
import fr.xephi.authme.util.FilePermissions;
import org.bukkit.command.CommandSender;

import javax.inject.Inject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static fr.xephi.authme.util.Utils.logAndSendMessage;
import static fr.xephi.authme.util.Utils.logAndSendWarning;

/**
 * Performs a backup of the data source.
 */
public class BackupService {

    private final ConsoleLogger logger = ConsoleLoggerFactory.get(EmailService.class);

    private final File dataFolder;
    private final File backupFolder;
    private final Settings settings;


    /**
     * Constructor.
     *
     * @param dataFolder the data folder
     * @param settings the plugin settings
     */
    @Inject
    public BackupService(@DataFolder File dataFolder, Settings settings) {
        this.dataFolder = dataFolder;
        this.backupFolder = new File(dataFolder, "backups");
        this.settings = settings;
    }

    /**
     * Performs a backup for the given reason.
     *
     * @param cause backup reason
     */
    public void doBackup(BackupCause cause) {
        doBackup(cause, null);
    }

    /**
     * Performs a backup for the given reason.
     *
     * @param cause backup reason
     * @param sender the command sender (nullable)
     */
    public void doBackup(BackupCause cause, CommandSender sender) {
        if (!settings.getProperty(BackupSettings.ENABLED)) {
            // Print a warning if the backup was requested via command or by another plugin
            if (cause == BackupCause.COMMAND || cause == BackupCause.OTHER) {
                logAndSendWarning(sender,
                    "Can't perform a backup: disabled in configuration. Cause of the backup: " + cause.name());
            }
            return;
        } else if (BackupCause.START == cause && !settings.getProperty(BackupSettings.ON_SERVER_START)
                || BackupCause.STOP == cause && !settings.getProperty(BackupSettings.ON_SERVER_STOP)) {
            // Don't perform backup on start or stop if so configured
            return;
        }

        // Do backup and check return value!
        if (doBackup()) {
            logAndSendMessage(sender,
                "A backup has been performed successfully. Cause of the backup: " + cause.name());
        } else {
            logAndSendWarning(sender, "Error while performing a backup! Cause of the backup: " + cause.name());
        }
    }

    private boolean doBackup() {
        DataSourceType dataSourceType = settings.getProperty(DatabaseSettings.BACKEND);
        switch (dataSourceType) {
            case MYSQL:
                return performMySqlBackup();
            case SQLITE:
                String dbName = settings.getProperty(DatabaseSettings.MYSQL_DATABASE);
                return performFileBackup(dbName + ".db");
            default:
                logger.warning("Unknown data source type '" + dataSourceType + "' for backup");
        }

        return false;
    }

    /**
     * Performs a backup for the MySQL data source.
     *
     * @return true if successful, false otherwise
     */
    private boolean performMySqlBackup() {
        if (!prepareBackupFolder()) {
            logger.warning("Could not restrict backup directory permissions; backup aborted");
            return false;
        }
        File sqlBackupFile = constructBackupFile("sql");
        File optionsFile = null;
        try {
            optionsFile = createPrivateMysqlOptionsFile();
            String backupWindowsPath = settings.getProperty(BackupSettings.MYSQL_WINDOWS_PATH);
            boolean isUsingWindows = useWindowsCommand(backupWindowsPath);
            String executable = isUsingWindows
                ? backupWindowsPath + "\\bin\\mysqldump.exe"
                : "mysqldump";

            List<String> command = new ArrayList<>();
            command.add(executable);
            // This must be the first mysqldump option. Credentials stay in a private temporary file
            // instead of appearing in the process command line where other local users can read them.
            command.add("--defaults-extra-file=" + optionsFile.getAbsolutePath());
            command.add(settings.getProperty(DatabaseSettings.MYSQL_DATABASE));
            command.add("--tables");
            command.add(settings.getProperty(DatabaseSettings.MYSQL_TABLE));
            command.add("-r");
            command.add(sqlBackupFile.getAbsolutePath());

            Process runtimeProcess = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
            int processComplete = runtimeProcess.waitFor();
            if (processComplete == 0) {
                if (FilePermissions.restrictOwnerOnly(sqlBackupFile, false)
                    && backupTotpEncryptionKey(sqlBackupFile)) {
                    logger.info("Database and TOTP encryption key backup created successfully. (Using Windows = "
                        + isUsingWindows + ")");
                    return true;
                }
                FileUtils.delete(sqlBackupFile);
                logger.warning("Could not restrict backup file permissions");
            } else {
                FileUtils.delete(sqlBackupFile);
                logger.warning("Could not create the backup! (Using Windows = " + isUsingWindows + ")");
            }
        } catch (IOException e) {
            logger.logException("Error during MySQL backup:", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.logException("MySQL backup was interrupted:", e);
        } finally {
            if (optionsFile != null && !optionsFile.delete()) {
                logger.warning("Could not delete temporary MySQL client options file");
            }
        }
        return false;
    }

    private File createPrivateMysqlOptionsFile() throws IOException {
        String content = buildMysqlClientOptionsContent(
            settings.getProperty(DatabaseSettings.MYSQL_USERNAME),
            settings.getProperty(DatabaseSettings.MYSQL_PASSWORD));
        Path path;
        try {
            path = Files.createTempFile(backupFolder.toPath(), "mysql-client-", ".cnf",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            path = Files.createTempFile(backupFolder.toPath(), "mysql-client-", ".cnf");
            File file = path.toFile();
            file.setReadable(false, false);
            file.setWritable(false, false);
            if (!file.setReadable(true, true) || !file.setWritable(true, true)) {
                Files.deleteIfExists(path);
                throw new IOException("Could not restrict permissions on temporary MySQL options file");
            }
        }
        try {
            Files.write(path, content.getBytes(StandardCharsets.UTF_8));
            return path.toFile();
        } catch (IOException e) {
            Files.deleteIfExists(path);
            throw e;
        }
    }

    static String buildMysqlClientOptionsContent(String username, String password) {
        return "[client]\nuser=" + quoteMysqlOptionValue(username)
            + "\npassword=" + quoteMysqlOptionValue(password) + "\n";
    }

    private static String quoteMysqlOptionValue(String value) {
        if (value == null || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("MySQL client option values cannot be null or contain NUL");
        }
        StringBuilder escaped = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '\\' || character == '"') {
                escaped.append('\\');
            }
            if (character == '\n') {
                escaped.append("\\n");
            } else if (character == '\r') {
                escaped.append("\\r");
            } else {
                escaped.append(character);
            }
        }
        return escaped.append('"').toString();
    }

    private boolean performFileBackup(String filename) {
        if (!prepareBackupFolder()) {
            logger.warning("Could not restrict backup directory permissions; backup aborted");
            return false;
        }
        File backupFile = constructBackupFile("db");

        try {
            copy(new File(dataFolder, filename), backupFile);
            if (FilePermissions.restrictOwnerOnly(backupFile, false) && backupTotpEncryptionKey(backupFile)) {
                return true;
            }
            FileUtils.delete(backupFile);
            logger.warning("Could not restrict backup file permissions");
        } catch (IOException ex) {
            FileUtils.delete(backupFile);
            logger.logException("Encountered an error during file backup:", ex);
        }
        return false;
    }


    /** Stores the TOTP encryption key beside its database backup with matching owner-only permissions. */
    boolean backupTotpEncryptionKey(File databaseBackup) {
        File keyFile = new File(dataFolder, TotpSecretEncryption.KEY_FILE_NAME);
        if (Files.isSymbolicLink(keyFile.toPath()) || !Files.isRegularFile(keyFile.toPath())
            || !FilePermissions.restrictOwnerOnly(keyFile, false)) {
            logger.warning("TOTP encryption key is missing or cannot be secured; database backup aborted");
            return false;
        }

        String backupName = databaseBackup.getName();
        int extensionIndex = backupName.lastIndexOf('.');
        if (extensionIndex <= 0) {
            logger.warning("Could not determine database backup name for TOTP key backup");
            return false;
        }
        File keyBackup = new File(backupFolder, backupName.substring(0, extensionIndex) + ".key");
        try {
            copy(keyFile, keyBackup);
            if (FilePermissions.restrictOwnerOnly(keyBackup, false)) {
                return true;
            }
            FileUtils.delete(keyBackup);
            logger.warning("Could not restrict TOTP key backup file permissions");
        } catch (IOException e) {
            FileUtils.delete(keyBackup);
            logger.logException("Could not back up the TOTP encryption key:", e);
        }
        return false;
    }

    private boolean prepareBackupFolder() {
        if (Files.isSymbolicLink(backupFolder.toPath())
            || !FileUtils.createDirectory(backupFolder) || !FilePermissions.restrictOwnerOnly(backupFolder, true)) {
            return false;
        }
        File[] existingBackups = backupFolder.listFiles();
        if (existingBackups == null) {
            return false;
        }
        for (File existingBackup : existingBackups) {
            if (existingBackup.isFile() && !FilePermissions.restrictOwnerOnly(existingBackup, false)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Check if we are under Windows and correct location of mysqldump.exe
     * otherwise return error.
     *
     * @param windowsPath The path to check
     * @return True if the path is correct, false if it is incorrect or the OS is not Windows
     */
    private boolean useWindowsCommand(String windowsPath) {
        String isWin = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (isWin.contains("win")) {
            if (new File(windowsPath + "\\bin\\mysqldump.exe").exists()) {
                return true;
            } else {
                logger.warning("Mysql Windows Path is incorrect. Please check it");
                return false;
            }
        }
        return false;
    }

    /**
     * Constructs the file name to back up the data source to.
     *
     * @param fileExtension the file extension to use (e.g. sql)
     * @return the file to back up the data to
     */
    private File constructBackupFile(String fileExtension) {
        String dateString = FileUtils.createCurrentTimeString();
        return new File(backupFolder, "backup" + dateString + "." + fileExtension);
    }

    private static void copy(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            // Transfer bytes from in to out
            byte[] buf = new byte[1024];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }
    }

    /**
     * Possible backup causes.
     */
    public enum BackupCause {
        START,
        STOP,
        COMMAND,
        OTHER
    }

}
