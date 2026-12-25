package com.leetmd.app;

import com.leetmd.persist.AppDirectories;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Application entry point (DEPLOYMENT.md §3). Startup order matters: directories are resolved and
 * {@code leetmd.log.dir} is set <em>before</em> the first logger initializes Logback, so file
 * logging always lands in the app data directory.
 */
public final class Main {

  private Main() {}

  public static void main(String[] args) {
    boolean debug = false;
    for (String arg : args) {
      if ("--version".equals(arg)) {
        System.out.println(AppInfo.displayName());
        return;
      }
      if ("--debug".equals(arg)) {
        debug = true;
      }
    }

    AppDirectories dirs;
    try {
      dirs = AppDirectories.discover();
      dirs.createDirs();
    } catch (IOException e) {
      System.err.println("LeetMd could not create its data directories: " + e.getMessage());
      System.exit(1);
      return;
    }
    // Must precede any LoggerFactory use (Logback reads this at configuration time).
    System.setProperty("leetmd.log.dir", dirs.logDir().toString());

    if (GraphicsEnvironment.isHeadless()) {
      System.err.println(
          "LeetMd needs a graphical display. Run it on a desktop session (not a headless server).");
      System.exit(2);
      return;
    }

    Logger log = LoggerFactory.getLogger(Main.class);
    if (debug) {
      setDebugLevel();
      log.debug("Debug logging enabled");
    }
    log.info("Starting {}", AppInfo.displayName());

    SwingUtilities.invokeLater(() -> startUi(dirs));
  }

  private static void startUi(AppDirectories dirs) {
    Logger log = LoggerFactory.getLogger(Main.class);
    try {
      AppWiring wiring = new AppWiring(dirs);
      Runtime.getRuntime()
          .addShutdownHook(
              new Thread(
                  () -> {
                    try {
                      wiring.shutdown();
                    } catch (Throwable t) {
                      // Shutdown must never throw into the JVM hook.
                    }
                  },
                  "leetmd-shutdown"));
      wiring.start();
    } catch (Throwable t) {
      LoggerFactory.getLogger(Main.class).error("Startup failed", t);
      JOptionPane.showMessageDialog(
          null,
          "LeetMd failed to start:\n" + t.getMessage(),
          AppInfo.NAME,
          JOptionPane.ERROR_MESSAGE);
      System.exit(1);
    }
  }

  private static void setDebugLevel() {
    ch.qos.logback.classic.LoggerContext ctx =
        (ch.qos.logback.classic.LoggerContext) LoggerFactory.getILoggerFactory();
    ctx.getLogger("com.leetmd").setLevel(ch.qos.logback.classic.Level.DEBUG);
  }
}
