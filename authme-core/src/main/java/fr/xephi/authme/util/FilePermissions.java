package fr.xephi.authme.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/** Restricts sensitive plugin files and directories to the current operating-system user. */
public final class FilePermissions {

    private FilePermissions() {
    }

    /**
     * Restricts a file to owner read/write (0600) or a directory to owner read/write/execute (0700).
     *
     * @param file file or directory to protect
     * @param directory whether the path is a directory
     * @return true if permissions were successfully restricted
     */
    public static boolean restrictOwnerOnly(File file, boolean directory) {
        Path path = file.toPath();
        if (!Files.exists(path)
            || (directory && !Files.isDirectory(path))
            || (!directory && (!Files.isRegularFile(path) || Files.isSymbolicLink(path)))) {
            return false;
        }
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
            return true;
        } catch (UnsupportedOperationException e) {
            // Windows does not expose POSIX permissions through NIO. Use the closest owner-only
            // permissions available through java.io.File instead.
            boolean restricted = file.setReadable(false, false) && file.setWritable(false, false);
            if (directory) {
                restricted &= file.setExecutable(false, false);
            }
            restricted &= file.setReadable(true, true) && file.setWritable(true, true);
            if (directory) {
                restricted &= file.setExecutable(true, true);
            }
            return restricted;
        } catch (IOException e) {
            return false;
        }
    }
}
