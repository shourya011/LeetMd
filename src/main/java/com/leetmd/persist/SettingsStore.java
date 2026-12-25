package com.leetmd.persist;

import com.leetmd.core.error.PersistenceException;
import com.leetmd.core.model.Settings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads and saves {@code settings.json} atomically (ARCHITECTURE.md §10.2). Corruption or a future
 * schema never crashes the app: the bad file is backed up and safe defaults are returned with a
 * flag the UI surfaces to the user.
 */
public final class SettingsStore {

  private static final Logger LOG = LoggerFactory.getLogger(SettingsStore.class);

  private final Path file;

  public SettingsStore(Path dataDir) {
    this.file = dataDir.resolve("settings.json");
  }

  /** Result of a load attempt, including whether a backup/reset happened. */
  public record LoadResult(Settings settings, boolean resetFromBackup, String reason) {}

  public Path file() {
    return file;
  }

  public LoadResult load() {
    if (!Files.exists(file)) {
      Settings defaults = Settings.defaults();
      try {
        save(defaults);
      } catch (PersistenceException e) {
        LOG.warn("Could not write default settings to {}: {}", file, e.getMessage());
      }
      return new LoadResult(defaults, false, "created-defaults");
    }
    try {
      Settings loaded = JsonCodec.read(file, Settings.class);
      if (loaded == null) {
        return backupAndReset("empty-file");
      }
      if (loaded.schemaVersion > Settings.SCHEMA_VERSION) {
        return backupAndReset("future-schema-v" + loaded.schemaVersion);
      }
      Settings normalized = loaded.normalized();
      if (normalized.schemaVersion != loaded.schemaVersion) {
        // Older schema: known fields loaded, version stamped on next save.
        normalized.schemaVersion = Settings.SCHEMA_VERSION;
      }
      return new LoadResult(normalized, false, "loaded");
    } catch (PersistenceException e) {
      LOG.warn("Settings file unreadable, restoring defaults: {}", e.getMessage());
      return backupAndReset("corrupt");
    }
  }

  private LoadResult backupAndReset(String reason) {
    Path backup = file.resolveSibling("settings.json.bak-" + Instant.now().toEpochMilli());
    try {
      Files.move(file, backup);
      LOG.warn("Backed up unusable settings ({}) to {}", reason, backup);
    } catch (IOException e) {
      LOG.warn("Could not back up settings file: {}", e.getMessage());
    }
    Settings defaults = Settings.defaults();
    try {
      save(defaults);
    } catch (PersistenceException e) {
      LOG.warn("Could not write default settings: {}", e.getMessage());
    }
    return new LoadResult(defaults, true, reason);
  }

  public void save(Settings settings) throws PersistenceException {
    AtomicFiles.write(file, JsonCodec.writePretty(settings.normalized()));
    LOG.debug("Settings saved to {}", file);
  }
}
