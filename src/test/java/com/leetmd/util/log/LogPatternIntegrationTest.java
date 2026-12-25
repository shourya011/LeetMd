package com.leetmd.util.log;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.io.InputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Integration check that the production {@code logback.xml} pattern both redacts messages and
 * terminates lines (NFR-01). The pattern and conversion rule are read from the real config file so
 * this test cannot drift from production behavior.
 */
class LogPatternIntegrationTest {

  private record LogbackConfig(String conversionWord, String converterClass, String pattern) {}

  private static LogbackConfig loadProductionConfig() throws Exception {
    try (InputStream in = LogPatternIntegrationTest.class.getResourceAsStream("/logback.xml")) {
      org.junit.jupiter.api.Assertions.assertNotNull(
          in, "logback.xml must be on the test classpath");
      Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
      NodeList rules = doc.getElementsByTagName("conversionRule");
      Element rule = (Element) rules.item(0);
      NodeList props = doc.getElementsByTagName("property");
      String pattern = null;
      for (int i = 0; i < props.getLength(); i++) {
        Element p = (Element) props.item(i);
        if ("PATTERN".equals(p.getAttribute("name"))) {
          pattern = p.getAttribute("value");
        }
      }
      org.junit.jupiter.api.Assertions.assertNotNull(pattern, "PATTERN property missing");
      String converterClass =
          rule.hasAttribute("class")
              ? rule.getAttribute("class")
              : rule.getAttribute("converterClass");
      return new LogbackConfig(rule.getAttribute("conversionWord"), converterClass, pattern);
    }
  }

  private static String layout(LogbackConfig cfg, String message) throws Exception {
    LoggerContext ctx = new LoggerContext();
    ctx.start();
    PatternLayout layout = new PatternLayout();
    layout.setContext(ctx);
    layout
        .getInstanceConverterMap()
        .put(
            cfg.conversionWord(),
            () -> {
              try {
                return (ch.qos.logback.core.pattern.DynamicConverter)
                    Class.forName(cfg.converterClass()).getDeclaredConstructor().newInstance();
              } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("cannot instantiate converter", e);
              }
            });
    layout.setPattern(cfg.pattern());
    layout.start();
    ILoggingEvent event =
        new LoggingEvent(
            LogPatternIntegrationTest.class.getName(),
            ctx.getLogger("test"),
            Level.INFO,
            message,
            null,
            null);
    String out = layout.doLayout(event);
    layout.stop();
    return out;
  }

  @Test
  void productionPatternTerminatesLinesWithRealNewline() throws Exception {
    String out = layout(loadProductionConfig(), "hello world");
    assertFalse(out.contains("%n"), "literal %n leaked into output: " + out.replace("\n", "\\n"));
    assertTrue(out.endsWith("\n"), "line must end with newline: " + out.replace("\n", "\\n"));
    assertTrue(out.contains("hello world"), "message must survive: " + out);
  }

  @Test
  void productionPatternMasksSecrets() throws Exception {
    String out = layout(loadProductionConfig(), "session LEETCODE_SESSION=topsecretvalue ok");
    assertFalse(out.contains("topsecretvalue"));
    assertTrue(out.contains(Redaction.MASK));
    assertTrue(out.endsWith("\n"));
  }
}
