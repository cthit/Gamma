package it.chalmers.gamma.adapter.secondary.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import it.chalmers.gamma.app.mail.domain.MailPurpose;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GotifyMailServiceTest {
  private record Delivery(
      String method, String path, String authorization, String contentType, JsonNode body) {}

  private final List<Delivery> deliveries = new CopyOnWriteArrayList<>();
  private final JsonMapper json = JsonMapper.builder().build();
  private final Limit limit = new Limit();
  private final List<Challenge> cancelled = new CopyOnWriteArrayList<>();
  private HttpServer server;

  @AfterEach
  void tearDown() {
    RequestContextHolder.resetRequestAttributes();
    this.server.stop(0);
  }

  @Test
  void ordinaryMailRequiresARequestAndCountsEachAttemptAgainstTheRemoteAddress()
      throws IOException {
    var mail = mail(204);
    var challenge = new Challenge(Flow.ACTIVATION, "example");
    mail.sendChallenge(challenge, "user@example.org", "no request", "body");
    assertEquals(0, this.limit.calls);
    assertTrue(this.deliveries.isEmpty());

    var request = new MockHttpServletRequest();
    request.setRemoteAddr("192.0.2.1");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    mail.sendChallenge(challenge, "user@example.org", "subject", "body");
    this.limit.allowed = false;
    mail.sendChallenge(challenge, "user@example.org", "blocked", "body");

    assertEquals(2, this.limit.calls);
    assertEquals(List.of(challenge, challenge), this.cancelled);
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
  void systemAndSecurityMailBypassRequestAndLimitChecks() throws IOException {
    var mail = mail(204);
    this.limit.allowed = false;
    assertTrue(mail.sendSystemMail("user@example.org", "system", "body"));
    mail.sendSecurityNotification("user@example.org", "security", "body");
    assertEquals(0, this.limit.calls);
    assertEquals(
        List.of("system", "security"),
        this.deliveries.stream()
            .map(delivery -> delivery.body().get("subject").asString())
            .toList());
  }

  @Test
  void aRedirectIsNotAnAcknowledgementOfDelivery() throws IOException {
    var mail = mail(307);
    assertFalse(mail.sendSystemMail("user@example.org", "system", "body"));
    assertEquals(1, this.deliveries.size());
  }

  @Test
  void transportFailuresAreReportedWithoutRetrying() throws IOException {
    var mail = mail(503);
    assertFalse(mail.sendSystemMail("user@example.org", "system", "body"));
    mail.sendSecurityNotification("user@example.org", "security", "body");
    assertEquals(2, this.deliveries.size());
  }

  private GotifyMailService mail(int status) throws IOException {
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
    var client = new GotifyMailClient("test-key", url);
    return new GotifyMailService(
        new MailQueue() {
          @Override
          public boolean submit(MailPurpose kind, String email, String subject, String body) {
            return client.send(java.util.UUID.randomUUID(), email, subject, body);
          }

          @Override
          public void cancel(Challenge challenge) {
            GotifyMailServiceTest.this.cancelled.add(challenge);
          }
        },
        this.limit);
  }

  private static class Limit extends ThrottlingService {
    private int calls;
    private boolean allowed = true;

    Limit() {
      super(null);
    }

    @Override
    public boolean canProceed(String key, int maxPerDay) {
      this.calls++;
      assertEquals("email:192.0.2.1", key);
      assertEquals(5, maxPerDay);
      return this.allowed;
    }
  }
}
