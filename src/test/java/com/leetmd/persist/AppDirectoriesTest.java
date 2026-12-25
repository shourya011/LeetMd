package com.leetmd.persist;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Layout tests for ARCHITECTURE.md §10.1 — injected env/OS/home, no dependence on this machine. */
class AppDirectoriesTest {

  @TempDir Path temp;

  private static Map<String, String> env(String... kv) {
    Map<String, String> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) {
      m.put(kv[i], kv[i + 1]);
    }
    return m;
  }

  @Test
  void windowsLayoutUsesAppDataAndLocalAppData() {
    Path home = temp.resolve("Users").resolve("stu");
    AppDirectories d =
        AppDirectories.discover(
            env(
                "APPDATA", temp.resolve("Roaming").toString(),
                "LOCALAPPDATA", temp.resolve("Local").toString()),
            "Windows 11",
            home.toString());
    assertEquals(temp.resolve("Roaming").resolve("LeetMd"), d.dataDir());
    assertEquals(
        temp.resolve("Local").resolve("LeetMd").resolve("browser-profile"), d.profileDir());
    assertEquals(d.dataDir().resolve("logs"), d.logDir());
    assertEquals(d.dataDir().resolve("reports"), d.reportDir());
  }

  @Test
  void windowsWithoutEnvFallsBackUnderHome() {
    Path home = temp.resolve("home");
    AppDirectories d = AppDirectories.discover(env(), "Windows 10", home.toString());
    assertEquals(home.resolve("AppData").resolve("Roaming").resolve("LeetMd"), d.dataDir());
    assertEquals(
        home.resolve("AppData").resolve("Local").resolve("LeetMd").resolve("browser-profile"),
        d.profileDir());
  }

  @Test
  void macUsesApplicationSupport() {
    Path home = temp.resolve("Users").resolve("stu");
    AppDirectories d = AppDirectories.discover(env(), "Mac OS X", home.toString());
    Path expected = home.resolve("Library").resolve("Application Support").resolve("LeetMd");
    assertEquals(expected, d.dataDir());
    assertEquals(expected.resolve("browser-profile"), d.profileDir());
  }

  @Test
  void linuxUsesXdgDataHomeWhenSet() {
    Path xdg = temp.resolve("xdgdata");
    AppDirectories d =
        AppDirectories.discover(
            env("XDG_DATA_HOME", xdg.toString()), "Linux", temp.resolve("h").toString());
    assertEquals(xdg.resolve("leetmd"), d.dataDir());
    assertEquals(xdg.resolve("leetmd").resolve("browser-profile"), d.profileDir());
  }

  @Test
  void linuxFallsBackToDotLocalShare() {
    Path home = temp.resolve("h");
    AppDirectories d = AppDirectories.discover(env(), "Linux", home.toString());
    assertEquals(home.resolve(".local").resolve("share").resolve("leetmd"), d.dataDir());
    assertEquals(
        home.resolve(".local").resolve("share").resolve("leetmd").resolve("browser-profile"),
        d.profileDir());
  }

  @Test
  void createDirsCreatesAllFourDirectories(@TempDir Path dir) throws Exception {
    Path home = dir.resolve("home");
    AppDirectories d = AppDirectories.discover(env(), "Linux", home.toString());
    d.createDirs();
    org.junit.jupiter.api.Assertions.assertTrue(Files.isDirectory(d.dataDir()));
    org.junit.jupiter.api.Assertions.assertTrue(Files.isDirectory(d.profileDir()));
    org.junit.jupiter.api.Assertions.assertTrue(Files.isDirectory(d.logDir()));
    org.junit.jupiter.api.Assertions.assertTrue(Files.isDirectory(d.reportDir()));
  }

  @Test
  void createDirsRestrictsProfileToOwnerOnPosix(@TempDir Path dir) throws Exception {
    assumeTrue(Files.getFileStore(dir).supportsFileAttributeView("posix"), "POSIX only");
    AppDirectories d = AppDirectories.discover(env(), "Linux", dir.resolve("home").toString());
    d.createDirs();
    org.junit.jupiter.api.Assertions.assertEquals(
        "rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(d.profileDir())));
    org.junit.jupiter.api.Assertions.assertEquals(
        "rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(d.dataDir())));
  }

  private static void assertEquals(Object expected, Object actual) {
    org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
  }
}
