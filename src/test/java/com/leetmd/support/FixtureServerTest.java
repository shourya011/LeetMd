package com.leetmd.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FixtureServerTest {

  private static FixtureServer server;
  private static HttpClient client;

  @BeforeAll
  static void startServer() throws Exception {
    server = FixtureServer.start(Path.of("src/test/resources/fixtures/html"));
    client = HttpClient.newHttpClient();
  }

  @AfterAll
  static void stopServer() {
    server.close();
  }

  @Test
  void servesProblemFixture() throws Exception {
    HttpResponse<String> res =
        client.send(
            HttpRequest.newBuilder(URI.create(server.uri("/problem.html"))).GET().build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(200, res.statusCode());
    assertTrue(res.body().contains("data-e2e=\"problem-title\""));
  }

  @Test
  void servesQueryStringsUntouched() throws Exception {
    HttpResponse<String> res =
        client.send(
            HttpRequest.newBuilder(URI.create(server.uri("/problem.html?slug=two-sum")))
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(200, res.statusCode());
    assertTrue(res.body().contains("URLSearchParams"));
  }

  @Test
  void unknownPathReturns404FixturePage() throws Exception {
    HttpResponse<String> res =
        client.send(
            HttpRequest.newBuilder(URI.create(server.uri("/nope.html"))).GET().build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(404, res.statusCode());
    assertTrue(res.body().contains("404"));
  }

  @Test
  void pathTraversalIsRefused() throws Exception {
    HttpResponse<String> res =
        client.send(
            HttpRequest.newBuilder(URI.create(server.uri("/..%2F..%2Fpom.xml"))).GET().build(),
            HttpResponse.BodyHandlers.ofString());
    // Either the encoded traversal is rejected by the URI/path check (403) or resolves
    // outside the root — never the pom content with a 200.
    assertTrue(
        res.statusCode() == 403 || res.statusCode() == 404,
        "unexpected status " + res.statusCode());
  }
}
