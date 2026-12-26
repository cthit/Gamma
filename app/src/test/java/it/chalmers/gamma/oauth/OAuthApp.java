package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import java.net.URI;
import java.net.URLDecoder;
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

final class OAuthApp {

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

  OAuthApp askingFor(String scopes) {
    return new OAuthApp(this.client, this.server, scopes);
  }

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
    return "/oauth2/authorize?" + Browser.form(parameters.toArray(String[]::new));
  }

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

  Page answer(Browser person, String pendingState, String... scopes) {
    var fields = new ArrayList<>(List.of("client_id", this.client.clientId()));
    fields.addAll(List.of("state", pendingState));
    for (String scope : scopes) fields.addAll(List.of("scope", scope));
    return person.send(
        formRequest(person, "/oauth2/authorize", fields).header("Accept", "text/html").build());
  }

  String codeFor(Browser person, String... more) {
    var page = authorize(person, more);
    if (page.location() != null && page.location().contains("/oauth2/consent")) {
      page = approve(person, parameters(page).get("state"));
    }
    return code(page);
  }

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

  Page revoke(String token) {
    return post("/oauth2/revoke", List.of("token", token));
  }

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
        .POST(BodyPublishers.ofString(Browser.form(fields.toArray(String[]::new))));
  }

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

  private static String decode(String value) {
    return URLDecoder.decode(value, StandardCharsets.UTF_8);
  }
}
