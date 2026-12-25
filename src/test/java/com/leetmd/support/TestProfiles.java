package com.leetmd.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Temporary browser-profile directories for tests, purged when the JVM exits. Chrome profile trees
 * are large (hundreds of files each); without this hook a full suite leaves hundreds of megabytes
 * in the system temp directory, which has measurably throttled subsequent runs (swap pressure on
 * small boxes).
 */
public final class TestProfiles {
  private static final List<Path> CREATED = new CopyOnWriteArrayList<>();
  private static volatile boolean hookInstalled;

  private TestProfiles() {}

  /** Create a temp profile directory registered for deletion at JVM exit. */
  public static Path create(String prefix) {
    installHook();
    try {
      Path dir = Files.createTempDirectory(prefix);
      CREATED.add(dir);
      return dir;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void installHook() {
    if (hookInstalled) {
      return;
    }
    synchronized (TestProfiles.class) {
      if (hookInstalled) {
        return;
      }
      Runtime.getRuntime()
          .addShutdownHook(new Thread(TestProfiles::purgeAll, "test-profile-purge"));
      hookInstalled = true;
    }
  }

  /** Delete every registered profile directory (best effort). */
  public static void purgeAll() {
    for (Path p : CREATED) {
      deleteRecursively(p);
    }
    CREATED.clear();
  }

  private static void deleteRecursively(Path root) {
    if (!Files.exists(root)) {
      return;
    }
    try (var walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException ignored) {
                  // best effort — a locked file must not fail the JVM exit
                }
              });
    } catch (IOException ignored) {
      // best effort
    }
  }
}
