package com.leetmd.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Cross-check: ErrorCode/WarningCode enums ↔ the normative list in PROJECT_BRIEF §8.7. */
class DiagnosticCodeTest {

  private static final Pattern CODE = Pattern.compile("`([EW]-[A-Z-]+)`");

  private static Set<String> briefCodes() throws IOException {
    String brief = Files.readString(Path.of("PROJECT_BRIEF.md"));
    String section = brief.split("### 8\\.7", 2)[1].split("## 9\\.", 2)[0];
    Set<String> out = new HashSet<>();
    Matcher m = CODE.matcher(section);
    while (m.find()) {
      out.add(m.group(1).replace('-', '_'));
    }
    return out;
  }

  @Test
  void enumsMatchBriefExactlyBothWays() throws IOException {
    Set<String> brief = briefCodes();
    Set<String> enums = new HashSet<>();
    for (ErrorCode c : ErrorCode.values()) {
      enums.add(c.name());
    }
    for (WarningCode c : WarningCode.values()) {
      enums.add(c.name());
    }
    assertEquals(brief, enums, "ErrorCode/WarningCode enums must match PROJECT_BRIEF §8.7 exactly");
    assertTrue(brief.size() >= 18, "expected at least 18 codes, found " + brief.size());
  }
}
