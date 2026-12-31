package com.orbit.engine;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.util.regex.Pattern;

/** Opens a single installed file for the private engine, never credentials, preferences or a caller-chosen path. */
public final class InstalledModelInput {
    private static final Pattern NAME = Pattern.compile("[0-9a-f]{64}\\.gguf");
    private InstalledModelInput() {}

    public static ParcelFileDescriptor open(File profileFiles, String requestedPath) throws IOException {
        File root = new File(profileFiles.getCanonicalFile(), "orbit_models");
        File path = new File(requestedPath);
        if (!NAME.matcher(path.getName()).matches() || !path.equals(new File(root, path.getName())) ||
                !root.equals(root.getCanonicalFile())) throw new IOException("invalid_model");
        FileDescriptor fd;
        try {
            fd = Os.open(path.getPath(), OsConstants.O_RDONLY | OsConstants.O_NOFOLLOW |
                    OsConstants.O_CLOEXEC | OsConstants.O_NONBLOCK, 0);
        } catch (ErrnoException e) { throw new IOException("invalid_model", e); }
        try {
            StructStat stat = Os.fstat(fd);
            if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size < 24 ||
                    stat.st_uid != android.os.Process.myUid()) throw new IOException("invalid_model");
            return ParcelFileDescriptor.dup(fd);
        } catch (ErrnoException e) { throw new IOException("invalid_model", e); }
        finally {
            try { Os.close(fd); } catch (ErrnoException ignored) { /* No descriptor retained on this path. */ }
        }
    }
}
