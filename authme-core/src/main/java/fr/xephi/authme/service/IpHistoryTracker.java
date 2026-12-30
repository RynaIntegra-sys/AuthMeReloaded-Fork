package fr.xephi.authme.service;

import fr.xephi.authme.initialization.DataFolder;
import org.bukkit.entity.Player;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Stores a durable history of player UUID/IP associations and connection times.
 * Database writes are serialized off the server thread in a dedicated SQLite file.
 */
public class IpHistoryTracker implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(IpHistoryTracker.class.getName());
    private static final String DATABASE_FILE = "ip-history.db";
    private static final Set<PosixFilePermission> PRIVATE_FILE_PERMISSIONS = EnumSet.of(
        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);

    private final File databaseFile;
    private final AtomicBoolean rejectionWarningLogged = new AtomicBoolean();
    private boolean initialized;
    // Bound queued writes so a burst of joins/leaves cannot grow memory without limit.
    private final ExecutorService writer = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(4096), task -> {
            Thread thread = new Thread(task, "AuthMe-IP-History");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.AbortPolicy());

    @Inject
    IpHistoryTracker(@DataFolder File dataFolder) {
        this.databaseFile = new File(dataFolder, DATABASE_FILE);
    }

    IpHistoryTracker(String databasePath) {
        this.databaseFile = new File(databasePath);
    }

    /** Records a successful player join without blocking the server thread. */
    public void recordJoin(Player player) {
        if (player == null) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        String name = player.getName();
        String ip = player.getAddress() == null || player.getAddress().getAddress() == null
            ? null : player.getAddress().getAddress().getHostAddress();
        long timestamp = System.currentTimeMillis();
        enqueue(() -> writeJoin(uuid, name, ip, timestamp));
    }

    /** Records a player departure without blocking the server thread. */
    public void recordLeave(Player player) {
        if (player == null) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        String ip = player.getAddress() == null || player.getAddress().getAddress() == null
            ? null : player.getAddress().getAddress().getHostAddress();
        long timestamp = System.currentTimeMillis();
        enqueue(() -> writeLeave(uuid, ip, timestamp));
    }

    private void enqueue(Runnable operation) {
        try {
            writer.execute(() -> {
                try {
                    operation.run();
                } catch (RuntimeException e) {
                    LOGGER.log(Level.SEVERE, "Could not update AuthMe IP history database", e);
                }
            });
        } catch (RuntimeException e) {
            if (rejectionWarningLogged.compareAndSet(false, true)) {
                LOGGER.log(Level.WARNING, "IP history updates are being dropped because the write queue is full "
                    + "or the tracker is shutting down", e);
            }
        }
    }

    private Connection openConnection() throws SQLException {
        File parent = databaseFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new SQLException("Could not create IP history directory " + parent);
        }
        prepareDatabaseFile();
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.getAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 5000");
            if (!initialized) {
                statement.execute("PRAGMA journal_mode = WAL");
                statement.execute("CREATE TABLE IF NOT EXISTS player_ip_history ("
                    + "player_uuid TEXT NOT NULL, ip_address TEXT NOT NULL, first_seen INTEGER NOT NULL, "
                    + "last_seen INTEGER NOT NULL, PRIMARY KEY (player_uuid, ip_address))");
                statement.execute("CREATE INDEX IF NOT EXISTS idx_player_ip_history_ip "
                    + "ON player_ip_history(ip_address)");
                statement.execute("CREATE TABLE IF NOT EXISTS player_connection_history ("
                    + "player_uuid TEXT PRIMARY KEY, player_name TEXT NOT NULL, first_join INTEGER NOT NULL, "
                    + "last_join INTEGER NOT NULL, last_leave INTEGER, is_online INTEGER NOT NULL DEFAULT 0)");
                statement.execute("CREATE INDEX IF NOT EXISTS idx_player_connection_history_name "
                    + "ON player_connection_history(player_name)");
                statement.execute("CREATE VIEW IF NOT EXISTS ip_account_counts AS "
                    + "SELECT ip_address, COUNT(DISTINCT player_uuid) AS account_count "
                    + "FROM player_ip_history GROUP BY ip_address");
                // A previous process may have crashed before it could record player departures.
                statement.executeUpdate("UPDATE player_connection_history SET is_online = 0");
                restrictPermissions(databaseFile);
                restrictPermissions(new File(databaseFile.getPath() + "-wal"));
                restrictPermissions(new File(databaseFile.getPath() + "-shm"));
                initialized = true;
            }
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    /** Creates the history database with owner-only permissions where POSIX permissions are available. */
    private void prepareDatabaseFile() throws SQLException {
        java.nio.file.Path path = databaseFile.toPath();
        try {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createFile(path, PosixFilePermissions.asFileAttribute(PRIVATE_FILE_PERMISSIONS));
                } catch (UnsupportedOperationException e) {
                    try {
                        Files.createFile(path);
                    } catch (FileAlreadyExistsException ignored) {
                        // Another initialization path created the file concurrently.
                    }
                } catch (FileAlreadyExistsException ignored) {
                    // Another initialization path created the file concurrently.
                }
            }
            if (Files.isSymbolicLink(path)) {
                throw new SQLException("Refusing to use a symbolic link for the IP history database");
            }
            restrictPermissions(databaseFile);
        } catch (IOException e) {
            throw new SQLException("Could not securely prepare IP history database " + databaseFile, e);
        }
    }

    /** Best-effort protection for the SQLite database and its WAL sidecar files. */
    private void restrictPermissions(File file) {
        if (!file.exists()) {
            return;
        }
        try {
            Files.setPosixFilePermissions(file.toPath(), PRIVATE_FILE_PERMISSIONS);
        } catch (UnsupportedOperationException ignored) {
            // The current filesystem does not expose POSIX permissions (for example, Windows).
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not restrict permissions on IP history file " + file, e);
        }
    }

    void writeJoin(String uuid, String name, String ip, long timestamp) {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO player_connection_history "
                        + "(player_uuid, player_name, first_join, last_join, last_leave, is_online) "
                        + "VALUES (?, ?, ?, ?, NULL, 1) "
                        + "ON CONFLICT(player_uuid) DO UPDATE SET "
                        + "player_name=CASE WHEN excluded.last_join >= player_connection_history.last_join "
                        + "THEN excluded.player_name ELSE player_connection_history.player_name END, "
                        + "first_join=MIN(player_connection_history.first_join, excluded.first_join), "
                        + "last_join=MAX(player_connection_history.last_join, excluded.last_join), "
                        + "is_online=CASE WHEN excluded.last_join >= player_connection_history.last_join "
                        + "THEN 1 ELSE player_connection_history.is_online END")) {
                    statement.setString(1, uuid);
                    statement.setString(2, name);
                    statement.setLong(3, timestamp);
                    statement.setLong(4, timestamp);
                    statement.executeUpdate();
                }
                if (ip != null && !ip.isEmpty()) {
                    try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO player_ip_history(player_uuid, ip_address, first_seen, last_seen) "
                            + "VALUES (?, ?, ?, ?) ON CONFLICT(player_uuid, ip_address) DO UPDATE SET "
                            + "last_seen=MAX(player_ip_history.last_seen, excluded.last_seen)")) {
                        statement.setString(1, uuid);
                        statement.setString(2, ip);
                        statement.setLong(3, timestamp);
                        statement.setLong(4, timestamp);
                        statement.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Could not record join for player UUID " + uuid, e);
        }
    }

    void writeLeave(String uuid, String ip, long timestamp) {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE player_connection_history "
                        + "SET last_leave=MAX(COALESCE(last_leave, 0), ?), is_online=0 "
                        + "WHERE player_uuid=? AND last_join<=?")) {
                    statement.setLong(1, timestamp);
                    statement.setString(2, uuid);
                    statement.setLong(3, timestamp);
                    statement.executeUpdate();
                }
                if (ip != null && !ip.isEmpty()) {
                    try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO player_ip_history(player_uuid, ip_address, first_seen, last_seen) "
                            + "VALUES (?, ?, ?, ?) ON CONFLICT(player_uuid, ip_address) DO UPDATE SET "
                            + "last_seen=MAX(player_ip_history.last_seen, excluded.last_seen)")) {
                        statement.setString(1, uuid);
                        statement.setString(2, ip);
                        statement.setLong(3, timestamp);
                        statement.setLong(4, timestamp);
                        statement.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Could not record leave for player UUID " + uuid, e);
        }
    }

    /** Waits for queued writes and stops the writer. */
    @Override
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                int abandonedWrites = writer.shutdownNow().size();
                if (abandonedWrites > 0) {
                    LOGGER.warning("IP history shutdown abandoned " + abandonedWrites + " queued writes");
                }
            }
        } catch (InterruptedException e) {
            writer.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
