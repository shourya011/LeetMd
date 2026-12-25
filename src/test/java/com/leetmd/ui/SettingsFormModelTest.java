package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Settings;
import com.leetmd.persist.SettingsStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Settings dialog model (TASKS P9-3): round-trip, rejection messages, risky-value ack. */
class SettingsFormModelTest {

  @TempDir Path dataDir;

  @Test
  void defaultsRoundTripThroughModelAndStore() throws Exception {
    SettingsFormModel model = new SettingsFormModel();
    model.loadFrom(Settings.defaults());
    assertTrue(model.validate().isEmpty(), "defaults must be valid: " + model.validate());
    Settings built = model.toSettings(false);
    assertEquals(20, built.submission.minDelaySeconds);
    assertEquals(50, built.submission.maxPerRun);
    assertEquals(Settings.CONFIRM_BATCH, built.submission.confirmationMode);
    assertEquals("chrome", built.browser.channel);
    assertEquals(120, built.verdictTimeoutSeconds);

    // and through the real store (save → load)
    SettingsStore store = new SettingsStore(dataDir);
    store.save(built);
    SettingsStore.LoadResult loaded = store.load();
    assertEquals(built.submission.minDelaySeconds, loaded.settings().submission.minDelaySeconds);
    assertEquals(built.submission.maxPerRun, loaded.settings().submission.maxPerRun);
    assertEquals(built.dedupeWindowDays, loaded.settings().dedupeWindowDays);
  }

  @Test
  void invalidInputIsRejectedWithAMessagePerField() {
    SettingsFormModel model = new SettingsFormModel();
    model.loadFrom(Settings.defaults());

    model.minDelaySeconds = "soon";
    model.maxPerRun = "99999";
    model.browserChannel = "firefox";
    model.logLevel = "VERBOSE";
    List<String> errors = model.validate();
    assertEquals(4, errors.size(), errors.toString());
    assertTrue(errors.stream().anyMatch(e -> e.contains("whole number")), errors.toString());
    assertTrue(errors.stream().anyMatch(e -> e.contains("between 1 and 500")), errors.toString());
    assertTrue(errors.stream().anyMatch(e -> e.contains("chrome, msedge")), errors.toString());
    assertTrue(errors.stream().anyMatch(e -> e.contains("DEBUG, INFO")), errors.toString());

    // save is blocked with the first message
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> model.toSettings(true));
    assertTrue(e.getMessage().length() > 0);

    // out-of-range delay also rejected
    model.loadFrom(Settings.defaults());
    model.minDelaySeconds = "0";
    assertFalse(model.validate().isEmpty());
  }

  @Test
  void riskyValuesRequireTheAcknowledgementCheckbox() {
    SettingsFormModel model = new SettingsFormModel();
    model.loadFrom(Settings.defaults());

    model.minDelaySeconds = "3"; // under the 5 s safety floor → risky
    assertTrue(model.validate().isEmpty(), "3 s parses; it is risky, not invalid");
    assertTrue(model.requiresAcknowledgement());
    assertFalse(model.acknowledgementHint().isEmpty());
    IllegalStateException denied =
        assertThrows(IllegalStateException.class, () -> model.toSettings(false));
    assertTrue(denied.getMessage().contains("I understand"), denied.getMessage());

    Settings built = model.toSettings(true);
    assertEquals(
        SettingsFormModel.DANGEROUS_DELAY_BELOW_SECONDS,
        built.submission.minDelaySeconds,
        "acknowledged sub-floor delay saves as the floor, never below");

    model.loadFrom(Settings.defaults());
    model.maxPerRun = "300"; // legal (≤500) but over the risky threshold
    assertTrue(model.requiresAcknowledgement());
    assertEquals(300, model.toSettings(true).submission.maxPerRun);
  }

  @Test
  void safeValuesDoNotNeedAcknowledgement() {
    SettingsFormModel model = new SettingsFormModel();
    model.loadFrom(Settings.defaults());
    assertFalse(model.requiresAcknowledgement());
    assertEquals("", model.acknowledgementHint());
    // even with the box unticked, safe values save fine
    assertEquals(20, model.toSettings(false).submission.minDelaySeconds);
  }

  @Test
  void resetToDefaultsRestoresCautiousValues() {
    SettingsFormModel model = new SettingsFormModel();
    model.loadFrom(Settings.defaults());
    model.minDelaySeconds = "60";
    model.maxPerRun = "5";
    model.logLevel = "DEBUG";
    model.confirmationMode = Settings.CONFIRM_EACH;
    model.resetToDefaults();
    assertEquals("20", model.minDelaySeconds);
    assertEquals("50", model.maxPerRun);
    assertEquals("INFO", model.logLevel);
    assertEquals(Settings.CONFIRM_BATCH, model.confirmationMode);
  }
}
