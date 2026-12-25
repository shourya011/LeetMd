package com.leetmd.core.parse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Single source of truth for supported languages: aliases → canonical id → LeetCode UI label
 * (PROJECT_BRIEF §8.3, CLAUDE.md A5-adjacent rule: one table for parser and browser layer). The
 * cross-check test parses PROJECT_BRIEF §8.3 directly so the docs cannot drift.
 */
public final class LanguageRegistry {

  /** One supported language. */
  public record Lang(String canonical, String leetCodeLabel, List<String> aliases) {}

  private static final Map<String, Lang> BY_ALIAS = new LinkedHashMap<>();
  private static final Map<String, Lang> BY_CANONICAL = new LinkedHashMap<>();

  static {
    register("java", "Java", "java");
    register("cpp", "C++", "cpp", "c++", "cc", "cxx");
    register("c", "C", "c");
    register("csharp", "C#", "csharp", "c#", "cs");
    register("python3", "Python3", "python3", "python", "py");
    register("javascript", "JavaScript", "javascript", "js", "node", "nodejs");
    register("typescript", "TypeScript", "typescript", "ts");
    register("go", "Go", "go", "golang");
    register("rust", "Rust", "rust");
    register("kotlin", "Kotlin", "kotlin", "kt");
    register("swift", "Swift", "swift");
    register("php", "PHP", "php");
    register("ruby", "Ruby", "ruby", "rb");
    register("scala", "Scala", "scala");
    register("dart", "Dart", "dart");
  }

  private LanguageRegistry() {}

  private static void register(String canonical, String label, String... aliases) {
    Lang lang = new Lang(canonical, label, List.of(aliases));
    BY_CANONICAL.put(canonical, lang);
    for (String alias : aliases) {
      Lang prev = BY_ALIAS.put(alias.toLowerCase(Locale.ROOT), lang);
      if (prev != null && prev != lang) {
        throw new IllegalStateException("Duplicate language alias: " + alias);
      }
    }
  }

  /** Resolves an alias or canonical name (case-insensitive). */
  public static Optional<Lang> find(String aliasOrCanonical) {
    if (aliasOrCanonical == null || aliasOrCanonical.isBlank()) {
      return Optional.empty();
    }
    String key = aliasOrCanonical.trim().toLowerCase(Locale.ROOT);
    Lang lang = BY_ALIAS.get(key);
    if (lang == null) {
      lang = BY_CANONICAL.get(key);
    }
    return Optional.ofNullable(lang);
  }

  /** Canonical id if this is a known language, otherwise {@code null}. */
  public static String canonicalOf(String aliasOrCanonical) {
    return find(aliasOrCanonical).map(Lang::canonical).orElse(null);
  }

  /** All languages in registration order (stable for UI lists and messages). */
  public static List<Lang> all() {
    return List.copyOf(BY_CANONICAL.values());
  }

  /** Comma-separated alias list for error messages (spec: "listing the supported set"). */
  public static String supportedAliasesText() {
    List<String> aliases = new ArrayList<>();
    for (Lang lang : all()) {
      aliases.add(lang.canonical());
    }
    return String.join(", ", aliases);
  }

  /** All aliases, lowercased (used by the PROJECT_BRIEF §8.3 cross-check test). */
  public static List<String> allAliases() {
    return List.copyOf(BY_ALIAS.keySet());
  }
}
