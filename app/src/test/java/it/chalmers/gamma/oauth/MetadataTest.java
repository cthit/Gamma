package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What Gamma tells programs about itself, so that they find their way. */
class MetadataTest extends OAuthTest {

  @Test
  void theAuthorizationServerOnlyAdvertisesWhatGammaSupports() {
    var page = browser().getJson("/.well-known/oauth-authorization-server");

    assertThat(page.status()).isEqualTo(200);
    assertThat(OAuthApp.json(page)).isEqualTo(shared());
  }

  @Test
  void theOpenidProviderOnlyAdvertisesWhatGammaSupports() {
    var expected = new HashMap<>(shared());
    expected.put("userinfo_endpoint", browser().address() + "/oauth2/userinfo");
    expected.put("subject_types_supported", List.of("public"));
    expected.put("id_token_signing_alg_values_supported", List.of("RS256"));
    expected.put(
        "claims_supported",
        List.of(
            "sub",
            "iss",
            "aud",
            "exp",
            "iat",
            "jti",
            "auth_time",
            "nonce",
            "azp",
            "sid",
            "name",
            "given_name",
            "family_name",
            "nickname",
            "locale",
            "picture",
            "cid",
            "email"));

    var page = browser().getJson("/.well-known/openid-configuration");

    assertThat(page.status()).isEqualTo(200);
    assertThat(OAuthApp.json(page)).isEqualTo(expected);
  }

  @Test
  @SuppressWarnings("unchecked")
  void onlyThePublicPartOfTheKeyIsPublished() {
    var page = browser().getJson("/oauth2/jwks");

    assertThat((List<Map<String, String>>) OAuthApp.json(page).get("keys"))
        .singleElement()
        .satisfies(key ->
            assertThat(key)
                .containsOnlyKeys("kty", "e", "use", "kid", "alg", "n")
                .containsEntry("use", "sig")
                .containsEntry("alg", "RS256"));
  }

  private Map<String, Object> shared() {
    return Map.of(
        "issuer",
        browser().address(),
        "authorization_endpoint",
        browser().address() + "/oauth2/authorize",
        "token_endpoint",
        browser().address() + "/oauth2/token",
        "token_endpoint_auth_methods_supported",
        List.of("client_secret_basic", "client_secret_post"),
        "jwks_uri",
        browser().address() + "/oauth2/jwks",
        "response_types_supported",
        List.of("code"),
        "grant_types_supported",
        List.of("authorization_code"),
        "scopes_supported",
        List.of("openid", "profile", "email"),
        "code_challenge_methods_supported",
        List.of("S256"));
  }
}
