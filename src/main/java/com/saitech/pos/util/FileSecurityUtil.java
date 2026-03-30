package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;

public final class FileSecurityUtil {
    private static final Logger logger = LoggerFactory.getLogger(FileSecurityUtil.class);

    private FileSecurityUtil() {
    }

    public static boolean ensureOwnerOnlyDirectory(File directory) {
        if (directory == null) {
            return false;
        }
        if (!directory.exists() && !directory.mkdirs()) {
            return false;
        }
        return ensureOwnerOnly(directory.toPath(), true);
    }

    public static boolean ensureOwnerOnlyFile(File file) {
        return file != null && ensureOwnerOnly(file.toPath(), false);
    }

    public static boolean bestEffortSecureDelete(File file) {
        if (file == null || !file.exists()) {
            return true;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.setLength(0L);
        } catch (IOException e) {
            logger.warn("Could not truncate sensitive file before deletion: {}", file.getAbsolutePath(), e);
        }

        if (file.delete()) {
            return true;
        }
        file.deleteOnExit();
        return false;
    }

    private static boolean ensureOwnerOnly(Path path, boolean directory) {
        try {
            if (!Files.exists(path)) {
                return true;
            }

            PosixFileAttributeView posixView = Files.getFileAttributeView(path, PosixFileAttributeView.class);
            if (posixView != null) {
                Set<PosixFilePermission> permissions = directory
                        ? EnumSet.of(PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE)
                        : EnumSet.of(PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE);
                Files.setPosixFilePermissions(path, permissions);
                return true;
            }
        } catch (IOException e) {
            logger.warn("Unable to apply POSIX permissions on {}", path, e);
            return false;
        }

        File file = path.toFile();
        boolean success = true;
        success &= file.setReadable(false, false);
        success &= file.setWritable(false, false);
        success &= file.setExecutable(false, false);
        success &= file.setReadable(true, true);
        success &= file.setWritable(true, true);
        if (directory) {
            success &= file.setExecutable(true, true);
        }
        return success;
    }
}
