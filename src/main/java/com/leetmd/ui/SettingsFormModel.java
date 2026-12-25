package com.leetmd.ui;

import com.leetmd.core.model.Settings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Settings dialog view model (TASKS P9-3): string fields in, validated {@link Settings} out. Pure
 * logic — no Swing — so round-trip and rejection rules are unit-testable headless.
 *
 * <p>Two validation tiers: <em>invalid</em> input (unparseable or out of range) is rejected with a
 * message; <em>risky but legal</em> values (delay under 5 s, more than 200 problems per run) may
 * only be saved after the explicit "I understand" acknowledgement.
 */
public final class SettingsFormModel {

  static final int DANGEROUS_DELAY_BELOW_SECONDS = 5;
  static final int DANGEROUS_MAX_PER_RUN_ABOVE = 200;

  // raw field strings — the dialog binds straight to these
  String browserChannel = "chrome";
  boolean browserHeadless;
  boolean runBeforeSubmit;
  String confirmationMode = Settings.CONFIRM_BATCH;
  String minDelaySeconds = "20";
  String maxPerRun = "50";
  String maxConsecutiveFailures = "3";
  String retryMaxAttempts = "2";
  String retryBackoffSeconds = "5";
  String verdictTimeoutSeconds = "120";
  String dedupeWindowDays = "30";
  String logLevel = "INFO";

  /** Copies every value from a loaded Settings object into the form fields. */
  public void loadFrom(Settings s) {
    browserChannel = s.browser.channel;
    browserHeadless = s.browser.headless;
    runBeforeSubmit = s.submission.runBeforeSubmit;
    confirmationMode = s.submission.confirmationMode;
    minDelaySeconds = Integer.toString(s.submission.minDelaySeconds);
    maxPerRun = Integer.toString(s.submission.maxPerRun);
    maxConsecutiveFailures = Integer.toString(s.submission.maxConsecutiveFailures);
    retryMaxAttempts = Integer.toString(s.retry.maxAttempts);
    retryBackoffSeconds = Integer.toString(s.retry.backoffSeconds);
    verdictTimeoutSeconds = Integer.toString(s.verdictTimeoutSeconds);
    dedupeWindowDays = Integer.toString(s.dedupeWindowDays);
    logLevel = s.logging.level;
  }

  /** Restores the cautious ADR-012 defaults into the form (still needs Save to persist). */
  public void resetToDefaults() {
    loadFrom(Settings.defaults());
  }

  /** Parse/range problems; empty list = valid. One human-readable message per bad field. */
  public List<String> validate() {
    List<String> errors = new ArrayList<>();
    String channel = browserChannel == null ? "" : browserChannel.trim().toLowerCase(Locale.ROOT);
    if (!channel.equals("chrome") && !channel.equals("msedge") && !channel.equals("chromium")) {
      errors.add("Browser channel must be chrome, msedge or chromium.");
    }
    if (!Settings.CONFIRM_BATCH.equals(confirmationMode)
        && !Settings.CONFIRM_EACH.equals(confirmationMode)) {
      errors.add("Confirmation must be batch or each.");
    }
    String level = logLevel == null ? "" : logLevel.trim().toUpperCase(Locale.ROOT);
    if (!level.equals("DEBUG")
        && !level.equals("INFO")
        && !level.equals("WARN")
        && !level.equals("ERROR")) {
      errors.add("Log level must be DEBUG, INFO, WARN or ERROR.");
    }
    intRange(minDelaySeconds, 1, 600, "Delay between problems", errors);
    intRange(maxPerRun, 1, 500, "Problems per run", errors);
    intRange(maxConsecutiveFailures, 1, 50, "Stop after failures", errors);
    intRange(retryMaxAttempts, 0, 10, "Retry attempts", errors);
    intRange(retryBackoffSeconds, 1, 120, "Retry backoff", errors);
    intRange(verdictTimeoutSeconds, 10, 600, "Verdict timeout", errors);
    intRange(dedupeWindowDays, 0, 3650, "Dedupe window", errors);
    return errors;
  }

  private static void intRange(String raw, int min, int max, String label, List<String> errors) {
    int value;
    try {
      value = Integer.parseInt(raw == null ? "" : raw.trim());
    } catch (NumberFormatException e) {
      errors.add(label + " must be a whole number.");
      return;
    }
    if (value < min || value > max) {
      errors.add(label + " must be between " + min + " and " + max + ".");
    }
  }

  /** True when the current (valid) values include a risky combination requiring acknowledgement. */
  public boolean requiresAcknowledgement() {
    try {
      int delay = Integer.parseInt(minDelaySeconds.trim());
      int perRun = Integer.parseInt(maxPerRun.trim());
      return delay < DANGEROUS_DELAY_BELOW_SECONDS || perRun > DANGEROUS_MAX_PER_RUN_ABOVE;
    } catch (NumberFormatException e) {
      return false; // invalid fields are handled by validate(), not the ack gate
    }
  }

  /**
   * Builds the Settings to save.
   *
   * @param acknowledged the user ticked "I understand" for risky values
   * @throws IllegalStateException with a user-facing message when invalid or unacknowledged
   */
  public Settings toSettings(boolean acknowledged) {
    List<String> errors = validate();
    if (!errors.isEmpty()) {
      throw new IllegalStateException(errors.get(0));
    }
    if (requiresAcknowledgement() && !acknowledged) {
      throw new IllegalStateException(
          "Risky values (delay under "
              + DANGEROUS_DELAY_BELOW_SECONDS
              + " s or over "
              + DANGEROUS_MAX_PER_RUN_ABOVE
              + " problems per run) — tick \"I understand\" to save.");
    }
    Settings s = Settings.defaults();
    s.browser.channel = browserChannel.trim().toLowerCase(Locale.ROOT);
    s.browser.headless = browserHeadless;
    s.submission.runBeforeSubmit = runBeforeSubmit;
    s.submission.confirmationMode = confirmationMode;
    // the safety floor stays absolute: an acknowledged sub-5 s delay saves as the floor itself
    s.submission.minDelaySeconds =
        Math.max(DANGEROUS_DELAY_BELOW_SECONDS, Integer.parseInt(minDelaySeconds.trim()));
    s.submission.maxPerRun = Integer.parseInt(maxPerRun.trim());
    s.submission.maxConsecutiveFailures = Integer.parseInt(maxConsecutiveFailures.trim());
    s.retry.maxAttempts = Integer.parseInt(retryMaxAttempts.trim());
    s.retry.backoffSeconds = Integer.parseInt(retryBackoffSeconds.trim());
    s.verdictTimeoutSeconds = Integer.parseInt(verdictTimeoutSeconds.trim());
    s.dedupeWindowDays = Integer.parseInt(dedupeWindowDays.trim());
    s.logging.level = logLevel.trim().toUpperCase(Locale.ROOT);
    return s.normalized();
  }

  /** One-line hint shown live above the buttons when acknowledgement will be required. */
  public String acknowledgementHint() {
    if (!requiresAcknowledgement()) {
      return "";
    }
    return "Risky values — tick \"I understand\" before saving.";
  }
}
