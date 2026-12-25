package com.leetmd.core.parse;

import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.ErrorCode;
import com.leetmd.core.model.ParsedProblem;
import com.leetmd.core.model.ParsedProblem.Fence;
import com.leetmd.core.model.ParsedProblem.MetaLine;
import com.leetmd.core.model.WarningCode;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Heading;
import org.commonmark.node.Node;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

/**
 * Markdown → structured problems (ARCHITECTURE.md §5, PROJECT_BRIEF §8). Pure function of text: no
 * I/O beyond {@link #parseFile(Path)}, no side effects, all diagnostics collected (never fail-fast
 * per problem).
 *
 * <p>Sectioning uses the CommonMark AST (CLAUDE.md rule A2 — never line-regex splitting), while
 * metadata lines and raw fence content are sliced from the source with explicit, tested rules so
 * code stays byte-faithful (up to CommonMark fence-indent stripping). Notes-collection files
 * (§8.10: numbered headings + "LeetCode:" lines, one fence each) are split at those AST-bounded
 * candidate lines instead of H1s; markers inside fences never split.
 */
public final class MarkdownParser {

  public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
  public static final int MAX_PROBLEMS = 500;

  private static final Pattern META_LINE =
      Pattern.compile("^([A-Za-z][A-Za-z0-9_-]*(?:\\s+[A-Za-z][A-Za-z0-9_-]*)*)\\s*:\\s*(.+)$");

  private static final Pattern HTML_COMMENT_LINE = Pattern.compile("^\\s*<!--.*-->\\s*$");
  private static final Pattern HTML_COMMENT_BLOCK = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

  // ---- Notes-collection format (PROJECT_BRIEF §8.10) -------------------------------------------
  // Study-notes exports (e.g. generated solution collections) often do NOT use one H1 per
  // problem. Instead each problem is a numbered heading followed by a "LeetCode: ..." line and
  // its own fenced solution under a "<Language> Solution" sub-heading:
  //
  //   1. Add Two Numbers
  //   LeetCode: 2. Add Two Numbers
  //   Approach ...
  //   Java Solution
  //   ```java ... ```
  //
  // Detection is anchored on AST fence spans (A2): a candidate line inside a fence never counts,
  // and a candidate only counts when a fence follows it before the next candidate.
  private static final Pattern NUMBERED_HEADING =
      Pattern.compile(
          "^\\s{0,3}(?:#{1,6}\\s*)?(?:Problem\\s+)?\\d+\\s*[.):]\\s+(.+?)\\s*$",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern LEETCODE_LINE =
      Pattern.compile(
          "^\\s{0,3}(?:#{1,6}\\s*)?\\*{0,2}\\s*LeetCode\\b",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern SOLUTION_LANG_HEADING =
      Pattern.compile(
          "^\\s{0,3}(?:#{1,6}\\s*)?\\*{0,2}\\s*([A-Za-z][A-Za-z+#]*)\\s+(?:Solution|Code)\\b.*$",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern SOLUTION_IN_LANG_HEADING =
      Pattern.compile(
          "^\\s{0,3}(?:#{1,6}\\s*)?\\*{0,2}\\s*(?:Solution|Code)\\s+(?:in|using)\\s+"
              + "([A-Za-z][A-Za-z+#]*)\\b.*$",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern COLLECTION_LANG =
      Pattern.compile(
          "(?i)\\b(?:solutions?\\s+(?:are\\s+)?(?:written\\s+in|implemented\\s+in|in)"
              + "|(?:written|implemented)\\s+in)\\s+([A-Za-z][A-Za-z+#]*)");

  private static final Pattern NUMBER_PREFIX =
      Pattern.compile("^(\\d+)\\s*[.)\\-:]?\\s+(.+)$");

  /** Markdown link `[text](target)` — notes files often write the LeetCode reference as a link. */
  private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]]+)\\]\\(([^)]*)\\)");

  /** Result of a full parse: problems plus every diagnostic found. */
  public record ParseResult(List<ParsedProblem> problems, List<Diagnostic> diagnostics) {

    public boolean hasErrors() {
      return diagnostics.stream().anyMatch(Diagnostic::isError);
    }
  }

  /** Reads, validates size/encoding, and parses a file. Real I/O failures propagate. */
  public ParseResult parseFile(Path file) throws IOException {
    byte[] bytes = Files.readAllBytes(file);
    if (bytes.length > MAX_FILE_BYTES) {
      return new ParseResult(
          List.of(),
          List.of(
              Diagnostic.fileError(
                  ErrorCode.E_TOO_LARGE,
                  "File is " + bytes.length + " bytes; limit is " + MAX_FILE_BYTES)));
    }
    String text;
    try {
      text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(bytes))
              .toString();
    } catch (CharacterCodingException e) {
      return new ParseResult(
          List.of(),
          List.of(Diagnostic.fileError(ErrorCode.E_BAD_ENCODING, "File is not valid UTF-8")));
    }
    if (text.startsWith("\uFEFF")) {
      text = text.substring(1);
    }
    return parse(text);
  }

  /** Core parse (text already decoded by the caller). */
  public ParseResult parse(String text) {
    List<Diagnostic> diagnostics = new ArrayList<>();
    String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
    String[] lines = normalized.split("\n", -1);

    Node doc =
        Parser.builder()
            .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
            .build()
            .parse(normalized);

    // 1. Locate every fenced code block in the document (1-based lines). AST fence spans are
    // the authority for "inside code": section markers inside a fence never count (A2).
    List<FenceSpan> allFences = new ArrayList<>();
    collectFences(doc, lines, allFences);
    allFences.sort((a, b) -> Integer.compare(a.openLine(), b.openLine()));

    // 2. Sectioning: top-level H1 headings (AST guarantees fences don't yield headings),
    // unless the document is a notes collection (§8.10) — numbered problem headings with
    // "LeetCode:" lines outside fences, each followed by its own solution fence.
    List<Integer> headingLines = new ArrayList<>(); // 1-based
    List<String> headingTitles = new ArrayList<>();
    for (Node child = doc.getFirstChild(); child != null; child = child.getNext()) {
      if (child instanceof Heading h && h.getLevel() == 1) {
        int line = h.getSourceSpans().isEmpty() ? -1 : h.getSourceSpans().get(0).getLineIndex() + 1;
        headingLines.add(line);
        headingTitles.add(plainText(h));
      }
    }

    Set<Integer> fenceLines = fenceCoveredLines(allFences, lines.length);
    List<NotesStart> notesStarts = detectNotesStarts(lines, fenceLines, allFences);
    boolean useNotes = useNotesFormat(notesStarts, headingLines, allFences);

    if (!useNotes && headingLines.isEmpty()) {
      diagnostics.add(
          Diagnostic.fileError(
              ErrorCode.E_NO_PROBLEMS, "No level-1 headings found — nothing to parse"));
      return new ParseResult(List.of(), diagnostics);
    }
    int problemCount = useNotes ? notesStarts.size() : headingLines.size();
    if (problemCount > MAX_PROBLEMS) {
      diagnostics.add(
          Diagnostic.fileError(
              ErrorCode.E_TOO_MANY_PROBLEMS,
              "Document has " + problemCount + " problems; limit is " + MAX_PROBLEMS));
      return new ParseResult(List.of(), diagnostics);
    }

    // 3. Preamble (content before first problem): warn only when non-empty after comment
    // stripping. In notes mode the collection header/intro lands here.
    int firstProblemLine = useNotes ? notesStarts.get(0).line() : headingLines.get(0);
    StringBuilder preamble = new StringBuilder();
    for (int i = 0; i < firstProblemLine - 1 && i < lines.length; i++) {
      preamble.append(lines[i]).append('\n');
    }
    if (!HTML_COMMENT_BLOCK.matcher(preamble).replaceAll("").trim().isEmpty()) {
      diagnostics.add(
          Diagnostic.fileWarning(
              WarningCode.W_PREAMBLE_IGNORED,
              "Content before the first problem is ignored (line 1)"));
    }

    // 4. Per-section extraction.
    List<ParsedProblem> problems = new ArrayList<>();
    if (useNotes) {
      LangHint collectionLang = detectCollectionLanguage(lines, firstProblemLine - 1);
      for (int s = 0; s < notesStarts.size(); s++) {
        NotesStart start = notesStarts.get(s);
        int endLine =
            s + 1 < notesStarts.size() ? notesStarts.get(s + 1).line() - 1 : lines.length;
        List<MetaLine> injected =
            injectedMetadata(lines, start, endLine, allFences, collectionLang);
        parseSection(
            s,
            start.title(),
            start.line(),
            endLine,
            lines,
            allFences,
            injected,
            problems,
            diagnostics);
      }
    } else {
      for (int s = 0; s < headingLines.size(); s++) {
        int startLine = headingLines.get(s);
        int endLine = s + 1 < headingLines.size() ? headingLines.get(s + 1) - 1 : lines.length;
        parseSection(
            s,
            headingTitles.get(s),
            startLine,
            endLine,
            lines,
            allFences,
            List.of(),
            problems,
            diagnostics);
      }
    }

    return new ParseResult(List.copyOf(problems), diagnostics);
  }

  // ---------------------------------------------------------------- section extraction

  private record FenceSpan(int openLine, int closeLine) {}

  /** Notes-format problem start (§8.10): 1-based line, resolved title, optional URL from the
   *  "LeetCode:" line (null when the line carried a number/title instead). */
  private record NotesStart(int line, String title, String leetcodeUrl) {}

  /** Parsed "LeetCode:" line: optional problem number, title remainder, or a bare URL. */
  private record LeetCodeRef(String number, String title, String url) {}

  /** A language word found in prose (solution heading / collection intro) with its line. */
  private record LangHint(String word, int line) {}

  private void collectFences(Node node, String[] lines, List<FenceSpan> out) {
    if (node instanceof FencedCodeBlock f && !f.getSourceSpans().isEmpty()) {
      int open = f.getSourceSpans().get(0).getLineIndex() + 1;
      out.add(new FenceSpan(open, findClosingFence(open, lines)));
    }
    for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
      collectFences(child, lines, out);
    }
  }

  private void parseSection(
      int index,
      String title,
      int startLine,
      int endLine,
      String[] lines,
      List<FenceSpan> allFences,
      List<MetaLine> injected,
      List<ParsedProblem> out,
      List<Diagnostic> diagnostics) {

    List<FenceSpan> sectionFences =
        allFences.stream()
            .filter(f -> f.openLine() > startLine && f.openLine() <= endLine)
            .toList();

    int firstFenceOpen = sectionFences.isEmpty() ? -1 : sectionFences.get(0).openLine();

    // --- metadata: lines after H1 and before the first fence (blank/comment lines skipped)
    List<MetaLine> metadata = new ArrayList<>();
    Set<String> seenKnown = new HashSet<>();
    int metaEnd = firstFenceOpen > 0 ? firstFenceOpen - 1 : endLine;
    for (int ln = startLine + 1; ln <= metaEnd && ln <= lines.length; ln++) {
      String raw = lines[ln - 1];
      if (raw.isBlank() || HTML_COMMENT_LINE.matcher(raw).matches()) {
        continue;
      }
      Matcher m = META_LINE.matcher(raw);
      if (!m.matches()) {
        continue; // ordinary prose or sub-heading — not metadata, not an error
      }
      String rawKey = m.group(1).trim();
      String value = m.group(2).trim();
      String canonical = canonicalKey(rawKey);
      if (canonical == null) {
        diagnostics.add(
            Diagnostic.warning(
                WarningCode.W_UNKNOWN_METADATA_KEY,
                index,
                title,
                ln,
                "Unknown metadata key \"" + rawKey + "\" preserved but not interpreted"));
      } else if (!seenKnown.add(canonical)) {
        diagnostics.add(
            Diagnostic.error(
                ErrorCode.E_DUP_METADATA,
                index,
                title,
                ln,
                "Duplicate metadata key \"" + rawKey + "\" (only the first value is used)"));
      }
      metadata.add(new MetaLine(rawKey, canonical, value, ln));
    }

    // --- injected metadata (notes format only): URL / language recovered from the
    // "LeetCode:" line, a "<Language> Solution" heading, or the collection intro. Injected
    // lines never duplicate a key the section itself declares (checked by the caller).
    if (!injected.isEmpty()) {
      metadata.addAll(injected);
      metadata.sort(java.util.Comparator.comparingInt(MetaLine::line));
    }

    // --- fences: first is the solution, the rest warn
    List<Fence> fences = new ArrayList<>();
    for (int i = 0; i < sectionFences.size(); i++) {
      FenceSpan span = sectionFences.get(i);
      String openRaw = lines[span.openLine() - 1];
      int closeLine =
          span.closeLine() > 0 ? span.closeLine() : endLine + 1; // +1 → content to section end
      String code = sliceFenceContent(lines, span.openLine(), closeLine, openRaw);
      fences.add(new Fence(fenceInfo(openRaw), code, span.openLine()));
      if (i > 0) {
        diagnostics.add(
            Diagnostic.warning(
                WarningCode.W_EXTRA_CODE_IGNORED,
                index,
                title,
                span.openLine(),
                "Extra code block ignored — the first block is the solution"));
      }
    }

    // --- structural checks
    if (isSectionEmpty(lines, startLine, endLine)) {
      diagnostics.add(
          Diagnostic.error(
              ErrorCode.E_SECTION_EMPTY, index, title, startLine, "Heading has no content"));
    }
    if (fences.isEmpty()) {
      diagnostics.add(
          Diagnostic.error(
              ErrorCode.E_MISSING_CODE,
              index,
              title,
              startLine,
              "No fenced code block found for this problem"));
    } else if (fences.get(0).code().isBlank()) {
      diagnostics.add(
          Diagnostic.error(
              ErrorCode.E_EMPTY_CODE,
              index,
              title,
              fences.get(0).line(),
              "Solution code block is empty"));
    }

    out.add(new ParsedProblem(index, title, startLine, List.copyOf(metadata), List.copyOf(fences)));
  }

  private static boolean isSectionEmpty(String[] lines, int startLine, int endLine) {
    for (int ln = startLine + 1; ln <= endLine && ln <= lines.length; ln++) {
      String raw = lines[ln - 1];
      if (raw.isBlank() || HTML_COMMENT_LINE.matcher(raw).matches()) {
        continue;
      }
      return false; // any real content (metadata, prose, headings) → not empty
    }
    return true;
  }

  // ---------------------------------------------------------------- notes format (§8.10)

  /** Every line covered by a fence span (opener through closer; unclosed fences run to EOF). */
  private static Set<Integer> fenceCoveredLines(List<FenceSpan> fences, int lineCount) {
    Set<Integer> covered = new HashSet<>();
    for (FenceSpan f : fences) {
      int close = f.closeLine() > 0 ? f.closeLine() : lineCount;
      for (int ln = f.openLine(); ln <= close && ln <= lineCount; ln++) {
        covered.add(ln);
      }
    }
    return covered;
  }

  /**
   * Notes-format problem starts outside fences (§8.10): numbered headings backed by a nearby
   * "LeetCode:" line, or bare "LeetCode:" lines. A candidate survives only when a fence follows
   * it before the next candidate — recap tables and approach step-lists therefore never split.
   */
  private List<NotesStart> detectNotesStarts(
      String[] lines, Set<Integer> fenceLines, List<FenceSpan> fences) {
    List<NotesStart> out = new ArrayList<>();
    for (int ln = 1; ln <= lines.length; ln++) {
      if (fenceLines.contains(ln)) {
        continue;
      }
      // Join continuation line(s) when a markdown link wraps across lines
      // ("LeetCode: [2. Add Two" + "Numbers](url)") — otherwise titles truncate mid-link.
      String raw = joinedLine(lines, fenceLines, ln);
      Matcher numbered = NUMBERED_HEADING.matcher(raw);
      if (numbered.matches()) {
        String title = cleanTitle(numbered.group(1));
        if (title.isBlank() || title.length() > 100) {
          continue;
        }
        LeetCodeRef ref = findLeetCodeRef(lines, fenceLines, ln);
        if (ref == null) {
          ref = refFromMarkdownLink(raw); // numbered heading that is itself a problem link
        }
        if (ref == null) {
          continue; // numbered step in prose, not a problem heading
        }
        String resolved = ref.title().isBlank() ? title : cleanTitle(ref.title());
        if (resolved.isBlank() || resolved.length() > 100) {
          resolved = title;
        }
        out.add(new NotesStart(ln, resolved, ref.url()));
        continue;
      }
      LeetCodeRef ref = parseLeetCodeLine(raw);
      if (ref == null) {
        continue;
      }
      // The "LeetCode:" line belonging to the numbered candidate just above (no fence between).
      if (!out.isEmpty()) {
        int lastLine = out.get(out.size() - 1).line();
        final int currentLine = ln; // effectively-final copy for the lambda below
        boolean fenceBetween =
            fences.stream().anyMatch(f -> f.openLine() > lastLine && f.openLine() < currentLine);
        if (!fenceBetween && ln - lastLine <= 10) {
          continue;
        }
      }
      String title = cleanTitle(ref.title() == null ? "" : ref.title());
      if (title.isBlank() && ref.url() != null) {
        title = titleFromUrl(ref.url());
      }
      if (title.isBlank() || title.length() > 100) {
        continue;
      }
      out.add(new NotesStart(ln, title, ref.url()));
    }
    // Keep only candidates actually followed by a solution fence before the next candidate.
    List<NotesStart> filtered = out;
    boolean changed = true;
    while (changed) {
      changed = false;
      List<NotesStart> next = new ArrayList<>();
      for (int i = 0; i < filtered.size(); i++) {
        int limit = i + 1 < filtered.size() ? filtered.get(i + 1).line() : lines.length + 1;
        int startLine = filtered.get(i).line();
        boolean hasFence =
            fences.stream().anyMatch(f -> f.openLine() > startLine && f.openLine() < limit);
        if (hasFence) {
          next.add(filtered.get(i));
        } else {
          changed = true;
        }
      }
      filtered = next;
    }
    return filtered;
  }

  /** First "LeetCode:" line within the next 6 non-blank lines (before any next numbered heading). */
  private LeetCodeRef findLeetCodeRef(String[] lines, Set<Integer> fenceLines, int fromLine) {
    int nonblank = 0;
    int limit = Math.min(lines.length, fromLine + 12);
    for (int ln = fromLine + 1; ln <= limit; ln++) {
      if (fenceLines.contains(ln)) {
        continue;
      }
      String raw = lines[ln - 1];
      if (raw.isBlank() || HTML_COMMENT_LINE.matcher(raw).matches()) {
        continue;
      }
      nonblank++;
      if (nonblank > 6) {
        return null;
      }
      String joined = joinedLine(lines, fenceLines, ln);
      if (NUMBERED_HEADING.matcher(joined).matches()) {
        return null;
      }
      LeetCodeRef ref = parseLeetCodeLine(joined);
      if (ref != null) {
        return ref;
      }
    }
    return null;
  }

  /**
   * Parses a "LeetCode:" line. Returns null for non-LeetCode lines and for collection headers
   * ("LeetCode --- Linked List Problems" — a dash separator with no problem number).
   */
  private LeetCodeRef parseLeetCodeLine(String raw) {
    Matcher m = LEETCODE_LINE.matcher(raw);
    if (!m.lookingAt()) {
      return null;
    }
    String rest = raw.substring(m.end()).trim();
    if (rest.startsWith("-")) {
      return null;
    }
    rest = rest.replaceFirst("^[#:—*]+\\s*", "").trim();
    // Markdown-link form: "LeetCode: [2. Add Two Numbers](https://...)" — text is the title
    // (number stripped), target is the problem URL.
    LeetCodeRef linkRef = refFromMarkdownLink(rest);
    if (linkRef != null) {
      return linkRef;
    }
    String number = "";
    String title = rest;
    Matcher num = NUMBER_PREFIX.matcher(rest);
    if (num.matches()) {
      number = num.group(1);
      title = num.group(2).trim();
    }
    if (title.toLowerCase(Locale.ROOT).startsWith("http://")
        || title.toLowerCase(Locale.ROOT).startsWith("https://")) {
      return new LeetCodeRef(number, "", title.split("\\s+")[0]);
    }
    return new LeetCodeRef(number, cleanTitle(title), null);
  }

  /** Display title for a URL-only "LeetCode:" line (slug prettified; URL still wins for routing). */
  private static String titleFromUrl(String url) {
    String slug = SlugResolver.fromUrl(url).slug();
    if (slug == null || slug.isBlank()) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    for (String part : slug.split("-")) {
      if (part.isEmpty()) {
        continue;
      }
      if (sb.length() > 0) {
        sb.append(' ');
      }
      sb.append(Character.toUpperCase(part.charAt(0)));
      if (part.length() > 1) {
        sb.append(part.substring(1));
      }
    }
    return sb.toString();
  }

  /**
   * Notes format wins when: there are no H1 headings, or there are 2+ candidates and no H1
   * section fence precedes the first candidate (mixed documents keep standard H1 sectioning so
   * no standard problem is ever dropped), or a single candidate sits inside the first H1 before
   * any fence there (collection header + one problem; also covers "# 2. Title" H1s).
   */
  private boolean useNotesFormat(
      List<NotesStart> notesStarts, List<Integer> headingLines, List<FenceSpan> fences) {
    if (notesStarts.isEmpty()) {
      return false;
    }
    if (headingLines.isEmpty()) {
      return true;
    }
    int firstStart = notesStarts.get(0).line();
    int firstH1 = headingLines.get(0);
    boolean fenceBeforeFirstStart =
        fences.stream().anyMatch(f -> f.openLine() < firstStart && f.openLine() > firstH1);
    if (fenceBeforeFirstStart) {
      return false;
    }
    if (notesStarts.size() >= 2) {
      return true;
    }
    return firstStart >= firstH1;
  }

  /**
   * Metadata a notes section could not declare itself: the URL from its "LeetCode:" line, and a
   * language recovered from a "<Language> Solution" heading or the collection intro — the latter
   * only when neither the fence info string nor a Language line already provides one.
   */
  private List<MetaLine> injectedMetadata(
      String[] lines,
      NotesStart start,
      int endLine,
      List<FenceSpan> allFences,
      LangHint collectionLang) {
    List<FenceSpan> sectionFences =
        allFences.stream()
            .filter(f -> f.openLine() > start.line() && f.openLine() <= endLine)
            .toList();
    int metaEnd = sectionFences.isEmpty() ? endLine : sectionFences.get(0).openLine() - 1;
    Set<String> known = new HashSet<>();
    for (int ln = start.line() + 1; ln <= metaEnd && ln <= lines.length; ln++) {
      Matcher m = META_LINE.matcher(lines[ln - 1]);
      if (m.matches()) {
        String canonical = canonicalKey(m.group(1).trim());
        if (canonical != null) {
          known.add(canonical);
        }
      }
    }
    List<MetaLine> injected = new ArrayList<>();
    if (start.leetcodeUrl() != null && !known.contains("problem-url")) {
      injected.add(
          new MetaLine("Problem URL", "problem-url", start.leetcodeUrl(), start.line()));
    }
    String fenceWord = "";
    if (!sectionFences.isEmpty()) {
      fenceWord = firstWord(fenceInfo(lines[sectionFences.get(0).openLine() - 1]));
    }
    if (fenceWord.isEmpty() && !known.contains("language")) {
      LangHint hint = findSolutionLanguage(lines, start.line(), metaEnd);
      if (hint == null) {
        hint = collectionLang;
      }
      if (hint != null) {
        injected.add(new MetaLine("Language", "language", hint.word(), hint.line()));
      }
    }
    return injected;
  }

  /** "<Language> Solution" / "Solution in <Language>" heading before the fence, if any. */
  private LangHint findSolutionLanguage(String[] lines, int fromLine, int toLine) {
    for (int ln = fromLine; ln <= toLine && ln <= lines.length; ln++) {
      String raw = lines[ln - 1];
      Matcher m = SOLUTION_LANG_HEADING.matcher(raw);
      if (!m.matches()) {
        m = SOLUTION_IN_LANG_HEADING.matcher(raw);
      }
      if (m.matches() && LanguageRegistry.find(m.group(1)).isPresent()) {
        return new LangHint(m.group(1), ln);
      }
    }
    return null;
  }

  /** Collection-intro language ("Solutions are written in Java.") from lines before problem 1. */
  private LangHint detectCollectionLanguage(String[] lines, int toLine) {
    for (int ln = 1; ln <= toLine && ln <= lines.length; ln++) {
      Matcher m = COLLECTION_LANG.matcher(lines[ln - 1]);
      if (m.find() && LanguageRegistry.find(m.group(1)).isPresent()) {
        return new LangHint(m.group(1), ln);
      }
    }
    return null;
  }

  /**
   * The line at {@code ln}, joined with following non-blank lines while a markdown-link bracket
   * stays unbalanced — notes exports often wrap a link across lines ("LeetCode: [2. Add Two" /
   * "Numbers](url)"). At most two continuation lines join; fence-interior lines never join.
   */
  private String joinedLine(String[] lines, Set<Integer> fenceLines, int ln) {
    StringBuilder sb = new StringBuilder(lines[ln - 1]);
    int cursor = ln;
    int joins = 0;
    while (countChar(sb, '[') > countChar(sb, ']') && joins < 2) {
      int next = -1;
      for (int k = cursor + 1; k <= Math.min(lines.length, cursor + 3); k++) {
        if (fenceLines.contains(k)) {
          break;
        }
        String candidate = lines[k - 1];
        if (candidate.isBlank() || HTML_COMMENT_LINE.matcher(candidate).matches()) {
          continue;
        }
        next = k;
        break;
      }
      if (next < 0) {
        break;
      }
      sb.append(' ').append(lines[next - 1].trim());
      cursor = next;
      joins++;
    }
    return sb.toString();
  }

  private static int countChar(CharSequence s, char c) {
    int n = 0;
    for (int i = 0; i < s.length(); i++) {
      if (s.charAt(i) == c) {
        n++;
      }
    }
    return n;
  }

  /** Ref from a markdown link in {@code raw}: link text (problem number stripped) + target URL. */
  private LeetCodeRef refFromMarkdownLink(String raw) {
    Matcher link = MD_LINK.matcher(raw);
    if (!link.find()) {
      return null;
    }
    String text = link.group(1).trim();
    String target = link.group(2).trim();
    Matcher num = NUMBER_PREFIX.matcher(text);
    if (num.matches()) {
      text = num.group(2).trim();
    }
    String url = null;
    String low = target.toLowerCase(Locale.ROOT);
    if (low.startsWith("http://") || low.startsWith("https://")) {
      url = target.split("\\s+")[0];
    }
    String title = cleanTitle(text);
    if (title.isBlank()) {
      return null;
    }
    return new LeetCodeRef("", title, url);
  }

  /** Strips ATX/emphasis decoration from a candidate title line. */
  private static String cleanTitle(String raw) {
    if (raw == null) {
      return "";
    }
    String t = raw.trim();
    t = t.replaceAll("^#{1,6}\\s*", "");
    t = t.replaceAll("\\s+#{1,6}$", "");
    // Markdown-link remnants: "[text](url)" -> text; truncated "](" tails dropped;
    // surrounding brackets of a bare "[text]" removed.
    Matcher link = MD_LINK.matcher(t);
    if (link.find()) {
      t = link.group(1);
    } else {
      t = t.replaceAll("\\]\\([^)]*\\)$", "");
      if (t.startsWith("[") && t.endsWith("]") && t.length() > 2) {
        t = t.substring(1, t.length() - 1).trim();
      } else if (t.startsWith("[")) {
        t = t.substring(1).trim();
      }
    }
    boolean changed = true;
    while (changed && t.length() >= 2) {
      changed = false;
      if (t.length() > 4 && t.startsWith("**") && t.endsWith("**")) {
        t = t.substring(2, t.length() - 2).trim();
        changed = true;
      } else if (t.length() > 4 && t.startsWith("__") && t.endsWith("__")) {
        t = t.substring(2, t.length() - 2).trim();
        changed = true;
      } else if (t.length() > 2
          && ((t.startsWith("*") && t.endsWith("*")) || (t.startsWith("_") && t.endsWith("_")))) {
        t = t.substring(1, t.length() - 1).trim();
        changed = true;
      }
    }
    t = t.replaceAll("\\s+", " ").trim();
    t = t.replaceAll("^\\d+\\s*[.)]\\s+", ""); // leading problem number ("206. Reverse..." -> ...)
    if (t.endsWith(":")) {
      t = t.substring(0, t.length() - 1).trim();
    }
    return t;
  }

  private static String firstWord(String info) {
    if (info == null) {
      return "";
    }
    String t = info.trim();
    int sp = t.indexOf(' ');
    return (sp < 0 ? t : t.substring(0, sp)).trim();
  }

  // ---------------------------------------------------------------- fence helpers

  private static String fenceInfo(String openFenceLine) {
    String trimmed = openFenceLine.stripLeading();
    int i = 0;
    while (i < trimmed.length() && (trimmed.charAt(i) == '`' || trimmed.charAt(i) == '~')) {
      i++;
    }
    return trimmed.substring(i).trim();
  }

  /**
   * Content lines of the fence opened at {@code openLine}; {@code closeLine} is exclusive end
   * (1-based, one past the last content line). Strips up to the opener's indentation.
   */
  private static String sliceFenceContent(
      String[] lines, int openLine, int closeLine, String openRaw) {
    int indent = leadingSpaces(openRaw);
    StringBuilder sb = new StringBuilder();
    for (int i = openLine; i < closeLine - 1 && i < lines.length; i++) {
      String line = lines[i];
      int strip = Math.min(indent, leadingSpaces(line));
      if (strip > 0) {
        line = line.substring(strip);
      }
      if (sb.length() > 0) {
        sb.append('\n');
      }
      sb.append(line);
    }
    return sb.toString();
  }

  private static int leadingSpaces(String s) {
    int n = 0;
    while (n < s.length() && s.charAt(n) == ' ') {
      n++;
    }
    return n;
  }

  /**
   * Closing-fence line (1-based) for the fence opened at {@code openLine}, using CommonMark rules
   * (same char, length ≥ opener, only whitespace after). -1 when unclosed.
   */
  private static int findClosingFence(int openLine, String[] lines) {
    if (openLine < 1 || openLine > lines.length) {
      return -1;
    }
    String trimmed = lines[openLine - 1].stripLeading();
    if (trimmed.isEmpty()) {
      return -1;
    }
    char fenceChar = trimmed.charAt(0);
    int openLen = 0;
    while (openLen < trimmed.length() && trimmed.charAt(openLen) == fenceChar) {
      openLen++;
    }
    for (int ln = openLine + 1; ln <= lines.length; ln++) {
      String t = lines[ln - 1].strip();
      if (t.isEmpty() || t.charAt(0) != fenceChar) {
        continue;
      }
      int len = 0;
      while (len < t.length() && t.charAt(len) == fenceChar) {
        len++;
      }
      if (len >= openLen && t.length() == len) {
        return ln;
      }
    }
    return -1;
  }

  // ---------------------------------------------------------------- misc

  /** Canonicalizes a metadata key: lowercase, spaces → dashes; unknown → {@code null}. */
  static String canonicalKey(String rawKey) {
    return switch (rawKey.trim().toLowerCase(Locale.ROOT).replace(' ', '-')) {
      case "url", "link", "problem-url" -> "problem-url";
      case "language", "lang" -> "language";
      case "difficulty" -> "difficulty";
      case "tags" -> "tags";
      case "notes" -> "notes";
      case "leetcode" -> "leetcode"; // notes-format marker line (§8.10); routed by the parser
      default -> null;
    };
  }

  private static String plainText(Node node) {
    StringBuilder sb = new StringBuilder();
    collectText(node, sb);
    return sb.toString().trim();
  }

  private static void collectText(Node node, StringBuilder sb) {
    if (node instanceof org.commonmark.node.Text t) {
      sb.append(t.getLiteral());
    }
    for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
      collectText(child, sb);
    }
  }
}
