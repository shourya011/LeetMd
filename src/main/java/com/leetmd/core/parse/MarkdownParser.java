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
 * code stays byte-faithful (up to CommonMark fence-indent stripping).
 */
public final class MarkdownParser {

  public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
  public static final int MAX_PROBLEMS = 500;

  private static final Pattern META_LINE =
      Pattern.compile("^([A-Za-z][A-Za-z0-9_-]*(?:\\s+[A-Za-z][A-Za-z0-9_-]*)*)\\s*:\\s*(.+)$");

  private static final Pattern HTML_COMMENT_LINE = Pattern.compile("^\\s*<!--.*-->\\s*$");
  private static final Pattern HTML_COMMENT_BLOCK = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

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

    // 1. Sectioning: top-level H1 headings only (AST guarantees fences don't yield headings).
    List<Integer> headingLines = new ArrayList<>(); // 1-based
    List<String> headingTitles = new ArrayList<>();
    for (Node child = doc.getFirstChild(); child != null; child = child.getNext()) {
      if (child instanceof Heading h && h.getLevel() == 1) {
        int line = h.getSourceSpans().isEmpty() ? -1 : h.getSourceSpans().get(0).getLineIndex() + 1;
        headingLines.add(line);
        headingTitles.add(plainText(h));
      }
    }

    if (headingLines.isEmpty()) {
      diagnostics.add(
          Diagnostic.fileError(
              ErrorCode.E_NO_PROBLEMS, "No level-1 headings found — nothing to parse"));
      return new ParseResult(List.of(), diagnostics);
    }
    if (headingLines.size() > MAX_PROBLEMS) {
      diagnostics.add(
          Diagnostic.fileError(
              ErrorCode.E_TOO_MANY_PROBLEMS,
              "Document has " + headingLines.size() + " problems; limit is " + MAX_PROBLEMS));
      return new ParseResult(List.of(), diagnostics);
    }

    // 2. Preamble (content before first H1): warn only when non-empty after comment stripping.
    int firstH1 = headingLines.get(0);
    StringBuilder preamble = new StringBuilder();
    for (int i = 0; i < firstH1 - 1 && i < lines.length; i++) {
      preamble.append(lines[i]).append('\n');
    }
    if (!HTML_COMMENT_BLOCK.matcher(preamble).replaceAll("").trim().isEmpty()) {
      diagnostics.add(
          Diagnostic.fileWarning(
              WarningCode.W_PREAMBLE_IGNORED,
              "Content before the first heading is ignored (line 1)"));
    }

    // 3. Locate every fenced code block in the document (1-based lines).
    List<FenceSpan> allFences = new ArrayList<>();
    collectFences(doc, lines, allFences);
    allFences.sort((a, b) -> Integer.compare(a.openLine(), b.openLine()));

    // 4. Per-section extraction.
    List<ParsedProblem> problems = new ArrayList<>();
    for (int s = 0; s < headingLines.size(); s++) {
      int startLine = headingLines.get(s);
      int endLine = s + 1 < headingLines.size() ? headingLines.get(s + 1) - 1 : lines.length;
      parseSection(
          s, headingTitles.get(s), startLine, endLine, lines, allFences, problems, diagnostics);
    }

    return new ParseResult(List.copyOf(problems), diagnostics);
  }

  // ---------------------------------------------------------------- section extraction

  private record FenceSpan(int openLine, int closeLine) {}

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
