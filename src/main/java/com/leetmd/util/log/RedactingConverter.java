package com.leetmd.util.log;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Redacting replacement for logback's {@code %msg} conversion word (registered in {@code
 * logback.xml} via {@code conversionRule}). Formats the message, then applies {@link
 * Redaction#redact(String)} so no secret-looking material can reach any appender (ARCHITECTURE.md
 * §11, NFR-01).
 *
 * <p>Note: this is deliberately a <em>plain</em> converter bound to the {@code msg} word, not a
 * {@code %redact(...)}-style composite — logback 1.5.6 treats pattern text following a custom
 * composite token as literal (verified; see LogPatternIntegrationTest).
 */
public final class RedactingConverter extends ClassicConverter {

  @Override
  public String convert(ILoggingEvent event) {
    return Redaction.redact(event.getFormattedMessage());
  }
}
