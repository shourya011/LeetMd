package com.leetmd.util.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** NFR-01: no credential material may reach a log line. */
class RedactionTest {

  @Test
  void masksLeetcodeSessionCookieAssignment() {
    String out = Redaction.redact("login ok LEETCODE_SESSION=abc123def456; Path=/");
    assertFalse(out.contains("abc123def456"));
    assertTrue(out.contains("LEETCODE_SESSION=" + Redaction.MASK));
  }

  @Test
  void masksCsrfAndSessionKeys() {
    assertFalse(Redaction.redact("csrftoken=xyzSECRET").contains("xyzSECRET"));
    assertFalse(Redaction.redact("sessionid: superSecretValue").contains("superSecretValue"));
    assertFalse(Redaction.redact("csrf_token = anotherSecret").contains("anotherSecret"));
  }

  @Test
  void masksFullCookieHeader() {
    String out = Redaction.redact("Cookie: LEETCODE_SESSION=secretvalue; csrftoken=tok");
    assertFalse(out.contains("secretvalue"));
    assertFalse(out.contains("tok"));
    assertTrue(out.startsWith("Cookie: " + Redaction.MASK));
  }

  @Test
  void masksBearerTokens() {
    assertFalse(Redaction.redact("Authorization: Bearer abc.def.ghi").contains("abc.def.ghi"));
    assertFalse(Redaction.redact("bearer eyJhbGciOiJIUzI1NiJ9.payload.sig").contains("payload"));
  }

  @Test
  void masksBareJwtStrings() {
    String jwt =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U";
    assertFalse(Redaction.redact("got " + jwt + " back").contains(jwt));
  }

  @Test
  void leavesOrdinaryMessagesUntouched() {
    String msg = "Submitted two-sum lang=java verdict=Accepted durationMs=8421 minDelaySeconds=20";
    assertEquals(msg, Redaction.redact(msg));
    assertFalse(Redaction.containsSecret(msg));
  }

  @Test
  void leavesPathsAndHashesUntouched() {
    String msg = "journal /home/stu/.local/share/leetmd/submissions.jsonl codeSha256=ab12cd34";
    assertEquals(msg, Redaction.redact(msg));
  }

  @Test
  void handlesNullAndEmpty() {
    assertEquals(null, Redaction.redact(null));
    assertEquals("", Redaction.redact(""));
    assertFalse(Redaction.containsSecret(null));
  }

  @Test
  void masksPasswordAssignments() {
    assertFalse(Redaction.redact("password=hunter2 was rejected").contains("hunter2"));
    assertFalse(Redaction.redact("apiKey: sk-1234567890").contains("sk-1234567890"));
  }

  @Test
  void multipleSecretsInOneLineAllMasked() {
    String out = Redaction.redact("LEETCODE_SESSION=s1 csrftoken=c1 Authorization: Bearer b1");
    assertFalse(out.contains("s1"));
    assertFalse(out.contains("c1"));
    assertFalse(out.contains("b1"));
  }
}
