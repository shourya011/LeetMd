package com.leetmd.core.validate;

import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.ErrorCode;
import com.leetmd.core.model.ParsedProblem;
import com.leetmd.core.model.ParsedProblem.Fence;
import com.leetmd.core.model.ParsedProblem.MetaLine;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.ProblemEntry.EntryStatus;
import com.leetmd.core.model.WarningCode;
import com.leetmd.core.parse.LanguageRegistry;
import com.leetmd.core.parse.MarkdownParser.ParseResult;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.util.Hashing;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Applies PROJECT_BRIEF §8 semantic rules to parser output and produces final {@link ProblemEntry}
 * values (ARCHITECTURE.md §5 "Validator: per-section rules"). Collects every diagnostic; never
 * fails fast on a single problem.
 */
public final class Validator {

  /** Validation outcome: entries (all of them, with statuses) plus new diagnostics. */
  public record Result(List<ProblemEntry> entries, List<Diagnostic> diagnostics) {}

  private static final Set<String> DIFFICULTIES = Set.of("easy", "medium", "hard");

  public Result validate(ParseResult parsed) {
    List<Diagnostic> diagnostics = new ArrayList<>();
    List<ProblemEntry> entries = new ArrayList<>();

    // Language + slug resolution per problem.
    List<ProblemEntry> resolved = new ArrayList<>();
    for (ParsedProblem p : parsed.problems()) {
      resolved.add(resolveOne(p, parsed, diagnostics));
    }

    // Duplicate slugs: first occurrence wins (spec §8.5).
    Map<String, Integer> firstSeen = new LinkedHashMap<>();
    for (ProblemEntry e : resolved) {
      if (e.slug() == null || e.status() == EntryStatus.INVALID) {
        entries.add(e);
        continue;
      }
      Integer first = firstSeen.putIfAbsent(e.slug(), e.index());
      if (first == null) {
        entries.add(e);
      } else {
        diagnostics.add(
            Diagnostic.warning(
                WarningCode.W_DUPLICATE_PROBLEM,
                e.index(),
                e.title(),
                -1,
                "Duplicate of problem #"
                    + (first + 1)
                    + " (same slug \""
                    + e.slug()
                    + "\") — skipped"));
        entries.add(withStatus(e, EntryStatus.SKIPPED_DUPLICATE));
      }
    }
    return new Result(List.copyOf(entries), List.copyOf(diagnostics));
  }

  // ---------------------------------------------------------------- per-problem

  private ProblemEntry resolveOne(ParsedProblem p, ParseResult parsed, List<Diagnostic> out) {
    List<Diagnostic> sectionDiags =
        parsed.diagnostics().stream().filter(d -> d.sectionIndex() == p.index()).toList();
    boolean structurallyInvalid = sectionDiags.stream().anyMatch(Diagnostic::isError);

    // --- language (spec §8.3 resolution order + conflict rule)
    String lang = null;
    boolean langError = false;
    String metaLang = firstMeta(p, "language");
    Fence solution = solutionOrNull(p);
    String fenceWord = solution == null ? "" : firstWord(solution.info());

    if (metaLang == null && fenceWord.isEmpty()) {
      out.add(
          Diagnostic.error(
              ErrorCode.E_MISSING_LANGUAGE,
              p.index(),
              p.title(),
              p.titleLine(),
              "No \"Language:\" metadata and no language on the code fence"));
      langError = true;
    } else if (metaLang != null && !fenceWord.isEmpty()) {
      Optional<LanguageRegistry.Lang> fromMeta = LanguageRegistry.find(metaLang);
      Optional<LanguageRegistry.Lang> fromFence = LanguageRegistry.find(fenceWord);
      if (fromMeta.isEmpty()) {
        out.add(
            Diagnostic.error(
                ErrorCode.E_UNSUPPORTED_LANGUAGE,
                p.index(),
                p.title(),
                p.titleLine(),
                "Unsupported language \""
                    + metaLang
                    + "\" — supported: "
                    + LanguageRegistry.supportedAliasesText()));
        langError = true;
      } else if (fromFence.isEmpty()) {
        out.add(
            Diagnostic.error(
                ErrorCode.E_UNSUPPORTED_LANGUAGE,
                p.index(),
                p.title(),
                solution.line(),
                "Unsupported language on code fence \""
                    + fenceWord
                    + "\" — supported: "
                    + LanguageRegistry.supportedAliasesText()));
        langError = true;
      } else if (!fromMeta.get().canonical().equals(fromFence.get().canonical())) {
        out.add(
            Diagnostic.error(
                ErrorCode.E_LANGUAGE_CONFLICT,
                p.index(),
                p.title(),
                solution.line(),
                "Language metadata says \""
                    + metaLang
                    + "\" but the code fence says \""
                    + fenceWord
                    + "\""));
        langError = true;
      } else {
        lang = fromMeta.get().canonical();
      }
    } else if (metaLang != null) {
      Optional<LanguageRegistry.Lang> resolved = LanguageRegistry.find(metaLang);
      if (resolved.isEmpty()) {
        out.add(
            Diagnostic.error(
                ErrorCode.E_UNSUPPORTED_LANGUAGE,
                p.index(),
                p.title(),
                p.titleLine(),
                "Unsupported language \""
                    + metaLang
                    + "\" — supported: "
                    + LanguageRegistry.supportedAliasesText()));
        langError = true;
      } else {
        lang = resolved.get().canonical();
      }
    } else {
      Optional<LanguageRegistry.Lang> resolved = LanguageRegistry.find(fenceWord);
      if (resolved.isEmpty()) {
        out.add(
            Diagnostic.error(
                ErrorCode.E_UNSUPPORTED_LANGUAGE,
                p.index(),
                p.title(),
                solution.line(),
                "Unsupported language on code fence \""
                    + fenceWord
                    + "\" — supported: "
                    + LanguageRegistry.supportedAliasesText()));
        langError = true;
      } else {
        lang = resolved.get().canonical();
      }
    }

    // --- slug (spec §8.4): URL wins; malformed URL never silently falls back to derivation
    String url = firstMeta(p, "problem-url");
    SlugResolver.Result slugResult = SlugResolver.resolve(url, p.title());
    if (slugResult.slug() == null) {
      out.add(
          Diagnostic.error(
              ErrorCode.E_BAD_URL, p.index(), p.title(), p.titleLine(), slugResult.error()));
    } else if (slugResult.source() == SlugResolver.Source.DERIVED) {
      out.add(
          Diagnostic.warning(
              WarningCode.W_SLUG_DERIVED,
              p.index(),
              p.title(),
              p.titleLine(),
              "No Problem URL — slug \"" + slugResult.slug() + "\" derived from the title"));
    }

    // --- difficulty warning (spec: warning only)
    String difficulty = firstMeta(p, "difficulty");
    if (difficulty != null && !DIFFICULTIES.contains(difficulty.trim().toLowerCase(Locale.ROOT))) {
      out.add(
          Diagnostic.warning(
              WarningCode.W_DIFFICULTY_UNRECOGNIZED,
              p.index(),
              p.title(),
              p.titleLine(),
              "Difficulty \"" + difficulty + "\" is not Easy/Medium/Hard (kept as-is)"));
    }

    // --- unknown keys preserved
    Map<String, String> extras = new LinkedHashMap<>();
    for (MetaLine m : p.metadata()) {
      if (m.canonicalKey() == null) {
        extras.putIfAbsent(m.rawKey(), m.value());
      }
    }

    // --- status
    boolean anyError = langError || slugResult.slug() == null || structurallyInvalid;
    EntryStatus status = anyError ? EntryStatus.INVALID : EntryStatus.OK;

    LanguageRegistry.Lang langInfo = LanguageRegistry.find(lang == null ? "" : lang).orElse(null);
    String code = solution == null ? "" : solution.code();

    return new ProblemEntry(
        p.index(),
        p.title(),
        slugResult.slug(),
        slugResult.slug() == null ? null : slugResult.source(),
        slugResult.slug() != null && slugResult.source() == SlugResolver.Source.URL ? url : null,
        lang,
        langInfo == null ? null : langInfo.leetCodeLabel(),
        code,
        code.isEmpty() ? null : Hashing.sha256Hex(code),
        difficulty,
        firstMeta(p, "tags"),
        firstMeta(p, "notes"),
        Map.copyOf(extras),
        status);
  }

  private static ProblemEntry withStatus(ProblemEntry e, EntryStatus status) {
    return new ProblemEntry(
        e.index(),
        e.title(),
        e.slug(),
        e.slugSource(),
        e.url(),
        e.language(),
        e.leetCodeLabel(),
        e.code(),
        e.codeSha256(),
        e.difficulty(),
        e.tags(),
        e.notes(),
        e.extraMetadata(),
        status);
  }

  private static Fence solutionOrNull(ParsedProblem p) {
    return p.solution();
  }

  private static String firstMeta(ParsedProblem p, String canonicalKey) {
    for (MetaLine m : p.metadata()) {
      if (canonicalKey.equals(m.canonicalKey())) {
        return m.value();
      }
    }
    return null;
  }

  private static String firstWord(String info) {
    if (info == null) {
      return "";
    }
    String t = info.trim();
    int sp = t.indexOf(' ');
    return (sp < 0 ? t : t.substring(0, sp)).trim();
  }
}
