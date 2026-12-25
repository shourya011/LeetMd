package com.leetmd.persist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.leetmd.core.error.PersistenceException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Single place that configures Jackson (ADR-007). Two views: a pretty printer for files humans read
 * (settings, manifest dumps) and a compact one for line-oriented files (JSONL journal).
 */
public final class JsonCodec {

  private static final ObjectMapper PRETTY =
      new ObjectMapper()
          .findAndRegisterModules()
          .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
          .enable(SerializationFeature.INDENT_OUTPUT);

  private static final ObjectMapper COMPACT =
      new ObjectMapper()
          .findAndRegisterModules()
          .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
          .disable(SerializationFeature.INDENT_OUTPUT);

  private JsonCodec() {}

  /** Pretty-printing mapper (settings, debug dumps). */
  public static ObjectMapper pretty() {
    return PRETTY;
  }

  /** Compact mapper — exactly one JSON object per line (journal). */
  public static ObjectMapper compact() {
    return COMPACT;
  }

  public static byte[] writePretty(Object value) throws PersistenceException {
    try {
      return PRETTY.writeValueAsBytes(value);
    } catch (JsonProcessingException e) {
      throw new PersistenceException("Failed to serialize " + value.getClass().getSimpleName(), e);
    }
  }

  public static byte[] writeCompactLine(Object value) throws PersistenceException {
    try {
      byte[] json = COMPACT.writeValueAsBytes(value);
      byte[] line = new byte[json.length + 1];
      System.arraycopy(json, 0, line, 0, json.length);
      line[json.length] = '\n';
      return line;
    } catch (JsonProcessingException e) {
      throw new PersistenceException("Failed to serialize " + value.getClass().getSimpleName(), e);
    }
  }

  public static <T> T read(byte[] bytes, Class<T> type) throws PersistenceException {
    try {
      return COMPACT.readValue(new String(bytes, StandardCharsets.UTF_8), type);
    } catch (IOException e) {
      throw new PersistenceException("Failed to parse JSON as " + type.getSimpleName(), e);
    }
  }

  public static <T> T read(Path file, Class<T> type) throws PersistenceException {
    try {
      return PRETTY.readValue(file.toFile(), type);
    } catch (IOException e) {
      throw new PersistenceException("Failed to read " + file, e);
    }
  }
}
