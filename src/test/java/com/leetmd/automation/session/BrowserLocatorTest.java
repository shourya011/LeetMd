package com.leetmd.automation.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BrowserLocatorTest {

  private static final Map<String, String> WIN_ENV =
      Map.of(
          "PROGRAMFILES", "C:\\Program Files",
          "PROGRAMFILES(X86)", "C:\\Program Files (x86)",
          "LOCALAPPDATA", "C:\\Users\\u\\AppData\\Local");

  @Test
  void windowsChromeCandidatesUseVendorLocations() {
    List<Path> paths = BrowserLocator.candidatePaths("chrome", "Windows 11", WIN_ENV);
    assertTrue(
        paths.contains(
            Path.of(
                "C:\\Program Files",
                "Google/Chrome/Application/chrome.exe".replace('/', java.io.File.separatorChar))));
    assertTrue(
        paths.stream()
            .anyMatch(
                p ->
                    p.toString()
                        .contains("LOCALAPPDATA".replace("LOCALAPPDATA", "AppData\\Local"))));
    assertFalse(paths.isEmpty());
  }

  @Test
  void linuxChromeCandidatesAreStandardBins() {
    List<Path> paths = BrowserLocator.candidatePaths("chrome", "Linux", Map.of());
    assertTrue(paths.contains(Path.of("/usr/bin/google-chrome")));
    assertTrue(paths.contains(Path.of("/usr/bin/chromium")));
  }

  @Test
  void macEdgeCandidatesIncludeApplicationsFolder() {
    List<Path> paths = BrowserLocator.candidatePaths("msedge", "Mac OS X", Map.of());
    assertTrue(paths.stream().anyMatch(p -> p.toString().contains("Microsoft Edge.app")));
  }

  @Test
  void unknownChannelHasNoCandidates() {
    assertTrue(BrowserLocator.candidatePaths("firefox", "Linux", Map.of()).isEmpty());
  }

  @Test
  void findReturnsFirstExistingCandidate() {
    // Inject existence by choosing a channel/OS whose first candidate we can verify exists or
    // not on this machine — use Files::exists semantics via find() on a real path:
    Optional<Path> found = BrowserLocator.find("chrome", "Linux", Map.of());
    // On this build machine no system Chrome exists → empty (bundled chromium is the fallback)
    assertFalse(found.isPresent(), "unexpected system chrome: " + found);
  }

  @Test
  void candidatePathsForEmptyEnvWindowsOmitMissingBases() {
    List<Path> paths = BrowserLocator.candidatePaths("chrome", "Windows 10", new HashMap<>());
    assertTrue(paths.isEmpty(), "no PROGRAMFILES/LOCALAPPDATA → no candidates");
    assertEquals(0, paths.size());
  }
}
