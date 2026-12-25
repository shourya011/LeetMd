package com.leetmd.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.PersistenceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFilesTest {

  @TempDir Path temp;

  @Test
  void writesNewFileCreatingParents() throws Exception {
    Path target = temp.resolve("nested").resolve("deep").resolve("settings.json");
    AtomicFiles.writeString(target, "{\"a\":1}");
    assertEquals("{\"a\":1}", Files.readString(target));
  }

  @Test
  void replacesExistingContentAndLeavesNoTempFiles() throws Exception {
    Path target = temp.resolve("settings.json");
    AtomicFiles.writeString(target, "first");
    AtomicFiles.writeString(target, "second");
    assertEquals("second", Files.readString(target));
    try (Stream<Path> files = Files.list(temp)) {
      assertFalse(
          files.anyMatch(p -> p.getFileName().toString().contains(".tmp")), "no temp leftovers");
    }
  }

  @Test
  void writesUtf8ContentByteExact() throws Exception {
    Path target = temp.resolve("u.txt");
    String content = "class Solution { /* πΩ 中文 */ }";
    AtomicFiles.writeString(target, content);
    assertEquals(content, Files.readString(target));
  }

  @Test
  void unwritableTargetThrowsPersistenceException(@TempDir Path dir) throws Exception {
    Path blocker = dir.resolve("blocker");
    Files.writeString(blocker, "i am a file");
    PersistenceException ex =
        org.junit.jupiter.api.Assertions.assertThrows(
            PersistenceException.class,
            () -> AtomicFiles.writeString(blocker.resolve("child"), "x"));
    assertTrue(ex.getMessage().contains("blocker"));
  }

  @Test
  void createsParentDirectories() throws Exception {
    Path target = temp.resolve("a").resolve("b").resolve("c.txt");
    AtomicFiles.writeString(target, "ok");
    assertTrue(Files.exists(target));
  }
}
