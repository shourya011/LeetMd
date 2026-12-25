package com.leetmd.persist;

import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import com.leetmd.util.log.Redaction;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Append-only JSONL write-ahead journal (ARCHITECTURE §8.1/§10.2 — the core safety property).
 *
 * <p>Invariant: an {@code INTENT_RECORDED} record is appended AND fsynced BEFORE the submit click;
 * a {@code RESULT} record follows. A crash between them leaves a dangling intent, which the
 * recovery scan surfaces as INTERRUPTED — the app never auto-resubmits.
 *
 * <p>Single-writer: all appends must come from the orchestrator thread; a writer-thread guard fails
 * loudly on violation (§ "never written by two threads"). Records never contain secrets or code
 * bodies — hash + length only (privacy).
 */
public final class SubmissionJournal implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(SubmissionJournal.class);

  /** One journal line (§10.2). Optional fields are null when not applicable. */
  public record JournalRecord(
      Instant ts,
      String runId,
      String sourceFile,
      String slug,
      String lang,
      String codeSha256,
      int attempt,
      SubmissionState state,
      Verdict verdict,
      Long durationMs,
      String note) {

    public JournalRecord {
      Objects.requireNonNull(ts, "ts");
      Objects.requireNonNull(runId, "runId");
      Objects.requireNonNull(slug, "slug");
      Objects.requireNonNull(state, "state");
      if (attempt < 1) {
        throw new IllegalArgumentException("attempt must be >= 1");
      }
      if (state == SubmissionState.RESULT && verdict == null) {
        throw new IllegalArgumentException("RESULT records require a verdict");
      }
      if (state == SubmissionState.INTENT_RECORDED && verdict != null) {
        throw new IllegalArgumentException("INTENT_RECORDED must not carry a verdict");
      }
    }

    public static JournalRecord intent(
        String runId, String sourceFile, String slug, String lang, String sha, int attempt) {
      return new JournalRecord(
          Instant.now(),
          runId,
          sourceFile,
          slug,
          lang,
          sha,
          attempt,
          SubmissionState.INTENT_RECORDED,
          null,
          null,
          null);
    }

    public static JournalRecord result(
        String runId,
        String sourceFile,
        String slug,
        String lang,
        String sha,
        int attempt,
        Verdict verdict,
        long durationMs,
        String note) {
      return new JournalRecord(
          Instant.now(),
          runId,
          sourceFile,
          slug,
          lang,
          sha,
          attempt,
          SubmissionState.RESULT,
          verdict,
          durationMs,
          note);
    }
  }

  /** Schema version written on every line (TASKS P8-1; bump only with a migration plan). */
  public static final int SCHEMA_VERSION = 1;

  /** What the user may do about one interrupted item (FR-15 — all paths need confirmation). */
  public enum ResolutionAction {
    /** Open the problem's submissions page and look (human decides). */
    VERIFY_ON_SITE,
    /** Read-only automated check of recent submissions (never clicks Submit). */
    CHECK_READ_ONLY,
    /** User explicitly confirms it is handled → append a resolving RESULT record. */
    MARK_RESOLVED,
    /** Re-run this problem through the FULL gated flow (never bypasses confirmation). */
    RE_SUBMIT
  }

  /** One dangling intent plus the actions offered to the user (P8-1 recovery UX data). */
  public record InterruptedItem(JournalRecord record, List<ResolutionAction> actions) {}

  /** Result of the startup recovery scan. */
  public record Recovery(List<InterruptedItem> interrupted, int totalRecords) {

    /** Convenience view of the raw dangling records (order preserved). */
    public List<JournalRecord> danglingIntents() {
      return interrupted.stream().map(InterruptedItem::record).toList();
    }
  }

  private final Path file;
  private final FileChannel channel;
  private final Object lock = new Object();
  private Thread writerThread;
  private boolean closed;

  private SubmissionJournal(Path file, FileChannel channel) {
    this.file = file;
    this.channel = channel;
    this.writerThread = Thread.currentThread();
  }

  /** Opens (creating if needed) the journal under the app data directory. */
  public static SubmissionJournal open(AppDirectories dirs) throws IOException {
    Path file = dirs.dataDir().resolve("submissions.jsonl");
    FileChannel ch =
        FileChannel.open(
            file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
    return new SubmissionJournal(file, ch);
  }

  /** Opens a journal at an explicit path (tests / recovery tooling). */
  public static SubmissionJournal openAt(Path file) throws IOException {
    Files.createDirectories(file.toAbsolutePath().getParent());
    FileChannel ch =
        FileChannel.open(
            file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
    return new SubmissionJournal(file, ch);
  }

  /** Test seam: wraps an explicit channel (fsync spy). Same package only. */
  static SubmissionJournal openWithChannel(Path file, FileChannel channel) {
    return new SubmissionJournal(file, channel);
  }

  /** The journal file path (reports/recovery may reference it). */
  public Path path() {
    return file;
  }

  /**
   * Appends one record and fsyncs (the write-ahead guarantee). Single-writer enforced.
   *
   * @return the byte offset after the written record (useful for tests/cursors)
   */
  public long append(JournalRecord record) throws IOException {
    synchronized (lock) {
      if (closed) {
        throw new IllegalStateException("journal is closed");
      }
      if (Thread.currentThread() != writerThread) {
        throw new IllegalStateException(
            "journal is single-writer: expected "
                + writerThread.getName()
                + " but "
                + Thread.currentThread().getName()
                + " attempted an append (ARCHITECTURE §3 boundary)");
      }
      byte[] line = (toJson(record) + "\n").getBytes(StandardCharsets.UTF_8);
      long start = channel.position();
      ByteBuffer buf = ByteBuffer.wrap(line);
      while (buf.hasRemaining()) {
        channel.write(buf);
      }
      channel.force(true); // fsync BEFORE the submit click may happen (§8.1)
      return channel.position();
    }
  }

  /** Recovery scan: dangling INTENT_RECORDED = no later RESULT for the same key. */
  public Recovery scan() throws IOException {
    List<JournalRecord> all = readAll();
    var resolved = new java.util.HashSet<String>();
    List<InterruptedItem> dangling = new ArrayList<>();
    for (JournalRecord r : all) {
      if (r.state() == SubmissionState.RESULT) {
        resolved.add(key(r));
      }
    }
    for (JournalRecord r : all) {
      if (r.state() == SubmissionState.INTENT_RECORDED && !resolved.contains(key(r))) {
        dangling.add(new InterruptedItem(r, List.of(ResolutionAction.values())));
      }
    }
    return new Recovery(List.copyOf(dangling), all.size());
  }

  /**
   * Cross-run dedupe query (§8.2): accepted results for the slug within the window, newest first.
   * Purely local — no network (OQ-5 keeps it journal-only for MVP).
   */
  public List<JournalRecord> acceptedWithin(String slug, Instant since) throws IOException {
    List<JournalRecord> out = new ArrayList<>();
    for (JournalRecord r : readAll()) {
      if (r.state() == SubmissionState.RESULT
          && r.verdict() == Verdict.ACCEPTED
          && r.slug().equals(slug)
          && !r.ts().isBefore(since)) {
        out.add(r);
      }
    }
    return out;
  }

  /**
   * Reads every record. A corrupted/torn line (crash mid-write, external edit) is SKIPPED with a
   * warning — never a crash, and later records are still read (TASKS P8-1).
   */
  public List<JournalRecord> readAll() throws IOException {
    List<JournalRecord> out = new ArrayList<>();
    if (!Files.exists(file)) {
      return out;
    }
    int lineNo = 0;
    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
      lineNo++;
      String trimmed = line.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      try {
        out.add(fromJson(trimmed));
      } catch (RuntimeException e) {
        log.warn(
            "Skipping malformed journal line {} ({} chars) — torn write or incompatible version",
            lineNo,
            trimmed.length());
      }
    }
    return out;
  }

  @Override
  public void close() {
    synchronized (lock) {
      closed = true;
      try {
        channel.force(true);
      } catch (IOException ignored) {
        // closing anyway
      }
      try {
        channel.close();
      } catch (IOException ignored) {
        // closing anyway
      }
    }
  }

  // ---- serialization (compact JSON, Jackson via JsonCodec) ----

  private static final class Dto {
    public int v = SCHEMA_VERSION;
    public String ts;
    public String runId;
    public String sourceFile;
    public String slug;
    public String lang;
    public String codeSha256;
    public int attempt;
    public String state;
    public String verdict;
    public Long durationMs;
    public String note;
  }

  static String toJson(JournalRecord r) {
    Dto d = new Dto();
    d.v = SCHEMA_VERSION;
    d.ts = r.ts().toString();
    d.runId = r.runId();
    d.sourceFile = r.sourceFile();
    d.slug = r.slug();
    d.lang = r.lang();
    d.codeSha256 = r.codeSha256();
    d.attempt = r.attempt();
    d.state = r.state().name();
    d.verdict = r.verdict() == null ? null : r.verdict().name();
    d.durationMs = r.durationMs();
    d.note = r.note() == null ? null : Redaction.redact(r.note());
    try {
      return JsonCodec.compact().writeValueAsString(d);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new UncheckedIOException(e);
    }
  }

  static JournalRecord fromJson(String line) {
    try {
      Dto d = JsonCodec.compact().readValue(line, Dto.class);
      if (d.v > SCHEMA_VERSION) {
        // forward-incompatible record: caller skips it with a warning (P8-1)
        throw new IllegalArgumentException(
            "journal schema v" + d.v + " newer than supported v" + SCHEMA_VERSION);
      }
      return new JournalRecord(
          Instant.parse(d.ts),
          d.runId,
          d.sourceFile,
          d.slug,
          d.lang,
          d.codeSha256,
          d.attempt,
          SubmissionState.valueOf(d.state),
          d.verdict == null ? null : Verdict.valueOf(d.verdict),
          d.durationMs,
          d.note);
    } catch (com.fasterxml.jackson.core.JsonProcessingException
        | java.time.format.DateTimeParseException e) {
      throw new IllegalArgumentException("malformed journal line", e);
    }
  }

  private static String key(JournalRecord r) {
    return r.slug() + "|" + r.codeSha256() + "|" + r.attempt();
  }
}
