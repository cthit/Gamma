package it.chalmers.gamma.mail;

import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Hands mail to Gotify, the mail service of the division, which sends each delivery id once. */
@Component
class GotifyMailClient {
  private static final Logger LOGGER = LoggerFactory.getLogger(GotifyMailClient.class);

  private final RestClient restClient;
  private final String endpoint;
  private final String authorization;

  GotifyMailClient(
      @Value("${application.gotify.key}") String apiKey,
      @Value("${application.gotify.url}") String baseUrl) {
    this.endpoint = baseUrl + "/mail";
    this.authorization = "pre-shared: " + apiKey;
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(5));
    requestFactory.setReadTimeout(Duration.ofSeconds(15));
    this.restClient = RestClient.builder().requestFactory(requestFactory).build();
  }

  /** Whether Gotify took it. */
  boolean send(UUID deliveryId, String email, String subject, String body) {
    record Request(String to, String from, String subject, String body) {}

    try {
      return this.restClient
          .post()
          .uri(this.endpoint)
          .header(HttpHeaders.AUTHORIZATION, this.authorization)
          .header("Idempotency-Key", deliveryId.toString())
          .contentType(MediaType.APPLICATION_JSON)
          .body(new Request(email, "no-reply@chalmers.it", subject, body))
          .retrieve()
          .toBodilessEntity()
          .getStatusCode()
          .is2xxSuccessful();
    } catch (RestClientException e) {
      LOGGER.warn("Mail delivery {} failed", deliveryId);
      return false;
    }
  }
}
