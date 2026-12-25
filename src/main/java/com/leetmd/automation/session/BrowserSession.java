package com.leetmd.automation.session;

import com.leetmd.core.error.BrowserLaunchException;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Owns the Playwright persistent browser context (ADR-004/005). The profile directory holds
 * cookies/localStorage only — it is never read by LeetMd, never uploaded, never logged.
 *
 * <p>Channel resolution: {@code "chromium"} → Playwright's bundled browser (used by automated tests
 * and as last-resort fallback); {@code "chrome"}/{@code "msedge"} → system browser via {@link
 * BrowserLocator}, with chrome→msedge fallback per ADR-005; nothing found → {@link
 * BrowserLaunchException} with an actionable message.
 */
public final class BrowserSession implements AutoCloseable {

  /** Immutable launch parameters (built from Settings by the wiring layer). */
  public record LaunchSpec(Path profileDir, String channel, boolean headless) {
    public LaunchSpec {
      if (profileDir == null) {
        throw new IllegalArgumentException("profileDir is required");
      }
      if (channel == null || channel.isBlank()) {
        channel = "chrome";
      }
    }
  }

  private final LaunchSpec spec;
  private Playwright playwright;
  private BrowserContext context;
  private Page page;
  private String effectiveChannel;

  public BrowserSession(LaunchSpec spec) {
    this.spec = spec;
  }

  /** Launches (idempotent) and returns the persistent context. */
  public synchronized BrowserContext launch() throws BrowserLaunchException {
    if (context != null) {
      return context;
    }
    effectiveChannel = resolveChannel(spec.channel());
    try {
      Files.createDirectories(spec.profileDir());
      playwright = Playwright.create();
      BrowserType.LaunchPersistentContextOptions options =
          new BrowserType.LaunchPersistentContextOptions()
              .setHeadless(spec.headless())
              .setViewportSize(null)
              .setArgs(List.of("--start-maximized"));
      if (!"chromium".equalsIgnoreCase(effectiveChannel)) {
        options.setChannel(effectiveChannel);
      }
      context =
          playwright
              .chromium()
              .launchPersistentContext(spec.profileDir().toAbsolutePath(), options);
      page = context.pages().isEmpty() ? context.newPage() : context.pages().get(0);
      return context;
    } catch (RuntimeException | java.io.IOException e) {
      closeQuietly();
      throw interpret(spec, effectiveChannel, e);
    }
  }

  /** The active page; launches on demand. */
  public synchronized Page page() throws BrowserLaunchException {
    if (context == null) {
      launch();
    }
    return page;
  }

  public synchronized boolean isRunning() {
    // Persistent contexts own their browser process directly: context.browser() is always
    // null for them, so liveness = context still open.
    return context != null;
  }

  /** The channel actually used after fallback resolution (null-safe for diagnostics). */
  public synchronized String effectiveChannel() {
    return effectiveChannel;
  }

  /**
   * Resolves the configured channel with ADR-005 fallback: configured → (chrome only) msedge →
   * error. {@code "chromium"} never touches the system.
   */
  static String resolveChannel(String configured) throws BrowserLaunchException {
    return resolveChannel(configured, System.getProperty("os.name", ""), System.getenv());
  }

  /** Test seam: OS name and environment are injectable; existence still uses the real FS. */
  static String resolveChannel(String configured, String os, java.util.Map<String, String> env)
      throws BrowserLaunchException {
    String wanted = configured == null || configured.isBlank() ? "chrome" : configured;
    if ("chromium".equalsIgnoreCase(wanted)) {
      return "chromium";
    }
    if (BrowserLocator.find(wanted, os, env).isPresent()) {
      return wanted;
    }
    if ("chrome".equalsIgnoreCase(wanted)) {
      if (BrowserLocator.find("msedge", os, env).isPresent()) {
        return "msedge";
      }
      throw new BrowserLaunchException(
          "No supported browser found. Install Google Chrome or Microsoft Edge, or switch "
              + "Settings → Browser channel to \"chromium\" (bundled browser) to continue. "
              + "Looked for Chrome at the standard install locations for this OS.");
    }
    throw new BrowserLaunchException(
        "Microsoft Edge not found at its standard install locations. Install Edge, or switch "
            + "Settings → Browser channel to \"chrome\" or \"chromium\".");
  }

  /**
   * Maps low-level launch failures to actionable {@link BrowserLaunchException}s (error-code
   * convention §9.1). Package-private for direct unit tests — the message-keyword classification
   * must not depend on a real Chromium lock behaviour.
   */
  static BrowserLaunchException interpret(LaunchSpec spec, String effectiveChannel, Throwable e) {
    String msg = String.valueOf(e.getMessage());
    String lower = msg.toLowerCase(java.util.Locale.ROOT);
    if (lower.contains("process already running")
        || lower.contains("user data directory")
        || lower.contains("profile")) {
      return new BrowserLaunchException(
          "The browser profile is in use: "
              + spec.profileDir()
              + ". Close other LeetMd or browser instances using this profile and retry. "
              + "Original error: "
              + msg,
          e);
    }
    return new BrowserLaunchException(
        "Browser failed to start (channel="
            + effectiveChannel
            + ", headless="
            + spec.headless()
            + "): "
            + msg
            + ". On Linux, browser system libraries may be missing; try Settings → Browser "
            + "channel \"chromium\" or install your distro's browser dependencies.",
        e);
  }

  private void closeQuietly() {
    try {
      close();
    } catch (RuntimeException ignored) {
      // best-effort cleanup before surfacing the original error
    }
  }

  /** Closes context and Playwright; safe to call multiple times. */
  @Override
  public synchronized void close() {
    if (context != null) {
      try {
        context.close();
      } finally {
        context = null;
        page = null;
      }
    }
    if (playwright != null) {
      try {
        playwright.close();
      } finally {
        playwright = null;
      }
    }
  }
}
