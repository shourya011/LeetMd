package com.leetmd.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Settings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsStoreTest {

  @TempDir Path temp;

  @Test
  void createsCautiousDefaultsWhenMissing() {
    SettingsStore store = new SettingsStore(temp);
    SettingsStore.LoadResult r = store.load();
    assertFalse(r.resetFromBackup());
    assertEquals("created-defaults", r.reason());
    assertTrue(Files.exists(store.file()));
    Settings s = r.settings();
    assertEquals(Settings.SCHEMA_VERSION, s.schemaVersion);
    assertEquals("chrome", s.browser.channel);
    assertFalse(s.browser.headless);
    assertEquals(Settings.CONFIRM_BATCH, s.submission.confirmationMode);
    assertEquals(20, s.submission.minDelaySeconds);
    assertEquals(50, s.submission.maxPerRun);
    assertEquals(3, s.submission.maxConsecutiveFailures);
    assertFalse(s.submission.runBeforeSubmit);
    assertEquals(120, s.verdictTimeoutSeconds);
  }

  @Test
  void roundTripsSettingsWithUnknownFutureFieldsPreserved() throws Exception {
    SettingsStore store = new SettingsStore(temp);
    Files.writeString(
        store.file(),
        """
        {
          "schemaVersion" : 1,
          "browser" : { "channel" : "msedge", "headless" : true },
          "submission" : { "runBeforeSubmit" : true, "confirmationMode" : "each", "minDelaySeconds" : 30 },
          "someFutureFeature" : { "enabled" : true }
        }
        """);
    SettingsStore.LoadResult r = store.load();
    assertFalse(r.resetFromBackup());
    assertEquals("msedge", r.settings().browser.channel);
    assertTrue(r.settings().browser.headless);
    assertTrue(r.settings().submission.runBeforeSubmit);
    assertEquals(Settings.CONFIRM_EACH, r.settings().submission.confirmationMode);
    assertEquals(30, r.settings().submission.minDelaySeconds);

    store.save(r.settings());
    String written = Files.readString(store.file());
    assertTrue(written.contains("someFutureFeature"), "unknown future fields survive rewrites");
  }

  @Test
  void corruptFileIsBackedUpAndDefaultsReturned() throws Exception {
    SettingsStore store = new SettingsStore(temp);
    Files.writeString(store.file(), "{ this is not json !!!");
    SettingsStore.LoadResult r = store.load();
    assertTrue(r.resetFromBackup());
    assertEquals("corrupt", r.reason());
    assertEquals(Settings.SCHEMA_VERSION, r.settings().schemaVersion);
    assertTrue(Files.exists(store.file()), "defaults written");
    try (Stream<Path> files = Files.list(temp)) {
      assertTrue(
          files.anyMatch(p -> p.getFileName().toString().startsWith("settings.json.bak-")),
          "backup created");
    }
  }

  @Test
  void futureSchemaVersionIsBackedUpNotLoaded() throws Exception {
    SettingsStore store = new SettingsStore(temp);
    Files.writeString(store.file(), "{ \"schemaVersion\" : 99 }");
    SettingsStore.LoadResult r = store.load();
    assertTrue(r.resetFromBackup());
    assertEquals("future-schema-v99", r.reason());
    assertEquals(Settings.SCHEMA_VERSION, r.settings().schemaVersion);
  }

  @Test
  void invalidValuesAreNormalizedToSafeDefaults() throws Exception {
    SettingsStore store = new SettingsStore(temp);
    Files.writeString(
        store.file(),
        """
        {
          "schemaVersion" : 1,
          "browser" : { "channel" : "netscape" },
          "submission" : { "confirmationMode" : "always", "minDelaySeconds" : 1, "maxPerRun" : 99999 },
          "verdictTimeoutSeconds" : -5
        }
        """);
    SettingsStore.LoadResult r = store.load();
    assertFalse(r.resetFromBackup());
    assertEquals("chrome", r.settings().browser.channel);
    assertEquals(Settings.CONFIRM_BATCH, r.settings().submission.confirmationMode);
    assertEquals(20, r.settings().submission.minDelaySeconds, "below minimum falls back");
    assertEquals(50, r.settings().submission.maxPerRun, "above maximum falls back");
    assertEquals(120, r.settings().verdictTimeoutSeconds);
  }

  @Test
  void saveIsAtomicAndReadable() throws Exception {
    SettingsStore store = new SettingsStore(temp);
    Settings s = Settings.defaults();
    s.submission.minDelaySeconds = 45;
    store.save(s);
    SettingsStore.LoadResult r = store.load();
    assertEquals(45, r.settings().submission.minDelaySeconds);
    try (Stream<Path> files = Files.list(temp)) {
      assertFalse(files.anyMatch(p -> p.getFileName().toString().endsWith(".tmp")));
    }
  }
}
