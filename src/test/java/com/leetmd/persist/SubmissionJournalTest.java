package com.leetmd.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Write-ahead journal invariant (ARCHITECTURE §8.1, TASKS P7-2): fsync before submit, dangling
 * detection, single-writer.
 */
class SubmissionJournalTest {

  @TempDir Path dir;

  private Path file() {
    return dir.resolve("submissions.jsonl");
  }

  @Test
  void intentThenResultRoundTrip() throws Exception {
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      j.append(
          SubmissionJournal.JournalRecord.intent(
              "r-1", "problems.md", "two-sum", "java", "ab12", 1));
      j.append(
          SubmissionJournal.JournalRecord.result(
              "r-1", "problems.md", "two-sum", "java", "ab12", 1, Verdict.ACCEPTED, 8421, null));
    }
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      List<SubmissionJournal.JournalRecord> all = j.readAll();
      assertEquals(2, all.size());
      assertEquals(SubmissionState.INTENT_RECORDED, all.get(0).state());
      assertEquals(SubmissionState.RESULT, all.get(1).state());
      assertEquals(Verdict.ACCEPTED, all.get(1).verdict());
      assertEquals(8421L, all.get(1).durationMs());
      assertEquals("ab12", all.get(1).codeSha256());
      assertTrue(all.get(1).note() == null || !all.get(1).note().contains("code"));
      assertTrue(j.scan().danglingIntents().isEmpty(), "resolved pair → no dangling");
    }
  }

  @Test
  void killBetweenIntentAndResultIsDetectedAsDangling() throws Exception {
    // simulate crash: intent written, journal closed, no RESULT ever appended
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      j.append(
          SubmissionJournal.JournalRecord.intent(
              "r-2", "problems.md", "three-sum", "python3", "cd34", 1));
    }
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      SubmissionJournal.Recovery rec = j.scan();
      assertEquals(1, rec.danglingIntents().size());
      SubmissionJournal.JournalRecord d = rec.danglingIntents().get(0);
      assertEquals("three-sum", d.slug());
      assertEquals(SubmissionState.INTENT_RECORDED, d.state());
      assertEquals(1, d.attempt());
      assertEquals(1, rec.totalRecords());
    }
    // second attempt later resolves it
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      j.append(
          SubmissionJournal.JournalRecord.result(
              "r-2",
              "problems.md",
              "three-sum",
              "python3",
              "cd34",
              1,
              Verdict.WRONG_ANSWER,
              500,
              null));
      assertTrue(j.scan().danglingIntents().isEmpty());
    }
  }

  @Test
  void tornTrailingLineFromCrashIsTolerated() throws Exception {
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      j.append(SubmissionJournal.JournalRecord.intent("r-3", "m.md", "a-b", "java", "ee", 1));
    }
    // append a torn line (crash mid-write)
    java.nio.file.Files.write(
        file(),
        "{\"ts\":\"2026-12-24T00:00:00Z\",\"runId\":\"r-3\",\"slug\":\"a-b\""
            .getBytes(StandardCharsets.UTF_8),
        java.nio.file.StandardOpenOption.APPEND);
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      List<SubmissionJournal.JournalRecord> all = j.readAll();
      assertEquals(1, all.size(), "intact records preserved, torn line ignored");
      assertEquals(1, j.scan().danglingIntents().size());
    }
  }

  @Test
  void fsyncIsCalledOnEveryAppend() throws Exception {
    AtomicInteger forceCalls = new AtomicInteger();
    Path f = file();
    try (FileChannel real =
            FileChannel.open(
                f, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        SubmissionJournal j =
            SubmissionJournal.openWithChannel(f, new ForceCountingChannel(real, forceCalls))) {
      j.append(SubmissionJournal.JournalRecord.intent("r-4", "m.md", "x-y", "java", "aa", 1));
      j.append(
          SubmissionJournal.JournalRecord.result(
              "r-4", "m.md", "x-y", "java", "aa", 1, Verdict.ACCEPTED, 10, null));
      assertEquals(2, forceCalls.get(), "every append is fsynced (§8.1)");
    }
  }

  @Test
  void singleWriterIsEnforced() throws Exception {
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      j.append(SubmissionJournal.JournalRecord.intent("r-5", "m.md", "s-t", "java", "bb", 1));
      CountDownLatch entered = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      AtomicInteger violations = new AtomicInteger();
      Thread other =
          new Thread(
              () -> {
                entered.countDown();
                try {
                  release.await();
                  j.append(
                      SubmissionJournal.JournalRecord.intent(
                          "r-5", "m.md", "other", "java", "cc", 1));
                } catch (IllegalStateException expected) {
                  violations.incrementAndGet();
                } catch (Exception e) {
                  // different failure also counts as "not allowed"
                  violations.incrementAndGet();
                }
              });
      other.start();
      entered.await();
      release.countDown();
      other.join(5000);
      assertEquals(1, violations.get(), "second thread must be rejected");
      assertEquals(1, j.readAll().size(), "rejected append wrote nothing");
    }
  }

  @Test
  void recordsNeverContainCodeBodies() {
    var rec =
        SubmissionJournal.JournalRecord.result(
            "r-6", "m.md", "u-v", "java", "ff", 1, Verdict.ACCEPTED, 3, "note ok");
    String json = SubmissionJournal.toJson(rec);
    assertFalse(json.contains("class "), "no code in journal");
    assertTrue(json.contains("\"codeSha256\":\"ff\""), "hash only");
    assertTrue(json.contains("\"state\":\"RESULT\""));
    assertThrows(
        IllegalArgumentException.class,
        () -> SubmissionJournal.JournalRecord.result("r", "m", "s", "l", "h", 1, null, 1, null),
        "RESULT without verdict is invalid");
  }

  @Test
  void acceptedWithinSupportsCrossRunDedupe() throws Exception {
    try (SubmissionJournal j = SubmissionJournal.openAt(file())) {
      j.append(
          SubmissionJournal.JournalRecord.result(
              "r-7", "m.md", "dedupe-me", "java", "11", 1, Verdict.ACCEPTED, 5, null));
      j.append(
          SubmissionJournal.JournalRecord.result(
              "r-7", "m.md", "dedupe-me", "java", "22", 1, Verdict.WRONG_ANSWER, 5, null));
      var since = java.time.Instant.now().minusSeconds(3600);
      List<SubmissionJournal.JournalRecord> hits = j.acceptedWithin("dedupe-me", since);
      assertEquals(1, hits.size(), "only Accepted counts");
      assertEquals("11", hits.get(0).codeSha256());
      assertTrue(j.acceptedWithin("nope", since).isEmpty());
    }
  }

  /** Delegating FileChannel that counts force(true) calls (fsync proof, P7-2 acceptance). */
  private static final class ForceCountingChannel extends FileChannel {
    private final FileChannel inner;
    private final AtomicInteger counter;

    ForceCountingChannel(FileChannel inner, AtomicInteger counter) {
      this.inner = inner;
      this.counter = counter;
    }

    @Override
    public int read(ByteBuffer dst) throws IOException {
      return inner.read(dst);
    }

    @Override
    public int read(ByteBuffer dst, long position) throws IOException {
      return inner.read(dst, position);
    }

    @Override
    public int write(ByteBuffer src) throws IOException {
      return inner.write(src);
    }

    @Override
    public int write(ByteBuffer src, long position) throws IOException {
      return inner.write(src, position);
    }

    @Override
    public long read(ByteBuffer[] dsts, int offset, int length) throws IOException {
      return inner.read(dsts, offset, length);
    }

    @Override
    public long write(ByteBuffer[] srcs, int offset, int length) throws IOException {
      return inner.write(srcs, offset, length);
    }

    @Override
    public long position() throws IOException {
      return inner.position();
    }

    @Override
    public FileChannel position(long newPosition) throws IOException {
      inner.position(newPosition);
      return this;
    }

    @Override
    public long size() throws IOException {
      return inner.size();
    }

    @Override
    public FileChannel truncate(long newSize) throws IOException {
      inner.truncate(newSize);
      return this;
    }

    @Override
    public void force(boolean metaData) throws IOException {
      counter.incrementAndGet();
      inner.force(metaData);
    }

    @Override
    public FileLock tryLock(long position, long size, boolean shared) throws IOException {
      try {
        return inner.tryLock(position, size, shared);
      } catch (OverlappingFileLockException e) {
        return null;
      }
    }

    @Override
    public FileLock lock(long position, long size, boolean shared) throws IOException {
      return inner.lock(position, size, shared);
    }

    @Override
    public java.nio.MappedByteBuffer map(
        java.nio.channels.FileChannel.MapMode mode, long position, long size) throws IOException {
      return inner.map(mode, position, size);
    }

    @Override
    public long transferTo(long position, long count, WritableByteChannel target)
        throws IOException {
      return inner.transferTo(position, count, target);
    }

    @Override
    public long transferFrom(ReadableByteChannel src, long position, long count)
        throws IOException {
      return inner.transferFrom(src, position, count);
    }

    @Override
    protected void implCloseChannel() throws IOException {
      inner.close();
    }
  }
}
