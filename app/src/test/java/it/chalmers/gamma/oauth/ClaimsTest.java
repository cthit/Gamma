package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.math.BigInteger;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What clients are told about the person: in the ID token, and when they ask for more. */
class ClaimsTest extends OAuthTest {

  private Person boss;
  private Browser browser;

  @BeforeEach
  void theBoss() {
    this.boss = given.member("mscott");
    db.update(
        "UPDATE g_user SET first_name='Michael',nick='Boss',last_name='Scott',language='SV' WHERE user_id=?",
        this.boss.uuid());
    this.browser = signIn(this.boss);
  }

  @Test
  void theIdTokenTellsWhoSignedInAndForWhom() {
    var client = given.officialClient("Wiki");
    long now = Instant.now().getEpochSecond();

    var claims = OAuthApp.claims(appWithEmail(client).tokensFor(this.browser).id());

    assertPerson(claims);
    assertThat(claims)
        .containsOnlyKeys(
            "iss",
            "sub",
            "aud",
            "azp",
            "exp",
            "iat",
            "jti",
            "auth_time",
            "nonce",
            "sid",
            "name",
            "given_name",
            "family_name",
            "nickname",
            "locale",
            "picture",
            "cid",
            "email")
        .containsEntry("iss", browser().address())
        .containsEntry("aud", client.clientId())
        .containsEntry("azp", client.clientId())
        .containsEntry("nonce", OAuthApp.NONCE)
        .containsEntry("email", "mscott@example.org");
    assertThat(seconds(claims, "iat")).isBetween(now - 5, now + 5);
    assertThat(seconds(claims, "exp") - seconds(claims, "iat")).isEqualTo(30 * 60);
  }

  @Test
  void tokensAreSignedWithThePublishedKey() throws Exception {
    var tokens = app(given.officialClient("Wiki")).tokensFor(this.browser);

    for (String token : List.of(tokens.id(), tokens.access())) {
      var parts = token.split("\\.");
      var header = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
      var key = publishedKey();
      var signature = Signature.getInstance("SHA256withRSA");
      signature.initVerify(
          KeyFactory.getInstance("RSA")
              .generatePublic(new RSAPublicKeySpec(number(key, "n"), number(key, "e"))));
      signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));

      assertThat(header).contains("\"alg\":\"RS256\"", "\"kid\":\"" + key.get("kid") + "\"");
      assertThat(signature.verify(Base64.getUrlDecoder().decode(parts[2]))).isTrue();
    }
  }

  @Test
  void theAccessTokenSaysNothingAboutThePersonButTheirId() {
    var client = given.officialClient("Wiki");

    var claims = OAuthApp.claims(app(client).tokensFor(this.browser).access());

    assertThat(claims)
        .containsOnlyKeys("iss", "sub", "aud", "scope", "nbf", "iat", "exp", "jti")
        .containsEntry("sub", this.boss.id())
        .containsEntry("aud", client.clientId());
    assertThat(seconds(claims, "exp") - seconds(claims, "iat")).isEqualTo(5 * 60);
  }

  @Test
  void userInfoTellsWhoThePersonIs() {
    var app = appWithEmail(given.officialClient("Wiki"));
    var tokens = app.tokensFor(this.browser);

    var info = withinQueries(6, () -> app.userInfo(tokens.access()));

    assertThat(info.status()).isEqualTo(200);
    assertPerson(OAuthApp.json(info));
    assertThat(OAuthApp.json(info))
        .containsOnlyKeys(
            "sub",
            "name",
            "given_name",
            "family_name",
            "nickname",
            "locale",
            "picture",
            "cid",
            "email")
        .containsEntry("email", "mscott@example.org");
  }

  @Test
  void aClientWithoutTheScopeDoesNotLearnTheEmail() {
    var app = app(given.officialClient("Wiki"));

    var tokens = app.tokensFor(this.browser);

    assertPerson(OAuthApp.claims(tokens.id()));
    assertPerson(OAuthApp.json(app.userInfo(tokens.access())));
    assertThat(OAuthApp.claims(tokens.id())).doesNotContainKey("email");
    assertThat(OAuthApp.json(app.userInfo(tokens.access()))).doesNotContainKey("email");
  }

  @Test
  void aTokenOnlyShowsWhatWasAskedForWithIt() {
    var client = given.officialClient("Wiki");
    given.approval(this.boss, client);
    var app = appWithEmail(client);

    var identity = app.askingFor("openid").tokensFor(this.browser);
    var email = app.askingFor("openid email").tokensFor(this.browser);

    assertThat(OAuthApp.json(app.userInfo(identity.access())))
        .isEqualTo(Map.of("sub", this.boss.id()));
    assertThat(OAuthApp.json(app.userInfo(email.access())))
        .isEqualTo(Map.of("sub", this.boss.id(), "email", "mscott@example.org"));
  }

  @Test
  void aTokenWithoutOpenidIsNoIdentity() {
    var client = given.officialClient("Wiki");
    given.approval(this.boss, client);
    var app = app(client).askingFor("profile");

    var tokens = app.tokensFor(this.browser);
    var info = app.userInfo(tokens.access());

    assertThat(tokens.id()).isNull();
    assertThat(info.status()).isEqualTo(403);
    assertThat(OAuthApp.json(info)).isEqualTo(Map.of("error", "insufficient_scope"));
  }

  @Test
  void userInfoIsUpToDate() {
    var app = app(given.officialClient("Wiki"));
    var tokens = app.tokensFor(this.browser);
    db.update(
        "UPDATE g_user SET nick='Prison Mike',language='EN' WHERE user_id=?", this.boss.uuid());

    var info = OAuthApp.json(app.userInfo(tokens.access()));

    assertThat(info)
        .containsEntry("nickname", "Prison Mike")
        .containsEntry("name", "Michael 'Prison Mike' Scott")
        .containsEntry("locale", "en");
  }

  @Test
  void olderLanguageCodesGiveALocaleOnlyWhenRecognized() {
    var app = app(given.officialClient("Wiki"));
    db.update("UPDATE g_user SET language='sv' WHERE user_id=?", this.boss.uuid());
    var tokens = app.tokensFor(this.browser);
    assertThat(OAuthApp.claims(tokens.id())).containsEntry("locale", "sv");

    db.update("UPDATE g_user SET language='unknown' WHERE user_id=?", this.boss.uuid());
    assertThat(OAuthApp.json(app.userInfo(tokens.access())))
        .containsKey("name")
        .doesNotContainKey("locale");
  }

  @Test
  void someoneWithoutALanguageHasNoLocale() {
    db.update("UPDATE g_user SET language=NULL WHERE user_id=?", this.boss.uuid());

    var tokens = app(given.officialClient("Wiki")).tokensFor(this.browser);

    assertThat(OAuthApp.claims(tokens.id())).containsKey("name").doesNotContainKey("locale");
  }

  @Test
  void userInfoAlsoAnswersAPost() {
    var app = app(given.officialClient("Wiki"));
    var tokens = app.tokensFor(this.browser);

    var info =
        browser()
            .send(
                browser()
                    .request("/oauth2/userinfo")
                    .header("Authorization", "Bearer " + tokens.access())
                    .POST(BodyPublishers.noBody())
                    .build());

    assertPerson(OAuthApp.json(info));
  }

  @Test
  void userInfoNeedsAnAccessToken() {
    var app = app(given.officialClient("Wiki"));
    var tokens = app.tokensFor(this.browser);

    assertThat(app.userInfo("made-up").status()).isEqualTo(401);
    assertThat(app.userInfo(tokens.id()).status()).isEqualTo(401);
    assertThat(browser().getJson("/oauth2/userinfo").status()).isEqualTo(401);
    assertThat(this.browser.getJson("/oauth2/userinfo").status()).isEqualTo(401);
  }

  private void assertPerson(Map<String, Object> claims) {
    assertThat(claims)
        .containsEntry("sub", this.boss.id())
        .containsEntry("name", "Michael 'Boss' Scott")
        .containsEntry("given_name", "Michael")
        .containsEntry("family_name", "Scott")
        .containsEntry("nickname", "Boss")
        .containsEntry("locale", "sv")
        .containsEntry("cid", "mscott");
    assertThat((String) claims.get("picture"))
        .matches(Browser.ORIGIN + "/images/user/avatar/" + this.boss.id() + "\\?v=[0-9a-f]{16}");
  }

  @SuppressWarnings("unchecked")
  private Map<String, String> publishedKey() {
    var keys =
        (List<Map<String, String>>) OAuthApp.json(browser().getJson("/oauth2/jwks")).get("keys");
    assertThat(keys).hasSize(1);
    return keys.getFirst();
  }

  private static BigInteger number(Map<String, String> key, String name) {
    return new BigInteger(1, Base64.getUrlDecoder().decode(key.get(name)));
  }

  private static long seconds(Map<String, Object> claims, String name) {
    return (Integer) claims.get(name);
  }
}
