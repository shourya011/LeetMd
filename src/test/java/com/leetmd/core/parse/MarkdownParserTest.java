package com.leetmd.core.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.ParsedProblem;
import com.leetmd.core.parse.MarkdownParser.ParseResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Structural parser tests — the MD-01…MD-27 matrix from TESTING.md §4 (extraction-level cases;
 * semantic rules live in ValidatorTest).
 */
class MarkdownParserTest {

  private final MarkdownParser parser = new MarkdownParser();

  private static Set<String> codes(ParseResult r) {
    return r.diagnostics().stream().map(Diagnostic::code).collect(Collectors.toSet());
  }

  private ParseResult fixture(String name) throws Exception {
    Path f = Path.of("src/test/resources/fixtures/md", name);
    return parser.parseFile(f);
  }

  @Test
  void md01ValidTwoProblemFileParsesCleanly() throws Exception {
    ParseResult r = fixture("valid-two-problem.md");
    assertEquals(2, r.problems().size());
    assertFalse(r.hasErrors(), () -> "unexpected errors: " + r.diagnostics());
    assertEquals(Set.of(), codes(r));
    ParsedProblem first = r.problems().get(0);
    assertEquals("Two Sum", first.title());
    assertEquals(1, first.titleLine());
    assertNotNull(first.solution());
    assertTrue(first.solution().code().contains("public int[] twoSum"));
    assertEquals("java", first.solution().info());
  }

  @Test
  void md02HashLineInsideFenceDoesNotSplitSections() throws Exception {
    ParseResult r = fixture("hash-in-code.md");
    assertEquals(2, r.problems().size(), "# comment in code must not start a section");
    ParsedProblem p0 = r.problems().get(0);
    assertTrue(p0.solution().code().startsWith("# a comment that looks like a heading"));
    assertEquals(Set.of(), codes(r));
  }

  @Test
  void md03TildeAndLongBacktickFences() {
    ParseResult tilde = parser.parse("# T\nLanguage: java\n~~~\nint x;\n~~~\n");
    assertEquals(1, tilde.problems().size());
    assertEquals("int x;", tilde.problems().get(0).solution().code());

    ParseResult longFence = parser.parse("# L\nLanguage: java\n````\nint x;\n```\nint y;\n````\n");
    assertEquals(1, longFence.problems().size());
    String code = longFence.problems().get(0).solution().code();
    assertTrue(code.contains("int x;"), code);
    assertTrue(code.contains("```"), "inner triple-backtick line preserved: " + code);
    assertTrue(code.contains("int y;"), code);
    assertEquals(0, longFence.diagnostics().size(), () -> longFence.diagnostics().toString());
  }

  @Test
  void md04PreambleWarnsButDoesNotAffectProblems() throws Exception {
    ParseResult r = fixture("preamble.md");
    assertEquals(1, r.problems().size());
    assertTrue(codes(r).contains("W_PREAMBLE_IGNORED"), codes(r)::toString);
    assertFalse(r.hasErrors());
  }

  @Test
  void md05CrlfAndBomParseIdentically(@TempDir Path dir) throws Exception {
    String content =
        Files.readString(Path.of("src/test/resources/fixtures/md/valid-two-problem.md"));
    byte[] crlf = ("\uFEFF" + content.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8);
    Path f = dir.resolve("crlf.md");
    Files.write(f, crlf);
    ParseResult r = parser.parseFile(f);
    assertEquals(2, r.problems().size());
    assertFalse(r.hasErrors());
    // code content must be LF-normalized and byte-faithful otherwise
    assertTrue(r.problems().get(0).solution().code().contains("\n"));
    assertFalse(r.problems().get(0).solution().code().contains("\r"));
  }

  @Test
  void md06InvalidUtf8Rejected(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("bad.md");
    Files.write(f, new byte[] {'#', ' ', 'X', '\n', (byte) 0xC3, 0x28});
    ParseResult r = parser.parseFile(f);
    assertTrue(r.problems().isEmpty());
    assertEquals(Set.of("E_BAD_ENCODING"), codes(r));
  }

  @Test
  void md07OversizedFileRejected(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("big.md");
    byte[] big = new byte[(int) MarkdownParser.MAX_FILE_BYTES + 1];
    java.util.Arrays.fill(big, (byte) 'a');
    Files.write(f, big);
    ParseResult r = parser.parseFile(f);
    assertEquals(Set.of("E_TOO_LARGE"), codes(r));
  }

  @Test
  void md08TooManyProblemsRejected() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < MarkdownParser.MAX_PROBLEMS + 1; i++) {
      sb.append("# P").append(i).append("\n\n");
    }
    ParseResult r = parser.parse(sb.toString());
    assertTrue(r.problems().isEmpty());
    assertEquals(Set.of("E_TOO_MANY_PROBLEMS"), codes(r));
  }

  @Test
  void md09EmptyAndWhitespaceOnlyFiles() {
    assertEquals(Set.of("E_NO_PROBLEMS"), codes(parser.parse("")));
    assertEquals(Set.of("E_NO_PROBLEMS"), codes(parser.parse("   \n\n \t \n")));
    assertEquals(Set.of("E_NO_PROBLEMS"), codes(parser.parse("just some prose\nno headings\n")));
  }

  @Test
  void md10HeadingOnlySectionEmitsSectionEmptyAndMissingCode() {
    ParseResult r = parser.parse("# Only Heading\n");
    assertEquals(1, r.problems().size());
    assertTrue(codes(r).contains("E_SECTION_EMPTY"), codes(r)::toString);
    assertTrue(codes(r).contains("E_MISSING_CODE"), codes(r)::toString);
  }

  @Test
  void md11MissingCodeBlockWithSiblingStillValid() throws Exception {
    ParseResult r = fixture("missing-code.md");
    assertEquals(2, r.problems().size());
    assertTrue(codes(r).contains("E_MISSING_CODE"));
    assertFalse(codes(r).contains("E_SECTION_EMPTY"), "metadata means section is not empty");
    // second problem unaffected
    assertFalse(r.problems().get(1).fences().isEmpty());
    assertTrue(
        r.diagnostics().stream().noneMatch(d -> d.sectionIndex() == 1 && d.isError()),
        "second section must have no errors");
  }

  @Test
  void md12EmptyFenceIsEEmptyCode() {
    ParseResult r = parser.parse("# E\nLanguage: java\n```java\n\n```\n");
    assertTrue(codes(r).contains("E_EMPTY_CODE"), codes(r)::toString);
  }

  @Test
  void md17DuplicateMetadataKeyIsError() {
    ParseResult r = parser.parse("# D\nLanguage: java\nLanguage: python\n```java\nx\n```\n");
    assertTrue(codes(r).contains("E_DUP_METADATA"), codes(r)::toString);
    // both lines retained in order; first value wins later
    assertEquals(2, r.problems().get(0).metadata().size());
  }

  @Test
  void md23UnknownMetadataKeyPreservedWithWarning() {
    ParseResult r =
        parser.parse(
            "# U\nProblem URL: https://leetcode.com/problems/u/\nLanguage: java\nPriority: high\n```java\nx\n```\n");
    assertTrue(codes(r).contains("W_UNKNOWN_METADATA_KEY"), codes(r)::toString);
    assertFalse(r.hasErrors());
    ParsedProblem p = r.problems().get(0);
    assertTrue(p.metadata().stream().anyMatch(m -> "Priority".equals(m.rawKey())));
    assertTrue(p.metadata().stream().anyMatch(m -> m.canonicalKey() == null));
  }

  @Test
  void md24FirstFenceWinsAndExtraWarns() throws Exception {
    ParseResult r = fixture("extra-fence.md");
    assertEquals(1, r.problems().size());
    assertTrue(codes(r).contains("W_EXTRA_CODE_IGNORED"), codes(r)::toString);
    String code = r.problems().get(0).solution().code();
    assertTrue(code.contains("int solution;"));
    assertFalse(code.contains("must be ignored"));
    assertEquals(2, r.problems().get(0).fences().size());
  }

  @Test
  void md25UnicodeTitleAndCodeRoundTripByteExact() throws Exception {
    ParseResult r = fixture("unicode.md");
    assertFalse(r.hasErrors(), r.diagnostics()::toString);
    ParsedProblem p = r.problems().get(0);
    assertEquals("Ω Bestée Solution 🚀", p.title());
    String expected = "# 中文注释 — emoji 🚀\ns = \"héllo wörld\"\nprint(s)";
    assertEquals(expected, p.solution().code());
  }

  @Test
  void md26SubHeadingsDoNotStartNewProblems() {
    ParseResult r =
        parser.parse(
            "# One\nLanguage: java\n## Approach\nProse.\n```java\nx\n```\n\n# Two\nLanguage: java\n```java\ny\n```\n");
    assertEquals(2, r.problems().size());
    assertTrue(r.problems().get(0).solution().code().contains("x"));
  }

  @Test
  void md27MetadataValueMayContainColons() {
    ParseResult r = parser.parse("# N\nLanguage: java\nNotes: see 10:30 note\n```java\nx\n```\n");
    ParsedProblem p = r.problems().get(0);
    String notes =
        p.metadata().stream()
            .filter(m -> "notes".equals(m.canonicalKey()))
            .findFirst()
            .orElseThrow()
            .value();
    assertEquals("see 10:30 note", notes);
  }

  @Test
  void md28NotesCollectionSplitsIntoFiveProblems() throws Exception {
    // Regression (live run r-20261225-220729-678): a study-notes collection (numbered headings
    // + "LeetCode:" lines + one fence each, under a single collection H1) was parsed as ONE
    // problem titled "LeetCode --- Linked List Problems" with an invented slug -> LeetCode 404,
    // and every later fence warned W_EXTRA_CODE_IGNORED. It must split into 5 problems.
    ParseResult r = fixture("linked-list-notes.md");
    assertEquals(5, r.problems().size(), () -> "diagnostics: " + r.diagnostics());
    assertEquals(
        List.of(
            "Add Two Numbers",
            "Reverse Linked List",
            "Linked List Cycle",
            "Linked List Cycle II",
            "Palindrome Linked List"),
        r.problems().stream().map(ParsedProblem::title).toList());
    assertFalse(r.hasErrors(), r.diagnostics()::toString);
    assertFalse(
        codes(r).contains("W_EXTRA_CODE_IGNORED"),
        "each notes fence is its own problem's solution, not an extra: " + codes(r));
    String[] markers = {
      "add-two-numbers-marker",
      "reverse-linked-list-marker",
      "linked-list-cycle-marker",
      "linked-list-cycle-ii-marker",
      "palindrome-linked-list-marker"
    };
    for (int i = 0; i < markers.length; i++) {
      assertTrue(
          r.problems().get(i).solution().code().contains(markers[i]),
          "problem " + i + " keeps its own fence: " + r.problems().get(i).solution().code());
    }
  }

  @Test
  void md29NotesLanguageRecoveredFromSolutionHeading() {
    // Fence carries no info string: language comes from the "Java Solution" heading.
    ParseResult r =
        parser.parse(
            "# Collection\n\n1. Two Sum\n\nLeetCode: 1. Two Sum\n\nJava Solution\n\n"
                + "```\nclass Solution {}\n```\n");
    assertEquals(1, r.problems().size(), r.diagnostics()::toString);
    assertTrue(
        r.problems().get(0).metadata().stream()
            .anyMatch(m -> "language".equals(m.canonicalKey()) && "Java".equals(m.value())),
        "language injected from solution heading: " + r.problems().get(0).metadata());
  }

  @Test
  void md30NotesFileWithoutAnyH1Parses() {
    // Plain-text exports may have no '#' headings at all (collection title is plain text).
    ParseResult r =
        parser.parse(
            "LeetCode --- Linked List Problems\n\nSolutions are written in Java.\n\n"
                + "1. Add Two Numbers\n\nLeetCode: 2. Add Two Numbers\n\nJava Solution\n\n"
                + "```java\nclass Solution { A }\n```\n\n"
                + "2. Reverse Linked List\n\nLeetCode: 206. Reverse Linked List\n\nJava Solution\n\n"
                + "```java\nclass Solution { B }\n```\n");
    assertEquals(2, r.problems().size(), r.diagnostics()::toString);
    assertEquals("Add Two Numbers", r.problems().get(0).title());
    assertEquals("Reverse Linked List", r.problems().get(1).title());
    assertFalse(r.hasErrors(), r.diagnostics()::toString);
  }

  @Test
  void md31NumberedApproachStepsDoNotSplitStandardSection() {
    // Numbered steps inside a standard H1 section (no LeetCode line nearby) are prose, not
    // problem headings — standard sectioning must be untouched.
    ParseResult r =
        parser.parse(
            "# One\nLanguage: java\n## Approach\n1. First step.\n2. Second step.\n"
                + "```java\nx\n```\n\n# Two\nLanguage: java\n```java\ny\n```\n");
    assertEquals(2, r.problems().size());
    assertEquals("One", r.problems().get(0).title());
    assertTrue(r.problems().get(0).solution().code().contains("x"));
  }

  @Test
  void md32NumberedMarkerInsideFenceDoesNotSplitNotes() {
    // A numbered heading + "LeetCode:" line INSIDE a code fence is code, never a new problem.
    ParseResult r =
        parser.parse(
            "# Collection\n\n1. Real Problem\n\nLeetCode: 1. Real Problem\n\nJava Solution\n\n"
                + "```java\n// 1. Not A Problem\n// LeetCode: 999. Fake\nclass Solution {}\n```\n");
    assertEquals(1, r.problems().size(), r.diagnostics()::toString);
    assertEquals("Real Problem", r.problems().get(0).title());
    assertTrue(r.problems().get(0).solution().code().contains("LeetCode: 999. Fake"));
  }

  @Test
  void md35LeetCodeMarkdownLinkLineSuppliesTitleAndUrl() throws Exception {
    // Regression (live run r-20261225-221922-816): the user's file writes the LeetCode reference
    // as a markdown link — "LeetCode: [2. Add Two Numbers](https://.../add-two-numbers/)".
    // Titles came out as "[2. Add Two" with slug "2-add-two" -> LeetCode 404. The link text
    // (number stripped) is the title and the target is the problem URL.
    ParseResult r =
        parser.parse(
            "# Collection\n\n1. Add Two Numbers\n\n"
                + "LeetCode: [2. Add Two Numbers](https://leetcode.com/problems/add-two-numbers/)\n\n"
                + "Java Solution\n\n```java\nclass Solution {}\n```\n");
    assertEquals(1, r.problems().size(), r.diagnostics()::toString);
    assertEquals("Add Two Numbers", r.problems().get(0).title());
    assertTrue(
        r.problems().get(0).metadata().stream()
            .anyMatch(
                m ->
                    "problem-url".equals(m.canonicalKey())
                        && m.value().endsWith("/problems/add-two-numbers/")),
        "link target injected as Problem URL: " + r.problems().get(0).metadata());
  }

  @Test
  void md36WrappedLeetCodeMarkdownLinkJoinsContinuationLine() throws Exception {
    // Same link wrapped across two physical lines by the notes export:
    // "LeetCode: [2. Add Two" / "Numbers](https://...)". The continuation must join before
    // parsing or the title truncates to "[2. Add Two".
    ParseResult r =
        parser.parse(
            "# Collection\n\n1. Add Two Numbers\n\n"
                + "LeetCode: [2. Add Two\n"
                + "Numbers](https://leetcode.com/problems/add-two-numbers/)\n\n"
                + "Java Solution\n\n```java\nclass Solution {}\n```\n");
    assertEquals(1, r.problems().size(), r.diagnostics()::toString);
    assertEquals("Add Two Numbers", r.problems().get(0).title());
  }

  @Test
  void md37NumberedHeadingMarkdownLinkWithoutLeetCodeLine() {
    // Numbered heading that is itself a problem link (no separate "LeetCode:" line).
    ParseResult r =
        parser.parse(
            "# Collection\n\n1. [Add Two Numbers](https://leetcode.com/problems/add-two-numbers/)\n\n"
                + "```java\nclass Solution {}\n```\n");
    assertEquals(1, r.problems().size(), r.diagnostics()::toString);
    assertEquals("Add Two Numbers", r.problems().get(0).title());
  }

  @Test
  void languageMetadataIsCanonicalized() {
    ParseResult r =
        parser.parse(
            "# L\nProblem URL: https://leetcode.com/problems/l/\nlang: Python\n```py\nx\n```\n");
    ParsedProblem p = r.problems().get(0);
    assertTrue(
        p.metadata().stream()
            .anyMatch(m -> "language".equals(m.canonicalKey()) && "Python".equals(m.value())),
        "alias key 'lang' canonicalized, value preserved verbatim");
  }
}
