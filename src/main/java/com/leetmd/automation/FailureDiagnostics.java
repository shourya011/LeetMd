package com.leetmd.automation;

import com.microsoft.playwright.Page;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Captures a failure bundle (screenshot + page HTML + URL + reason + timestamp) into the user's
 * diagnostics directory, for every unexpected interaction failure (NFR diagnostics / ADR-011).
 * Never throws and never captures page cookies or storage — screenshot and rendered HTML only; the
 * reason string is written by LeetMd and must not contain secrets (the logging redactor covers log
 * output; callers must not paste cookies here either).
 */
public final class FailureDiagnostics {

  private FailureDiagnostics() {}

  /** A captured bundle; all fields are safe to surface in the UI. */
  public record Bundle(Path dir, String url, String reason, Path screenshot, Path pageHtml) {}

  /**
   * Captures best-effort diagnostics for {@code reason} under {@code
   * runsDir}/diagnostics-&lt;ts&gt;/. Returns null only when even the directory cannot be created.
   */
  public static Bundle capture(Page page, Path runsDir, String reason) {
    Path dir;
    try {
      dir = runsDir.resolve("diagnostics-" + Instant.now().toString().replace(':', '-'));
      Files.createDirectories(dir);
    } catch (IOException e) {
      return null;
    }
    String url = "<unavailable>";
    Path screenshot = null;
    Path pageHtml = null;
    try {
      url = page.url();
    } catch (RuntimeException ignored) {
      // page closed — keep placeholder
    }
    try {
      screenshot = dir.resolve("screenshot.png");
      page.screenshot(new Page.ScreenshotOptions().setPath(screenshot));
    } catch (RuntimeException e) {
      screenshot = null;
    }
    try {
      pageHtml = dir.resolve("page.html");
      Files.writeString(pageHtml, page.content(), StandardCharsets.UTF_8);
    } catch (RuntimeException | IOException e) {
      pageHtml = null;
    }
    try {
      Files.writeString(dir.resolve("reason.txt"), reason + "\n", StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("url.txt"), url + "\n", StandardCharsets.UTF_8);
      Files.writeString(
          dir.resolve("bundle.json"),
          "{\"timestamp\":\""
              + Instant.now()
              + "\",\"reason\":"
              + jsonString(reason)
              + ",\"url\":"
              + jsonString(url)
              + "}\n",
          StandardCharsets.UTF_8);
    } catch (IOException ignored) {
      // partial bundle is still useful
    }
    return new Bundle(dir, url, reason, screenshot, pageHtml);
  }

  /** Lists diagnostics bundles newest-first (UI support / user bug reports). */
  public static List<Path> listBundles(Path runsDir) {
    List<Path> out = new ArrayList<>();
    try (var stream = Files.list(runsDir)) {
      stream
          .filter(p -> p.getFileName().toString().startsWith("diagnostics-"))
          .sorted((a, b) -> b.getFileName().toString().compareTo(a.getFileName().toString()))
          .forEach(out::add);
    } catch (IOException ignored) {
      // missing directory → no bundles
    }
    return out;
  }

  private static String jsonString(String s) {
    StringBuilder b = new StringBuilder("\"");
    for (char c : s.toCharArray()) {
      switch (c) {
        case '"' -> b.append("\\\"");
        case '\\' -> b.append("\\\\");
        case '\n' -> b.append("\\n");
        case '\r' -> b.append("\\r");
        case '\t' -> b.append("\\t");
        default -> {
          if (c < 0x20) {
            b.append(String.format("\\u%04x", (int) c));
          } else {
            b.append(c);
          }
        }
      }
    }
    return b.append('"').toString();
  }
}
