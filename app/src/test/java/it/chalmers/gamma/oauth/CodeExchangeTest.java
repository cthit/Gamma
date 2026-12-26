package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateMyClientRequest;
import it.chalmers.gamma.rpc.v1.ResetClientSecretRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The client exchanges the code that a browser brought back for tokens. */
class CodeExchangeTest extends OAuthTest {

  private static final String VERIFIER = "the-secret-that-only-the-app-knows-1234567890";

  private Person alice;
  private Browser browser;
  private Given.Client wiki;
  private OAuthApp app;

  @BeforeEach
  void aliceApprovedTheClient() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
    this.wiki = given.officialClient("Wiki");
    given.approval(this.alice, this.wiki);
    this.app = app(this.wiki);
  }

  @Test
  void aCodeGivesAnAccessTokenAndAnIdToken() {
    var answer = this.app.tokensFor(this.browser).answer();

    assertThat(answer)
        .containsOnlyKeys("access_token", "id_token", "token_type", "expires_in", "scope")
        .containsEntry("token_type", "Bearer")
        .containsEntry("scope", "openid profile");
    assertThat((Integer) answer.get("expires_in")).isBetween(290, 300);
  }

  @Test
  void aCodeWorksOnceAndUsingItAgainTakesTheTokensBack() {
    String code = this.app.codeFor(this.browser);
    var tokens = this.app.tokens(this.app.exchange(code));

    var again = this.app.exchange(code);

    assertRefusedGrant(again);
    assertThat(this.app.userInfo(tokens.access()).status()).isEqualTo(401);
  }

  @Test
  void aCodeUsedTwiceAtTheSameTimeGivesTokensOnce() throws Exception {
    String code = this.app.codeFor(this.browser);

    List<Page> answers;
    try (var lock =
        hold("SELECT 1 FROM g_user WHERE user_id=? FOR NO KEY UPDATE", this.alice.uuid())) {
      var first = inBackground(() -> this.app.exchange(code));
      var second = inBackground(() -> this.app.exchange(code));
      lock.awaitWaiters(2);
      lock.commit();
      answers = List.of(first.answer(), second.answer());
    }

    assertThat(answers).extracting(Page::status).containsExactlyInAnyOrder(200, 400);
    for (var answer : answers) {
      if (answer.status() == 400) assertRefusedGrant(answer);
      else assertThat(this.app.userInfo(this.app.tokens(answer).access()).status()).isEqualTo(200);
    }
  }

  @Test
  void anInventedCodeIsRefused() {
    assertRefusedGrant(this.app.exchange("made-up"));
  }

  @Test
  void anAccessTokenIsNotACode() {
    String token = this.app.tokensFor(this.browser).access();

    assertRefusedGrant(this.app.exchange(token));
    assertThat(this.app.userInfo(token).status()).isEqualTo(200);
  }

  @Test
  void aCodeIsNotAnAccessToken() {
    assertThat(this.app.userInfo(this.app.codeFor(this.browser)).status()).isEqualTo(401);
  }

  @Test
  void aCodeOfAnotherClientIsRefusedAndNoLongerWorks() {
    String code = this.app.codeFor(this.browser);

    var stolen = app(given.officialClient("Calendar")).exchange(code);

    assertRefusedGrant(stolen);
    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void theAddressHasToBeTheOneTheCodeWasSentTo() {
    String code = this.app.codeFor(this.browser);

    var answer =
        this.app.post(
            "/oauth2/token",
            List.of(
                "grant_type", "authorization_code",
                "code", code,
                "redirect_uri", "https://example.org/other"));

    assertRefusedGrant(answer);
  }

  @Test
  void aWrongSecretIsRefusedAndDoesNotUseUpTheCode() {
    String code = this.app.codeFor(this.browser);

    var answer = exchangeWithSecretInForm(code, "wrong");

    assertThat(answer.status()).isEqualTo(401);
    assertThat(OAuthApp.json(answer)).isEqualTo(Map.of("error", "invalid_client"));
    assertThat(this.app.exchange(code).status()).isEqualTo(200);
  }

  @Test
  void theSecretMayBeInTheForm() {
    String code = this.app.codeFor(this.browser);

    var answer = exchangeWithSecretInForm(code, SECRET);

    assertThat(this.app.tokens(answer).id()).isNotNull();
  }

  @Test
  void aCodeAskedForWithAChallengeNeedsItsVerifier() {
    var wrong = this.app.exchange(codeWithChallenge(), "code_verifier", "b".repeat(43));
    var missing = this.app.exchange(codeWithChallenge());
    var right = this.app.exchange(codeWithChallenge(), "code_verifier", VERIFIER);

    assertRefusedGrant(wrong);
    assertRefusedGrant(missing);
    assertThat(right.status()).isEqualTo(200);
  }

  @Test
  void thereIsNoOtherWayToATokenThanACode() {
    var ownToken = this.app.post("/oauth2/token", List.of("grant_type", "client_credentials"));
    var password =
        this.app.post(
            "/oauth2/token",
            List.of("grant_type", "password", "username", "alice", "password", Given.PASSWORD));

    assertThat(OAuthApp.json(ownToken)).containsEntry("error", "unauthorized_client");
    assertThat(OAuthApp.json(password)).containsEntry("error", "unsupported_grant_type");
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aClientThatWasJustCreatedAndGivenANewSecretWorks() {
    var clients = this.browser.rpc(ClientsServiceRpc.class);
    var created =
        clients.createMyClient(
            CreateMyClientRequest.newBuilder()
                .setPrettyName("Side project")
                .setSvDescription("Ett projekt")
                .setEnDescription("A project")
                .setRedirectUrl(this.wiki.redirectUri())
                .build());
    var project = client(created.getId(), created.getCredentials().getClientSecret());
    assertThat(project.tokensFor(this.browser).id()).isNotNull();

    var reset =
        clients.resetClientSecret(
            ResetClientSecretRequest.newBuilder().setId(created.getId()).build());

    assertThat(project.exchange(project.codeFor(this.browser)).status()).isEqualTo(401);
    var withNewSecret = client(created.getId(), reset.getClientSecret());
    assertThat(withNewSecret.tokensFor(this.browser).id()).isNotNull();
  }

  @Test
  void anExchangeTakesFewQueries() {
    String code = codeWithChallenge();

    var answer = withinQueries(15, () -> this.app.exchange(code, "code_verifier", VERIFIER));

    assertThat(answer.status()).isEqualTo(200);
  }

  private OAuthApp client(String id, String secret) {
    String clientId =
        db.queryForObject(
            "SELECT client_id FROM g_client WHERE client_uid=?::uuid", String.class, id);
    return new OAuthApp(
        new Given.Client(UUID.fromString(id), clientId, secret, this.wiki.redirectUri()),
        this::browser,
        "openid profile");
  }

  private String codeWithChallenge() {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(VERIFIER.getBytes(StandardCharsets.UTF_8));
      return this.app.codeFor(
          this.browser,
          "code_challenge",
          Base64.getUrlEncoder().withoutPadding().encodeToString(hash),
          "code_challenge_method",
          "S256");
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private Page exchangeWithSecretInForm(String code, String secret) {
    var fields =
        List.of(
            "grant_type",
            "authorization_code",
            "code",
            code,
            "redirect_uri",
            this.wiki.redirectUri(),
            "client_id",
            this.wiki.clientId(),
            "client_secret",
            secret);
    var server = browser();
    return server.send(OAuthApp.formRequest(server, "/oauth2/token", fields).build());
  }
}
