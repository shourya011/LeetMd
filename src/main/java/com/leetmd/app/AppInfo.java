package com.leetmd.app;

/** Static application identity (used by the About box and the report header). */
public final class AppInfo {

  public static final String NAME = "LeetMd";

  private AppInfo() {}

  /** Implementation version from the JAR manifest; falls back to a dev placeholder. */
  public static String version() {
    Package pkg = AppInfo.class.getPackage();
    String v = pkg == null ? null : pkg.getImplementationVersion();
    return (v == null || v.isBlank()) ? "1.0.0 (dev)" : v;
  }

  public static String displayName() {
    return NAME + " " + version();
  }
}
