package com.leetmd.automation;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Architectural audit (TASKS P6-4, boundary A3): every DOM selector lives in {@code
 * com.leetmd.automation}. Selector-looking literals in {@code ui}, {@code run}, {@code persist},
 * {@code core}, {@code app}, or {@code util} fail the build.
 */
class SelectorRegistryAuditTest {

  /** Literals that only ever appear inside selector definitions. */
  private static final List<String> SELECTOR_MARKERS =
      List.of(
          "data-e2e",
          "data-cy",
          "has-text(",
          ".ant-select",
          ".monaco-editor",
          "[data-lang",
          "role='option'",
          "css=",
          "button:has-text");

  @Test
  void selectorLiteralsOnlyAppearInAutomationPackage() throws IOException {
    Path mainRoot = Path.of("src/main/java/com/leetmd");
    StringBuilder offenders = new StringBuilder();
    try (Stream<Path> files = Files.walk(mainRoot)) {
      files
          .filter(p -> p.toString().endsWith(".java"))
          .forEach(
              file -> {
                String rel = mainRoot.relativize(file).toString().replace('\\', '/');
                if (rel.startsWith("automation" + java.io.File.separator)
                    || rel.startsWith("automation/")) {
                  return; // selectors belong here (A3)
                }
                try {
                  String src = Files.readString(file);
                  for (String marker : SELECTOR_MARKERS) {
                    if (src.contains(marker)) {
                      offenders
                          .append("\n  ")
                          .append(rel)
                          .append(" contains selector literal '")
                          .append(marker)
                          .append("'");
                    }
                  }
                } catch (IOException e) {
                  throw new RuntimeException(e);
                }
              });
    }
    assertTrue(
        offenders.length() == 0,
        "selector literals outside com.leetmd.automation (boundary A3):" + offenders);
  }
}
