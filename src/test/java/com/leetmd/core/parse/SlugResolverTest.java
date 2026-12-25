package com.leetmd.core.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SlugResolverTest {

  @Test
  void urlWithTrailingSlash() {
    SlugResolver.Result r = SlugResolver.fromUrl("https://leetcode.com/problems/two-sum/");
    assertEquals("two-sum", r.slug());
    assertEquals(SlugResolver.Source.URL, r.source());
  }

  @Test
  void urlWithoutTrailingSlash() {
    assertEquals("two-sum", SlugResolver.fromUrl("https://leetcode.com/problems/two-sum").slug());
  }

  @Test
  void urlWithQueryAndFragment() {
    SlugResolver.Result r =
        SlugResolver.fromUrl("https://leetcode.com/problems/two-sum/?tab=submissions#mine");
    assertEquals("two-sum", r.slug());
    assertEquals(SlugResolver.Source.URL, r.source());
  }

  @Test
  void httpAndWwwAccepted() {
    assertEquals(
        "two-sum", SlugResolver.fromUrl("http://www.leetcode.com/problems/two-sum/").slug());
  }

  @Test
  void leetcodeCnRejectedWithClearReason() {
    SlugResolver.Result r = SlugResolver.fromUrl("https://leetcode.cn/problems/two-sum/");
    assertNull(r.slug());
    assertTrue(r.error().contains("leetcode.cn"), r.error());
  }

  @Test
  void nonLeetcodeHostRejected() {
    assertNull(SlugResolver.fromUrl("https://evil.example/problems/x/").slug());
  }

  @Test
  void fileSchemeRejected() {
    assertNull(SlugResolver.fromUrl("file:///etc/passwd").slug());
  }

  @Test
  void emptyUrlRejected() {
    assertNull(SlugResolver.fromUrl("  ").slug());
    assertNull(SlugResolver.fromUrl(null).slug());
  }

  @Test
  void titleDerivationHeuristic() {
    assertEquals("powx-n", SlugResolver.fromTitle("Pow(x, n)").slug());
    assertEquals("3sum", SlugResolver.fromTitle("3Sum").slug());
    assertEquals("two-sum", SlugResolver.fromTitle("Two Sum").slug());
    assertEquals(
        "two-sum-ii-input-array-is-sorted",
        SlugResolver.fromTitle("Two Sum II - Input Array Is Sorted").slug());
    assertEquals("spaces", SlugResolver.fromTitle("  Spaces  ").slug());
  }

  @Test
  void titleDerivationUnicodeKeepsLetters() {
    SlugResolver.Result r = SlugResolver.fromTitle("Ω Solution");
    assertNotNull(r.slug());
    assertFalse(r.slug().isEmpty());
    assertEquals(SlugResolver.Source.DERIVED, r.source());
  }

  @Test
  void titleDerivationFailsOnSymbolOnlyTitle() {
    SlugResolver.Result r = SlugResolver.fromTitle("!!!");
    assertNull(r.slug());
    assertTrue(r.error().contains("derive"), r.error());
  }

  @Test
  void resolvePrefersUrlOverTitle() {
    SlugResolver.Result r =
        SlugResolver.resolve("https://leetcode.com/problems/two-sum/", "Pow(x, n)");
    assertEquals("two-sum", r.slug());
    assertEquals(SlugResolver.Source.URL, r.source());
  }

  @Test
  void resolveDoesNotFallBackWhenUrlIsMalformed() {
    SlugResolver.Result r = SlugResolver.resolve("https://evil.example/problems/x/", "Two Sum");
    assertNull(r.slug(), "malformed URL must fail loudly, not derive from title");
  }

  @Test
  void resolveDerivesWhenUrlAbsent() {
    SlugResolver.Result r = SlugResolver.resolve(null, "Pow(x, n)");
    assertEquals("powx-n", r.slug());
    assertEquals(SlugResolver.Source.DERIVED, r.source());
  }
}
