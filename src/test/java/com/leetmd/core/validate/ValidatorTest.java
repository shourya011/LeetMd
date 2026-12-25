package com.leetmd.core.validate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.ProblemEntry.EntryStatus;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.support.Pipeline;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Semantic validation tests — MD-13…MD-22 and friends from TESTING.md §4, plus entry construction
 * rules (labels, hashes, extras).
 */
class ValidatorTest {

  private static final String URL = "Problem URL: https://leetcode.com/problems/two-sum/\n";

  @Test
  void md13MissingLanguageIsError() {
    // no Language metadata AND no language on the fence info string
    Manifest m = Pipeline.process("# X\n" + URL + "```\nx\n```\n");
    assertTrue(Pipeline.hasCode(m, "E_MISSING_LANGUAGE"), Pipeline.codes(m)::toString);
    assertEquals(EntryStatus.INVALID, m.entries().get(0).status());
  }

  @Test
  void md14UnsupportedLanguageListsSupportedSet() throws Exception {
    Manifest m =
        Pipeline.processFile(Path.of("src/test/resources/fixtures/md/unsupported-language.md"));
    assertTrue(Pipeline.hasCode(m, "E_UNSUPPORTED_LANGUAGE"), Pipeline.codes(m)::toString);
    m.diagnostics().stream()
        .filter(d -> "E_UNSUPPORTED_LANGUAGE".equals(d.code()))
        .forEach(d -> assertTrue(d.message().contains("java"), d.message()));
    assertEquals(EntryStatus.INVALID, m.entries().get(0).status());
  }

  @Test
  void md15LanguageMetadataFenceConflict() throws Exception {
    Manifest m =
        Pipeline.processFile(Path.of("src/test/resources/fixtures/md/language-conflict.md"));
    assertTrue(Pipeline.hasCode(m, "E_LANGUAGE_CONFLICT"), Pipeline.codes(m)::toString);
    assertEquals(EntryStatus.INVALID, m.entries().get(0).status());
  }

  @Test
  void md16FenceInfoWithExtraWordsUsesFirstWord() {
    Manifest m = Pipeline.process("# X\n" + URL + "```java linenums=true\nx\n```\n");
    assertFalse(m.hasErrors(), m.diagnostics()::toString);
    assertEquals("java", m.entries().get(0).language());
    assertEquals(EntryStatus.OK, m.entries().get(0).status());
  }

  @Test
  void md18DuplicateSlugFirstWinsSecondSkipped() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/duplicates.md"));
    assertEquals(3, m.entries().size());
    assertEquals(EntryStatus.OK, m.entries().get(0).status());
    assertEquals(EntryStatus.SKIPPED_DUPLICATE, m.entries().get(1).status());
    assertEquals(EntryStatus.OK, m.entries().get(2).status());
    assertTrue(Pipeline.hasCode(m, "W_DUPLICATE_PROBLEM"), Pipeline.codes(m)::toString);
    assertEquals(2, m.okCount());
    assertEquals(1, m.skippedCount());
  }

  @Test
  void md19SameTitleDifferentUrlsBothKept() {
    Manifest m =
        Pipeline.process(
            "# Two Sum\nProblem URL: https://leetcode.com/problems/two-sum/\nLanguage: java\n```java\na\n```\n"
                + "# Two Sum\nProblem URL: https://leetcode.com/problems/two-sum-ii/\nLanguage: java\n```java\nb\n```\n");
    assertEquals(EntryStatus.OK, m.entries().get(0).status());
    assertEquals(EntryStatus.OK, m.entries().get(1).status());
    assertFalse(Pipeline.hasCode(m, "W_DUPLICATE_PROBLEM"));
  }

  @Test
  void md20DerivedSlugWarnsAndUsesHeuristic() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/derived-slug.md"));
    ProblemEntry e = m.entries().get(0);
    assertEquals("powx-n", e.slug());
    assertTrue(e.slugDerived());
    assertEquals(EntryStatus.OK, e.status(), "derived slug is a warning, not an error");
    assertTrue(Pipeline.hasCode(m, "W_SLUG_DERIVED"), Pipeline.codes(m)::toString);
  }

  @Test
  void md21UrlWithQueryAndFragmentStillResolves() {
    Manifest m =
        Pipeline.process(
            "# X\nProblem URL: https://leetcode.com/problems/two-sum/?tab=submissions#top\nLanguage: java\n```java\na\n```\n");
    ProblemEntry e = m.entries().get(0);
    assertEquals("two-sum", e.slug());
    assertEquals(SlugResolver.Source.URL, e.slugSource());
    assertFalse(e.slugDerived());
  }

  @Test
  void md22NonLeetcodeUrlIsErrorEvenWhenTitleCouldDerive() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/bad-url.md"));
    assertTrue(Pipeline.hasCode(m, "E_BAD_URL"), Pipeline.codes(m)::toString);
    ProblemEntry e = m.entries().get(0);
    assertEquals(EntryStatus.INVALID, e.status());
    assertNull(e.slug(), "must not silently fall back to title derivation");
  }

  @Test
  void md33NotesCollectionEntriesHaveCorrectSlugs() throws Exception {
    // Regression (live run r-20261225-220729-678): the linked-list study notes must yield the
    // five real LeetCode slugs (add-two-numbers, not leetcode-linked-list-problems), all OK.
    Manifest m =
        Pipeline.processFile(Path.of("src/test/resources/fixtures/md/linked-list-notes.md"));
    assertEquals(5, m.entries().size(), () -> "diagnostics: " + m.diagnostics());
    assertEquals(
        List.of(
            "add-two-numbers",
            "reverse-linked-list",
            "linked-list-cycle",
            "linked-list-cycle-ii",
            "palindrome-linked-list"),
        m.entries().stream().map(ProblemEntry::slug).toList());
    for (ProblemEntry e : m.entries()) {
      assertEquals(EntryStatus.OK, e.status(), e.title());
      assertEquals("java", e.language(), e.title());
      assertEquals("Java", e.leetCodeLabel(), e.title());
      assertTrue(e.slugDerived(), "no URL in notes format — slug derived from problem title");
    }
    assertTrue(Pipeline.hasCode(m, "W_SLUG_DERIVED"), Pipeline.codes(m)::toString);
    assertFalse(
        Pipeline.hasCode(m, "W_EXTRA_CODE_IGNORED"),
        "per-problem fences are solutions, not extras: " + Pipeline.codes(m));
    assertFalse(m.hasErrors(), m.diagnostics()::toString);
  }

  @Test
  void md34NotesLeetCodeUrlLineResolvesSlugFromUrl() {
    // "LeetCode: <url>" in notes format supplies the URL (slug source URL, no derivation warning).
    Manifest m =
        Pipeline.process(
            "# Study Collection\n\n1. Two Sum\n\n"
                + "LeetCode: https://leetcode.com/problems/two-sum/\n\nJava Solution\n\n"
                + "```java\nclass Solution {}\n```\n");
    assertEquals(1, m.entries().size(), () -> "diagnostics: " + m.diagnostics());
    ProblemEntry e = m.entries().get(0);
    assertEquals("two-sum", e.slug());
    assertEquals(SlugResolver.Source.URL, e.slugSource());
    assertFalse(e.slugDerived());
    assertEquals(EntryStatus.OK, e.status());
    assertFalse(Pipeline.hasCode(m, "W_SLUG_DERIVED"), Pipeline.codes(m)::toString);
  }

  @Test
  void md38WrappedLeetCodeLinkResolvesSlugFromUrl() {
    // Regression (live run r-20261225-221922-816): with the markdown-link LeetCode line
    // (wrapped across lines), the slug must come from the link target — "add-two-numbers",
    // source URL — never "2-add-two" derived from the truncated "[2. Add Two" title.
    Manifest m =
        Pipeline.process(
            "# Collection\n\n1. Add Two Numbers\n\n"
                + "LeetCode: [2. Add Two\n"
                + "Numbers](https://leetcode.com/problems/add-two-numbers/)\n\n"
                + "Java Solution\n\n```java\nclass Solution {}\n```\n");
    assertEquals(1, m.entries().size(), () -> "diagnostics: " + m.diagnostics());
    ProblemEntry e = m.entries().get(0);
    assertEquals("Add Two Numbers", e.title());
    assertEquals("add-two-numbers", e.slug());
    assertEquals(SlugResolver.Source.URL, e.slugSource());
    assertFalse(e.slugDerived());
    assertEquals(EntryStatus.OK, e.status());
    assertFalse(Pipeline.hasCode(m, "W_SLUG_DERIVED"), Pipeline.codes(m)::toString);
  }

  @Test
  void difficultyRecognizedAndUnrecognized() {
    Manifest ok =
        Pipeline.process("# X\n" + URL + "Language: java\nDifficulty: Easy\n```java\na\n```\n");
    assertFalse(Pipeline.hasCode(ok, "W_DIFFICULTY_UNRECOGNIZED"));

    Manifest bad =
        Pipeline.process(
            "# X\n" + URL + "Language: java\nDifficulty: Impossible\n```java\na\n```\n");
    assertTrue(Pipeline.hasCode(bad, "W_DIFFICULTY_UNRECOGNIZED"), Pipeline.codes(bad)::toString);
    assertEquals("Impossible", bad.entries().get(0).difficulty());
  }

  @Test
  void languageFromFenceOnlyWhenMetadataAbsent() {
    Manifest m = Pipeline.process("# X\n" + URL + "```python\nx = 1\n```\n");
    assertFalse(m.hasErrors(), m.diagnostics()::toString);
    assertEquals("python3", m.entries().get(0).language());
    assertEquals("Python3", m.entries().get(0).leetCodeLabel());
  }

  @Test
  void leetCodeLabelsMatchRegistry() {
    Manifest m =
        Pipeline.process(
            "# A\nProblem URL: https://leetcode.com/problems/a/\nLanguage: c++\n```cpp\nx\n```\n"
                + "# B\nProblem URL: https://leetcode.com/problems/b/\nLanguage: csharp\n```cs\nx\n```\n"
                + "# C\nProblem URL: https://leetcode.com/problems/c/\nLanguage: js\n```js\nx\n```\n");
    assertEquals("C++", m.entries().get(0).leetCodeLabel());
    assertEquals("C#", m.entries().get(1).leetCodeLabel());
    assertEquals("JavaScript", m.entries().get(2).leetCodeLabel());
  }

  @Test
  void codeIdentityHashIsStableAndHex() {
    Manifest m1 = Pipeline.process("# X\n" + URL + "Language: java\n```java\nclass S {}\n```\n");
    Manifest m2 = Pipeline.process("# X\n" + URL + "Language: java\n```java\nclass S {}\n```\n");
    Manifest m3 = Pipeline.process("# X\n" + URL + "Language: java\n```java\nclass T {}\n```\n");
    String h1 = m1.entries().get(0).codeSha256();
    assertTrue(h1.matches("[0-9a-f]{64}"), h1);
    assertEquals(h1, m2.entries().get(0).codeSha256());
    assertFalse(h1.equals(m3.entries().get(0).codeSha256()));
  }

  @Test
  void unknownMetadataExtrasPreserved() {
    Manifest m =
        Pipeline.process("# X\n" + URL + "Language: java\nPriority: high\n```java\na\n```\n");
    assertEquals("high", m.entries().get(0).extraMetadata().get("Priority"));
    assertEquals(EntryStatus.OK, m.entries().get(0).status());
  }

  @Test
  void validFixtureProducesTwoOkEntries() throws Exception {
    Manifest m =
        Pipeline.processFile(Path.of("src/test/resources/fixtures/md/valid-two-problem.md"));
    assertEquals(2, m.entries().size());
    assertEquals(2, m.okCount());
    assertEquals(0, m.invalidCount());
    assertEquals(Set.of(), Pipeline.codes(m));
    List<ProblemEntry> entries = m.entries();
    assertEquals("two-sum", entries.get(0).slug());
    assertEquals("valid-parentheses", entries.get(1).slug());
  }

  @Test
  void kataTenParsesFullyOk() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/kata-10.md"));
    assertEquals(10, m.entries().size());
    assertEquals(10, m.okCount(), () -> "unexpected diagnostics: " + m.diagnostics());
    assertEquals(Set.of(), Pipeline.codes(m));
    // language mix exercised
    Set<String> langs =
        m.entries().stream()
            .map(ProblemEntry::language)
            .collect(java.util.stream.Collectors.toSet());
    assertTrue(langs.containsAll(Set.of("java", "python3", "cpp", "javascript")), langs::toString);
  }

  @Test
  void adversarialFixtureNeverThrowsAndFlagsTraversalUrl() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/adversarial.md"));
    assertTrue(Pipeline.hasCode(m, "E_BAD_URL"), Pipeline.codes(m)::toString);
    // traversal-shaped metadata values never become filesystem paths or slugs
    for (ProblemEntry e : m.entries()) {
      if (e.slug() != null) {
        assertFalse(e.slug().contains(".."), e.slug());
        assertFalse(e.slug().contains("/"), e.slug());
      }
    }
    // the payload inside the code fence stays opaque code
    ProblemEntry payload = m.entries().get(1);
    assertTrue(payload.code().contains("not metadata: Language: Brainfuck"));
    assertEquals(EntryStatus.OK, payload.status());
  }
}
