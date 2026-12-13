package it.chalmers.gamma.adapter.secondary.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GotifyMailClientTest {
  private record Delivery(
      String method, String path, String authorization, String contentType, JsonNode body) {}

  private final List<Delivery> deliveries = new CopyOnWriteArrayList<>();
  private final JsonMapper json = JsonMapper.builder().build();
  private HttpServer server;

  @AfterEach
  void tearDown() {
    this.server.stop(0);
  }

  @Test
  void sendsTheMailUsingTheConfiguredEndpointAndCredentials() throws IOException {
    assertTrue(
        client(204).send(java.util.UUID.randomUUID(), "user@example.org", "subject", "body"));
    assertEquals(
        List.of(
            new Delivery(
                "POST",
                "/api/mail",
                "pre-shared: test-key",
                "application/json",
                this.json.readTree(
                    """
                    {"to":"user@example.org","from":"no-reply@chalmers.it","subject":"subject","body":"body"}
                    """))),
        this.deliveries);
  }

  @Test
  void aRedirectIsNotAnAcknowledgementOfDelivery() throws IOException {
    assertFalse(
        client(307).send(java.util.UUID.randomUUID(), "user@example.org", "system", "body"));
    assertEquals(1, this.deliveries.size());
  }

  @Test
  void transportFailuresAreReportedWithoutRetrying() throws IOException {
    assertFalse(
        client(503).send(java.util.UUID.randomUUID(), "user@example.org", "system", "body"));
    assertEquals(1, this.deliveries.size());
  }

  private GotifyMailClient client(int status) throws IOException {
    this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    this.server.createContext(
        "/",
        exchange -> {
          try (exchange) {
            var headers = exchange.getRequestHeaders();
            this.deliveries.add(
                new Delivery(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().toString(),
                    headers.getFirst("Authorization"),
                    headers.getFirst("Content-Type"),
                    this.json.readTree(exchange.getRequestBody())));
            if (status == 307) exchange.getResponseHeaders().set("Location", "/login");
            exchange.sendResponseHeaders(status, -1);
          }
        });
    this.server.start();
    String url = "http://127.0.0.1:" + this.server.getAddress().getPort() + "/api";
    return new GotifyMailClient("test-key", url);
  }
}
