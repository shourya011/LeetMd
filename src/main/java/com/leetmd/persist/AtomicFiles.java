package com.leetmd.persist;

import com.leetmd.core.error.PersistenceException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Crash-safe small-file writes: write to a temp file in the same directory, fsync, then atomically
 * move over the target (ARCHITECTURE.md §10.3). Used for settings and any metadata file; the
 * append-only journal uses its own {@code FileChannel} path.
 */
public final class AtomicFiles {

  private AtomicFiles() {}

  /** Writes {@code bytes} to {@code target}, replacing it atomically where the FS supports it. */
  public static void write(Path target, byte[] bytes) throws PersistenceException {
    Path dir = target.toAbsolutePath().getParent();
    if (dir == null) {
      throw new PersistenceException("Cannot resolve parent directory for " + target);
    }
    Path tmp = dir.resolve(target.getFileName() + ".tmp");
    try {
      Files.createDirectories(dir);
      try (FileChannel ch =
          FileChannel.open(
              tmp,
              StandardOpenOption.CREATE,
              StandardOpenOption.WRITE,
              StandardOpenOption.TRUNCATE_EXISTING)) {
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        while (buf.hasRemaining()) {
          ch.write(buf);
        }
        ch.force(true);
      }
      try {
        Files.move(
            tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException e) {
      try {
        Files.deleteIfExists(tmp);
      } catch (IOException ignored) {
        // best-effort cleanup; the original failure is what matters
      }
      throw new PersistenceException("Failed to write " + target + ": " + e.getMessage(), e);
    }
  }

  /** UTF-8 convenience wrapper around {@link #write(Path, byte[])}. */
  public static void writeString(Path target, String content) throws PersistenceException {
    write(target, content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }
}
