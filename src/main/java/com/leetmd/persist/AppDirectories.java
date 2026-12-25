package com.leetmd.persist;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves the platform application-data directories (ARCHITECTURE.md §10.1). Pure discovery —
 * performs no logging (it runs before Logback is configured) and no I/O until {@link
 * #createDirs()}.
 */
public final class AppDirectories {

  public static final String APP_DIR_WINDOWS_MAC = "LeetMd";
  public static final String APP_DIR_LINUX = "leetmd";
  public static final String PROFILE_DIR_NAME = "browser-profile";
  public static final String LOG_DIR_NAME = "logs";
  public static final String REPORT_DIR_NAME = "reports";

  private final Path dataDir;
  private final Path profileDir;
  private final Path logDir;
  private final Path reportDir;

  private AppDirectories(Path dataDir, Path profileDir) {
    this.dataDir = dataDir;
    this.profileDir = profileDir;
    this.logDir = dataDir.resolve(LOG_DIR_NAME);
    this.reportDir = dataDir.resolve(REPORT_DIR_NAME);
  }

  /** Discovers directories for the current machine. */
  public static AppDirectories discover() {
    return discover(
        System.getenv(), System.getProperty("os.name", ""), System.getProperty("user.home", "."));
  }

  /**
   * Injectable discovery for tests: computes layout from OS name, environment and home directory
   * only (no reliance on the running machine).
   */
  static AppDirectories discover(Map<String, String> env, String osName, String userHome) {
    String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
    Path home = Path.of(userHome);
    if (os.contains("win")) {
      Path appData = pathOr(env.get("APPDATA"), home.resolve("AppData").resolve("Roaming"));
      Path localAppData = pathOr(env.get("LOCALAPPDATA"), home.resolve("AppData").resolve("Local"));
      return new AppDirectories(
          appData.resolve(APP_DIR_WINDOWS_MAC),
          localAppData.resolve(APP_DIR_WINDOWS_MAC).resolve(PROFILE_DIR_NAME));
    }
    if (os.contains("mac") || os.contains("darwin")) {
      Path data =
          home.resolve("Library").resolve("Application Support").resolve(APP_DIR_WINDOWS_MAC);
      return new AppDirectories(data, data.resolve(PROFILE_DIR_NAME));
    }
    String xdg = env.get("XDG_DATA_HOME");
    Path base =
        (xdg == null || xdg.isBlank()) ? home.resolve(".local").resolve("share") : Path.of(xdg);
    Path data = base.resolve(APP_DIR_LINUX);
    return new AppDirectories(data, data.resolve(PROFILE_DIR_NAME));
  }

  private static Path pathOr(String value, Path fallback) {
    return (value == null || value.isBlank()) ? fallback : Path.of(value);
  }

  /**
   * Creates all directories. On POSIX systems the data and browser-profile directories are created
   * owner-only (0700) as defense-in-depth for the session profile (ARCHITECTURE §12 B3).
   * Best-effort: platforms without POSIX permissions simply keep their defaults.
   */
  public void createDirs() throws IOException {
    Files.createDirectories(dataDir);
    Files.createDirectories(profileDir);
    Files.createDirectories(logDir);
    Files.createDirectories(reportDir);
    restrictToOwner(dataDir);
    restrictToOwner(profileDir);
  }

  private static void restrictToOwner(Path dir) {
    try {
      Set<PosixFilePermission> perms = EnumSet.copyOf(PosixFilePermissions.fromString("rwx------"));
      Files.setPosixFilePermissions(dir, perms);
    } catch (UnsupportedOperationException | IOException | IllegalArgumentException ignored) {
      // Non-POSIX platform (Windows) or restricted FS: OS defaults apply.
    }
  }

  public Path dataDir() {
    return dataDir;
  }

  /** Dedicated automation profile — the only place session cookies ever live. */
  public Path profileDir() {
    return profileDir;
  }

  public Path logDir() {
    return logDir;
  }

  public Path reportDir() {
    return reportDir;
  }
}
