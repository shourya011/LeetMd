package com.leetmd.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Minimal local HTTP server for browser fixtures (ADR-008: fixtures first). Serves static files
 * from a directory (usually src/test/resources/fixtures/html) on an ephemeral loopback port. No
 * external network, no real LeetCode — tests run fully offline.
 */
public final class FixtureServer implements AutoCloseable {

  private static final Map<String, String> CONTENT_TYPES =
      Map.of(
          "html", "text/html; charset=utf-8",
          "js", "text/javascript; charset=utf-8",
          "css", "text/css; charset=utf-8",
          "json", "application/json; charset=utf-8");

  private final HttpServer server;
  private final Path root;

  private FixtureServer(HttpServer server, Path root) {
    this.server = server;
    this.root = root;
  }

  public static FixtureServer start(Path htmlRoot) throws IOException {
    Path root = htmlRoot.toAbsolutePath().normalize();
    if (!Files.isDirectory(root)) {
      throw new IOException("fixture root is not a directory: " + root);
    }
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/", exchange -> serve(root, exchange));
    // concurrent handlers so a ?__delay= sleep never blocks other requests
    server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
    server.start();
    return new FixtureServer(server, root);
  }

  private static void serve(Path root, HttpExchange exchange) throws IOException {
    try {
      // ?__delay=ms — server-side latency injection for navigation-timeout tests (cap 5 s).
      String rawQuery = exchange.getRequestURI().getRawQuery();
      if (rawQuery != null) {
        for (String pair : rawQuery.split("&")) {
          if (pair.startsWith("__delay=")) {
            try {
              long ms = Long.parseLong(pair.substring("__delay=".length()));
              Thread.sleep(Math.max(0, Math.min(ms, 5000)));
            } catch (NumberFormatException ignored) {
              // non-numeric delay → ignore
            } catch (InterruptedException ie) {
              Thread.currentThread().interrupt();
              return;
            }
            break;
          }
        }
      }
      String path = URI.create(exchange.getRequestURI().toString()).getPath();
      if (path == null || path.isBlank() || path.equals("/")) {
        path = "/problem.html";
      }
      Path file = root.resolve(path.substring(1)).normalize();
      if (!file.startsWith(root)) {
        // path traversal attempt — refuse
        respond(exchange, 403, "text/plain; charset=utf-8", "forbidden".getBytes());
        return;
      }
      if (Files.isRegularFile(file)) {
        respond(
            exchange,
            200,
            CONTENT_TYPES.getOrDefault(ext(file), "application/octet-stream"),
            Files.readAllBytes(file));
      } else {
        Path notFound = root.resolve("404.html");
        if (Files.isRegularFile(notFound)) {
          respond(exchange, 404, CONTENT_TYPES.get("html"), Files.readAllBytes(notFound));
        } else {
          respond(exchange, 404, "text/plain; charset=utf-8", "not found".getBytes());
        }
      }
    } catch (RuntimeException e) {
      respond(exchange, 500, "text/plain; charset=utf-8", "server error".getBytes());
    }
  }

  private static String ext(Path file) {
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
  }

  private static void respond(HttpExchange exchange, int status, String type, byte[] body)
      throws IOException {
    exchange.getResponseHeaders().set("Content-Type", type);
    exchange.sendResponseHeaders(status, body.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(body);
    }
  }

  /** Base URI, e.g. http://127.0.0.1:53421 */
  public URI baseUri() {
    return URI.create(
        "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort());
  }

  /** Absolute URI for a fixture path such as /problem.html?slug=two-sum */
  public String uri(String pathAndQuery) {
    return baseUri() + (pathAndQuery.startsWith("/") ? pathAndQuery : "/" + pathAndQuery);
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
