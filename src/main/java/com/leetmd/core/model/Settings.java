package com.leetmd.core.model;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * User settings, persisted as {@code settings.json} (ARCHITECTURE.md §10.2). Plain Jackson POJO
 * (not a record) so unknown fields from newer schema versions are preserved on rewrite — forward
 * compatibility without migrations. All defaults are the cautious ones from ADR-012.
 */
public final class Settings {

  /** Current schema version written by this build. */
  public static final int SCHEMA_VERSION = 1;

  /** Confirmation gate modes (FR-12). */
  public static final String CONFIRM_BATCH = "batch";

  public static final String CONFIRM_EACH = "each";

  public int schemaVersion = SCHEMA_VERSION;

  public Browser browser = new Browser();
  public Submission submission = new Submission();
  public Retry retry = new Retry();
  public Logging logging = new Logging();

  public int verdictTimeoutSeconds = 120;
  public int dedupeWindowDays = 30;

  /** Unknown fields from future schemas, preserved verbatim on save. */
  private Map<String, JsonNode> extra = new LinkedHashMap<>();

  public static Settings defaults() {
    return new Settings();
  }

  /**
   * Returns a copy whose values are guaranteed to be within safe bounds: unknown confirmation mode
   * or out-of-range numbers fall back to defaults instead of being trusted blindly (input
   * validation at the persistence boundary).
   */
  public Settings normalized() {
    Settings s = new Settings();
    s.schemaVersion = SCHEMA_VERSION;
    if (browser != null) {
      String channel = browser.channel == null ? "" : browser.channel.trim().toLowerCase();
      s.browser.channel =
          channel.isEmpty()
                  || channel.equals("chrome")
                  || channel.equals("msedge")
                  || channel.equals("chromium")
              ? (channel.isEmpty() ? "chrome" : channel)
              : "chrome";
      s.browser.headless = browser.headless;
    }
    if (submission != null) {
      s.submission.runBeforeSubmit = submission.runBeforeSubmit;
      s.submission.confirmationMode =
          CONFIRM_EACH.equals(submission.confirmationMode) ? CONFIRM_EACH : CONFIRM_BATCH;
      s.submission.minDelaySeconds = inRange(submission.minDelaySeconds, 5, 600, 20);
      s.submission.maxPerRun = inRange(submission.maxPerRun, 1, 500, 50);
      s.submission.maxConsecutiveFailures = inRange(submission.maxConsecutiveFailures, 1, 50, 3);
    }
    if (retry != null) {
      s.retry.maxAttempts = inRange(retry.maxAttempts, 0, 10, 2);
      s.retry.backoffSeconds = inRange(retry.backoffSeconds, 1, 120, 5);
    }
    if (logging != null && logging.level != null) {
      String lvl = logging.level.trim().toUpperCase();
      s.logging.level =
          lvl.equals("DEBUG") || lvl.equals("INFO") || lvl.equals("WARN") || lvl.equals("ERROR")
              ? lvl
              : "INFO";
    }
    s.verdictTimeoutSeconds = inRange(verdictTimeoutSeconds, 10, 600, 120);
    s.dedupeWindowDays = inRange(dedupeWindowDays, 0, 3650, 30);
    s.extra = new LinkedHashMap<>(extra);
    return s;
  }

  private static int inRange(int value, int min, int max, int fallback) {
    if (value < min || value > max) {
      return fallback;
    }
    return value;
  }

  @JsonAnySetter
  public void putExtra(String key, JsonNode value) {
    extra.put(key, value);
  }

  @JsonAnyGetter
  public Map<String, JsonNode> getExtra() {
    return extra;
  }

  public static final class Browser {
    /** "chrome" (default), "msedge", or "chromium" (tests / bundled browser). */
    public String channel = "chrome";

    /** Headed in production (ADR-004/018); tests may enable headless against fixtures. */
    public boolean headless = false;
  }

  public static final class Submission {
    /** Run the code in the editor before submitting (user setting, default off). */
    public boolean runBeforeSubmit = false;

    /** {@link #CONFIRM_BATCH} or {@link #CONFIRM_EACH}. */
    public String confirmationMode = CONFIRM_BATCH;

    public int minDelaySeconds = 20;
    public int maxPerRun = 50;
    public int maxConsecutiveFailures = 3;
  }

  public static final class Retry {
    public int maxAttempts = 2;
    public int backoffSeconds = 5;
  }

  public static final class Logging {
    public String level = "INFO";
  }
}
