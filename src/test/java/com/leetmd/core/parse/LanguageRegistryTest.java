package com.leetmd.core.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Registry behavior + the two-way cross-check against the normative table in PROJECT_BRIEF §8.3
 * (docs and code cannot drift — TESTING.md §5).
 */
class LanguageRegistryTest {

  @Test
  void everyRegisteredAliasResolves() {
    for (String alias : LanguageRegistry.allAliases()) {
      assertTrue(LanguageRegistry.find(alias).isPresent(), "alias must resolve: " + alias);
    }
    assertTrue(
        LanguageRegistry.allAliases().size() >= LanguageRegistry.all().size(),
        "each language has at least one alias");
  }

  @Test
  void canonicalMappingsAndLabels() {
    assertEquals("java", LanguageRegistry.canonicalOf("Java"));
    assertEquals("java", LanguageRegistry.canonicalOf("JAVA"));
    assertEquals("cpp", LanguageRegistry.canonicalOf("c++"));
    assertEquals("cpp", LanguageRegistry.canonicalOf("cc"));
    assertEquals("python3", LanguageRegistry.canonicalOf("py"));
    assertEquals("python3", LanguageRegistry.canonicalOf("python"));
    assertEquals("csharp", LanguageRegistry.canonicalOf("c#"));
    assertEquals("csharp", LanguageRegistry.canonicalOf("cs"));
    assertEquals("javascript", LanguageRegistry.canonicalOf("node"));
    assertEquals("go", LanguageRegistry.canonicalOf("golang"));
    assertEquals("C++", LanguageRegistry.find("cpp").orElseThrow().leetCodeLabel());
    assertEquals("Python3", LanguageRegistry.find("python").orElseThrow().leetCodeLabel());
    assertEquals("C#", LanguageRegistry.find("cs").orElseThrow().leetCodeLabel());
  }

  @Test
  void unknownAndBlankDoNotResolve() {
    assertEquals(Optional.empty(), LanguageRegistry.find("brainfuck"));
    assertEquals(Optional.empty(), LanguageRegistry.find(null));
    assertEquals(Optional.empty(), LanguageRegistry.find("   "));
    assertEquals(null, LanguageRegistry.canonicalOf("text"));
  }

  @Test
  void supportedAliasesTextListsCanonicalIds() {
    String text = LanguageRegistry.supportedAliasesText();
    assertTrue(text.contains("java"));
    assertTrue(text.contains("python3"));
    assertTrue(text.contains("cpp"));
    assertFalse(text.contains("brainfuck"));
  }

  // ---------------------------------------------------------------- brief cross-check

  private static final Pattern TABLE_ROW =
      Pattern.compile("^\\|\\s*`([^`]+)`\\s*\\|([^|]*)\\|\\s*([^|]+?)\\s*\\|", Pattern.MULTILINE);

  @Test
  void briefSection83TableMatchesRegistryBothWays() throws IOException {
    String brief = Files.readString(Path.of("PROJECT_BRIEF.md"));
    String section = brief.split("### 8\\.3", 2)[1].split("### 8\\.4", 2)[0];

    Set<String> briefCanonicals = new HashSet<>();
    Matcher m = TABLE_ROW.matcher(section);
    int rows = 0;
    while (m.find()) {
      rows++;
      String canonical = m.group(1).trim();
      String label = m.group(3).trim();
      briefCanonicals.add(canonical);

      Optional<LanguageRegistry.Lang> inRegistry = LanguageRegistry.find(canonical);
      assertTrue(inRegistry.isPresent(), "brief language missing from registry: " + canonical);
      assertEquals(label, inRegistry.get().leetCodeLabel(), "label drift for " + canonical);

      for (String aliasCell : m.group(2).split(",")) {
        String alias = aliasCell.replace("`", "").trim();
        if (alias.isEmpty()) {
          continue;
        }
        assertEquals(
            canonical,
            LanguageRegistry.canonicalOf(alias),
            "alias \"" + alias + "\" in brief does not resolve to " + canonical);
      }
    }
    assertTrue(rows >= 15, "expected the 15-language table, parsed rows=" + rows);

    // reverse direction: every registry language appears in the brief
    for (LanguageRegistry.Lang lang : LanguageRegistry.all()) {
      assertTrue(
          briefCanonicals.contains(lang.canonical()),
          "registry language missing from brief: " + lang.canonical());
    }
  }

  @Test
  void registryAliasesAreUnique() {
    List<String> aliases = LanguageRegistry.allAliases();
    assertEquals(aliases.size(), new HashSet<>(aliases).size(), "duplicate aliases registered");
  }
}
