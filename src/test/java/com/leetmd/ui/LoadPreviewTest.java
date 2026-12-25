package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** File pick → preview view model (TASKS P9-1): valid, invalid, empty and unreadable files. */
class LoadPreviewTest {

  private static final Path FIXTURES = Path.of("src/test/resources/fixtures/md");

  @Test
  void validFileLoadsRowsAndEnablesStart() {
    LoadPreview.Result result = LoadPreview.load(FIXTURES.resolve("valid-two-problem.md"));
    assertTrue(result.loaded());
    assertTrue(result.canStart(), "valid entries must enable Start");
    assertEquals(2, result.rows().size());
    assertEquals(2, result.validCount());
    assertEquals(0, result.errors().size(), "clean file has no errors");
    assertTrue(result.summary().contains("2 ready"), result.summary());
  }

  @Test
  void mixedFileKeepsValidEntriesRunnableAndListsInvalidOnes() {
    LoadPreview.Result result = LoadPreview.load(FIXTURES.resolve("missing-code.md"));
    assertTrue(result.loaded(), "file parsed; entries may be invalid");
    assertTrue(result.canStart(), "the valid section still enables Start");
    assertEquals(1, result.validCount());
    assertFalse(result.errors().isEmpty(), "the broken section must surface in the error list");
  }

  @Test
  void fileWithOnlyInvalidEntriesNeverEnablesStart(@TempDir Path tmp) throws Exception {
    Path broken = tmp.resolve("invalid-only.md");
    Files.writeString(broken, "# Broken Problem\n\nLanguage: java\n");
    LoadPreview.Result result = LoadPreview.load(broken);
    assertTrue(result.loaded());
    assertEquals(0, result.validCount());
    assertFalse(result.canStart(), "no valid entry → Start disabled");
    assertFalse(result.errors().isEmpty(), "diagnostics must surface for the error list");
  }

  @Test
  void emptyFileIsHandledGracefully(@TempDir Path tmp) throws Exception {
    Path empty = tmp.resolve("empty.md");
    Files.writeString(empty, "");
    LoadPreview.Result result = LoadPreview.load(empty);
    assertTrue(result.loaded(), "an empty file is readable, not an error");
    assertTrue(result.rows().isEmpty());
    assertFalse(result.canStart(), "nothing to run → Start disabled");
    assertNotNull(result.summary());
  }

  @Test
  void unreadableFileReturnsErrorResultInsteadOfThrowing() {
    LoadPreview.Result result = LoadPreview.load(Path.of("does/not/exist.md"));
    assertFalse(result.loaded());
    assertFalse(result.canStart());
    assertNull(result.manifest());
    assertEquals(1, result.errors().size());
    assertTrue(result.errors().get(0).startsWith("Could not read file"));
    assertEquals("File could not be read", result.summary());
  }
}
