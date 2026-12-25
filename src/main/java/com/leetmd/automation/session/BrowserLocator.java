package com.leetmd.automation.session;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Best-effort location of system Chrome/Edge executables per OS. Used to (a) pre-flight the
 * configured browser channel with an actionable error instead of a Playwright stack trace and (b)
 * implement the chrome→msedge fallback from ADR-005. Pure logic — existence is injected so tests
 * need no real browsers. Paths follow each vendor's documented install locations.
 */
public final class BrowserLocator {

  private BrowserLocator() {}

  /** Finds an existing executable for the given channel, honouring env and OS conventions. */
  public static Optional<Path> find(String channel, String osName, Map<String, String> env) {
    return find(channel, osName, env, Files::exists);
  }

  /** Test seam: existence check is injectable so tests need no real browsers installed. */
  public static Optional<Path> find(
      String channel, String osName, Map<String, String> env, Predicate<Path> exists) {
    return firstExisting(candidatePaths(channel, osName, env), exists);
  }

  /** Visible for testing: all candidate install paths for channel + OS (may not exist). */
  static List<Path> candidatePaths(String channel, String osName, Map<String, String> env) {
    String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
    List<Path> out = new ArrayList<>();
    if (channel.equalsIgnoreCase("chrome")) {
      if (os.contains("win")) {
        addEnvPath(out, env.get("PROGRAMFILES"), "Google/Chrome/Application/chrome.exe");
        addEnvPath(out, env.get("PROGRAMFILES(X86)"), "Google/Chrome/Application/chrome.exe");
        addEnvPath(out, env.get("LOCALAPPDATA"), "Google/Chrome/Application/chrome.exe");
      } else if (os.contains("mac")) {
        out.add(Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"));
        out.add(
            Path.of(
                System.getProperty("user.home"),
                "Applications/Google Chrome.app/Contents/MacOS/Google Chrome"));
      } else {
        out.add(Path.of("/usr/bin/google-chrome"));
        out.add(Path.of("/usr/bin/google-chrome-stable"));
        out.add(Path.of("/opt/google/chrome/chrome"));
        out.add(Path.of("/usr/bin/chromium"));
        out.add(Path.of("/usr/bin/chromium-browser"));
      }
    } else if (channel.equalsIgnoreCase("msedge")) {
      if (os.contains("win")) {
        addEnvPath(out, env.get("PROGRAMFILES(X86)"), "Microsoft/Edge/Application/msedge.exe");
        addEnvPath(out, env.get("PROGRAMFILES"), "Microsoft/Edge/Application/msedge.exe");
        addEnvPath(out, env.get("LOCALAPPDATA"), "Microsoft/Edge/Application/msedge.exe");
      } else if (os.contains("mac")) {
        out.add(Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"));
        out.add(
            Path.of(
                System.getProperty("user.home"),
                "Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"));
      } else {
        out.add(Path.of("/usr/bin/microsoft-edge"));
        out.add(Path.of("/usr/bin/microsoft-edge-stable"));
        out.add(Path.of("/opt/microsoft/msedge/msedge"));
      }
    }
    return out;
  }

  private static void addEnvPath(List<Path> out, String base, String suffix) {
    if (base != null && !base.isBlank()) {
      out.add(Path.of(base, suffix.replace('/', java.io.File.separatorChar)));
    }
  }

  private static Optional<Path> firstExisting(List<Path> candidates, Predicate<Path> exists) {
    return candidates.stream().filter(exists).findFirst();
  }
}
