package com.leetmd.core.parse;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves the LeetCode problem slug from a URL or, failing that, derives it from the title
 * (PROJECT_BRIEF §8.4). Derived slugs are flagged so the preview can surface them.
 */
public final class SlugResolver {

  /** Where the slug came from. */
  public enum Source {
    URL,
    DERIVED
  }

  /**
   * @param slug resolved slug or {@code null} when resolution failed
   * @param source where it came from (meaningless when {@code slug == null})
   * @param error human-readable failure reason when {@code slug == null}
   */
  public record Result(String slug, Source source, String error) {
    static Result fail(String error) {
      return new Result(null, null, error);
    }
  }

  /**
   * Accepted URL shape: {@code https://leetcode.com/problems/<slug>/} with optional scheme variant
   * http, optional {@code www.}, optional trailing slash, query and fragment (spec §8.3 table /
   * §8.4).
   */
  private static final Pattern PROBLEM_URL =
      Pattern.compile(
          "^https?://(www\\.)?leetcode\\.com/problems/([A-Za-z0-9][A-Za-z0-9-]*)/?(?:[?#].*)?$",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern SLUG_CHARS = Pattern.compile("[A-Za-z0-9-]+");

  private SlugResolver() {}

  /** Resolves from a {@code Problem URL} metadata value. */
  public static Result fromUrl(String url) {
    if (url == null || url.isBlank()) {
      return Result.fail("Problem URL is empty");
    }
    String trimmed = url.trim();
    Matcher m = PROBLEM_URL.matcher(trimmed);
    if (!m.matches()) {
      if (trimmed.toLowerCase(Locale.ROOT).contains("leetcode.cn")) {
        return Result.fail(
            "leetcode.cn URLs are not supported yet (MVP is leetcode.com only): " + trimmed);
      }
      return Result.fail("Not a leetcode.com problem URL: " + trimmed);
    }
    String slug = m.group(2);
    if (!SLUG_CHARS.matcher(slug).matches()) {
      return Result.fail("Unsupported characters in problem URL: " + trimmed);
    }
    return new Result(slug, Source.URL, null);
  }

  /**
   * Derives a slug from the title (spec §8.4): lowercase; strip punctuation/symbols (keep letters,
   * digits, whitespace); replace each whitespace run with a single {@code -}; trim leading/trailing
   * {@code -}. Examples: {@code Pow(x, n)} → {@code powx-n}, {@code Two Sum II - Input Array Is
   * Sorted} → {@code two-sum-ii-input-array-is-sorted}.
   */
  public static Result fromTitle(String title) {
    if (title == null || title.isBlank()) {
      return Result.fail("Problem title is empty");
    }
    // Markdown links ("[2. Add Two Numbers](https://...)") slugify from their link TEXT only —
    // keeping the target's letters would glue URL fragments into the slug.
    String cleaned =
        title
            .replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1")
            .replaceAll("\\]\\([^)]*\\)", "")
            .replaceAll("^\\[", "")
            .replaceAll("\\]$", "");
    String slug =
        cleaned
            .trim()
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}\\s]+", "")
            .replaceAll("\\s+", "-")
            .replaceAll("^-+|-+$", "");
    if (slug.isEmpty()) {
      return Result.fail("Cannot derive a problem slug from title: \"" + title + "\"");
    }
    return new Result(slug, Source.DERIVED, null);
  }

  /** URL wins when present; otherwise derive from title (spec §8.4). */
  public static Result resolve(String url, String title) {
    if (url != null && !url.isBlank()) {
      Result fromUrl = fromUrl(url);
      if (fromUrl.slug() != null) {
        return fromUrl;
      }
      // A malformed URL is an error even if the title could derive a slug: silently falling
      // back would submit to the wrong problem.
      return fromUrl;
    }
    return fromTitle(title);
  }

  /** Convenience for callers that only care about success. */
  public static Optional<String> slugOrEmpty(Result r) {
    return Optional.ofNullable(r.slug());
  }
}
