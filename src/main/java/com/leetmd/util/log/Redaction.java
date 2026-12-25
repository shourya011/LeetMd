package com.leetmd.util.log;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Pure redaction helpers (ARCHITECTURE.md §11, NFR-01). Central place that decides what may never
 * reach a log line, a report, or any other file. Unit-tested; the Logback converter is a thin
 * wrapper around {@link #redact(String)}.
 */
public final class Redaction {

  /** Replacement substituted for any secret-looking value. */
  public static final String MASK = "***REDACTED***";

  /**
   * Sensitive {@code key = value} / {@code key: value} pairs. Keys are matched case-insensitively
   * as whole words so ordinary settings (e.g. {@code lang=java}) are untouched.
   */
  private static final Pattern KEY_VALUE_SECRETS =
      Pattern.compile(
          "(?i)\\b(LEETCODE_SESSION|csrftoken|csrf[-_]token|sessionid|session[-_]id|authorization|"
              + "password|passwd|secret|api[-_]?key|access[-_]?token|refresh[-_]?token|token)"
              + "\\b\\s*[=:]\\s*\\S+");

  /** Full Cookie / Set-Cookie header values. */
  private static final Pattern COOKIE_HEADERS =
      Pattern.compile("(?i)(\\b(?:cookie|set-cookie)\\s*:\\s*).+");

  /** {@code Authorization: Bearer <jwt-ish>} values not caught by the key=value rule. */
  private static final Pattern BEARER = Pattern.compile("(?i)(\\bbearer\\s+)[A-Za-z0-9._\\-]+");

  /** Bare JWT-shaped strings (three dot-separated base64url segments). */
  private static final Pattern JWT =
      Pattern.compile("\\beyJ[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}");

  private static final List<Pattern> PATTERNS =
      List.of(KEY_VALUE_SECRETS, COOKIE_HEADERS, BEARER, JWT);

  private Redaction() {}

  /** Returns {@code input} with every secret-looking substring replaced by {@link #MASK}. */
  public static String redact(String input) {
    if (input == null || input.isEmpty()) {
      return input;
    }
    String out = input;
    // Order matters: mask bearer tokens before the key=value rule can consume only the
    // word "Bearer" and leave the token behind (see RedactionTest.masksBearerTokens).
    out = BEARER.matcher(out).replaceAll("$1" + MASK);
    out = KEY_VALUE_SECRETS.matcher(out).replaceAll("$1=" + MASK);
    out = COOKIE_HEADERS.matcher(out).replaceAll("$1" + MASK);
    out = JWT.matcher(out).replaceAll(MASK);
    return out;
  }

  /** True when the text contains anything this class would mask (used by tests). */
  public static boolean containsSecret(String input) {
    if (input == null) {
      return false;
    }
    for (Pattern p : PATTERNS) {
      if (p.matcher(input).find()) {
        return true;
      }
    }
    return false;
  }
}
