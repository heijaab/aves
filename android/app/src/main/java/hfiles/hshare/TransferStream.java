package hfiles.hshare;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
* Checksum-free streaming helper for H Share.
*
* This is an internal transfer component, NOT a complete LocalSend protocol
* implementation. HTTPS, device discovery and request authorization must be
* provided by the surrounding H Share service.
*/
public final class TransferStream {
    private static final int BUFFER_SIZE = 64 * 1024;

    public interface Progress {
        void onProgress(long completedBytes, long totalBytes);
    }

    public interface Cancellation {
        boolean isCancelled();
    }

    private TransferStream() {
    }

    /** Streams exactly length bytes without calculating any file hash. */
    public static void send(InputStream source, OutputStream destination,
    long length, Progress progress, Cancellation cancel)
    throws IOException {
        copyExactly(source, destination, length, progress, cancel);
        destination.flush();
    }

    /**
    * Receive a single file into a temporary file, then safely rename it.
    * If receive is interrupted or cancelled, the partial file is removed.
    */
    public static Path receive(InputStream source, Path directory, String fileName,
    long length, Progress progress, Cancellation cancel)
    throws IOException {
        Objects.requireNonNull(directory, "directory");
        validateFileName(fileName);
        if (length < 0) {
            throw new IllegalArgumentException("Negative file length");
        }
        Files.createDirectories(directory);
        Path root = directory.toRealPath();
        Path target = root.resolve(fileName).normalize();
        if (!target.getParent().equals(root)) {
            throw new IOException("Refusing path traversal");
        }
        if (Files.exists(target)) {
            throw new java.nio.file.FileAlreadyExistsException(target.toString());
        }
        Path partial = Files.createTempFile(root, ".hshare-", ".part");
        try {
            try (OutputStream output = Files.newOutputStream(partial)) {
                copyExactly(source, output, length, progress, cancel);
            }
            try {
                Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException e) {
                Files.move(partial, target);
            }
            return target;
        }
        finally {
            Files.deleteIfExists(partial);
        }
    }

    static void validateFileName(String name) throws IOException {
        if (name == null || name.matches(".*[\\p{Cc}\\p{Cf}].*") || name.indexOf(10)>=0 || name.indexOf(13)>=0 || name.isEmpty() || ".".equals(name) ||
        "..".equals(name) || name.indexOf('/') >= 0 ||
        name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
            throw new IOException("Unsafe filename");
        }
    }

    private static void copyExactly(InputStream source, OutputStream destination,
    long length, Progress progress, Cancellation cancel)
    throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(destination, "destination");
        if (length < 0) {
            throw new IllegalArgumentException("Negative file length");
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        long completed = 0;
        while (completed < length) {
            if (cancel != null && cancel.isCancelled()) {
                throw new IOException("Transfer cancelled");
            }
            int amount = (int) Math.min(buffer.length, length - completed);
            int read = source.read(buffer, 0, amount);
            if (read < 0) {
                throw new java.io.EOFException("Source ended before declared length");
            }
            if (read == 0) {
                continue;
            }
            destination.write(buffer, 0, read);
            completed += read;
            if (progress != null) {
                progress.onProgress(completed, length);
            }
        }
    }
}
