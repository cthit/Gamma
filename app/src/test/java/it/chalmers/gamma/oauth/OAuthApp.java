package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import tools.jackson.databind.json.JsonMapper;

/**
 * The program that a client is registered for. It sends people to Gamma, reads what their browsers
 * bring back, and exchanges codes from its own server.
 */
final class OAuthApp {

  /** What the program gives Gamma to recognize the answer by. */
  static final String STATE = "state-of-the-app";

  static final String NONCE = "nonce-of-the-app";

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final Given.Client client;
  private final Supplier<Browser> server;
  private final String scopes;

  OAuthApp(Given.Client client, Supplier<Browser> server, String scopes) {
    this.client = client;
    this.server = server;
    this.scopes = scopes;
  }

  record Tokens(String access, String id, Map<String, Object> answer) {}

  /** The same program, asking for these scopes. */
  OAuthApp askingFor(String scopes) {
    return new OAuthApp(this.client, this.server, scopes);
  }

  /** Sends someone to Gamma, with more parameters than usual as name, value, name, value. */
  Page authorize(Browser person, String... more) {
    return person.get(authorizationPath(more));
  }

  String authorizationPath(String... more) {
    var parameters = new ArrayList<>(List.of(more));
    var usual =
        List.of(
            "response_type",
            "code",
            "client_id",
            this.client.clientId(),
            "redirect_uri",
            this.client.redirectUri(),
            "scope",
            this.scopes,
            "state",
            STATE,
            "nonce",
            NONCE);
    for (int i = 0; i < usual.size(); i += 2) {
      if (!parameters.contains(usual.get(i))) parameters.addAll(usual.subList(i, i + 2));
    }
    return "/oauth2/authorize?" + form(parameters);
  }

  /** Sends someone to Gamma who has to answer first. Returns what the consent page gets to know. */
  Map<String, String> askForConsent(Browser person) {
    var page = authorize(person);
    assertThat(page.status()).isEqualTo(302);
    assertThat(URI.create(page.location()).getPath()).isEqualTo("/oauth2/consent");
    return parameters(page);
  }

  Page approve(Browser person, String pendingState) {
    return answer(person, pendingState, this.scopes.split(" "));
  }

  Page decline(Browser person, String pendingState) {
    return answer(person, pendingState);
  }

  /** Posts the form of the consent page. The page of Gamma sends no scopes to decline. */
  Page answer(Browser person, String pendingState, String... scopes) {
    var fields = new ArrayList<>(List.of("client_id", this.client.clientId()));
    fields.addAll(List.of("state", pendingState));
    for (String scope : scopes) fields.addAll(List.of("scope", scope));
    return person.send(
        formRequest(person, "/oauth2/authorize", fields).header("Accept", "text/html").build());
  }

  /** Sends someone to Gamma, who approves the client if Gamma asks. */
  String codeFor(Browser person, String... more) {
    var page = authorize(person, more);
    if (page.location() != null && page.location().contains("/oauth2/consent")) {
      page = approve(person, parameters(page).get("state"));
    }
    return code(page);
  }

  /** The code in an answer that sends the person back to the program. */
  String code(Page answer) {
    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.location()).startsWith(this.client.redirectUri() + "?");
    var parameters = parameters(answer);
    assertThat(parameters).containsOnlyKeys("code", "state").containsEntry("state", STATE);
    return parameters.get("code");
  }

  Page exchange(String code, String... more) {
    var fields =
        new ArrayList<>(
            List.of(
                "grant_type",
                "authorization_code",
                "code",
                code,
                "redirect_uri",
                this.client.redirectUri()));
    fields.addAll(List.of(more));
    return post("/oauth2/token", fields);
  }

  Tokens tokens(Page exchanged) {
    assertThat(exchanged.status()).as(exchanged.body()).isEqualTo(200);
    var answer = json(exchanged);
    return new Tokens((String) answer.get("access_token"), (String) answer.get("id_token"), answer);
  }

  Tokens tokensFor(Browser person) {
    return tokens(exchange(codeFor(person)));
  }

  Page userInfo(String accessToken) {
    return this.server
        .get()
        .with("Authorization", "Bearer " + accessToken)
        .getJson("/oauth2/userinfo");
  }

  /** Tells Gamma that a code or token must not work any longer. */
  Page revoke(String token) {
    return post("/oauth2/revoke", List.of("token", token));
  }

  /** Sends a form from the program's server, which shows the client's secret. */
  Page post(String path, List<String> fields) {
    String credentials = this.client.clientId() + ":" + this.client.secret();
    var request = formRequest(this.server.get(), path, fields);
    return this.server
        .get()
        .send(
            request
                .header(
                    "Authorization",
                    "Basic "
                        + Base64.getEncoder()
                            .encodeToString(credentials.getBytes(StandardCharsets.UTF_8)))
                .build());
  }

  static HttpRequest.Builder formRequest(Browser browser, String path, List<String> fields) {
    return browser
        .request(path)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString(form(fields)));
  }

  /** The parameters of the address that an answer redirects to. */
  static Map<String, String> parameters(Page redirect) {
    var parameters = new HashMap<String, String>();
    Arrays.stream(URI.create(redirect.location()).getRawQuery().split("&"))
        .map(parameter -> parameter.split("=", 2))
        .forEach(parameter -> parameters.put(parameter[0], decode(parameter[1])));
    return parameters;
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> json(Page page) {
    return JSON.readValue(page.body(), Map.class);
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> claims(String token) {
    return JSON.readValue(Base64.getUrlDecoder().decode(token.split("\\.")[1]), Map.class);
  }

  private static String form(List<String> fields) {
    var form = new ArrayList<String>();
    for (int i = 0; i < fields.size(); i += 2) {
      form.add(fields.get(i) + "=" + URLEncoder.encode(fields.get(i + 1), StandardCharsets.UTF_8));
    }
    return String.join("&", form);
  }

  private static String decode(String value) {
    return URLDecoder.decode(value, StandardCharsets.UTF_8);
  }
}
