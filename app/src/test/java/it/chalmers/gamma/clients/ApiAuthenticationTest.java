package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.json;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.ListApiKeysRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Page;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Who gets into {@code /api}, and what the key of each kind opens. */
class ApiAuthenticationTest extends GammaTest {

  private static final String FORBIDDEN =
      "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"FORBIDDEN\"}";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "pre-shared ",
        "pre-shared ID",
        "pre-shared ID:",
        "pre-shared ID:wrong",
        "pre-shared not-an-id:TOKEN",
        "pre-shared 00000000-0000-0000-0000-000000000000:TOKEN",
        "Pre-shared ID:TOKEN",
        "Bearer ID:TOKEN",
        "ID:TOKEN"
      })
  void withoutARightKeyNothingIsAnswered(String authorization) {
    var key = given.apiKey("INFO");
    String header = authorization.replace("ID", key.id()).replace("TOKEN", key.token());

    assertUnauthorized(browser().with("Authorization", header).getJson("/api/info/v1/blob"));
    assertThat(with(key).getJson("/api/info/v1/blob").status()).isEqualTo(200);
  }

  @Test
  void withoutAnyKeyAnUnknownPathIsNotToldApart() {
    assertUnauthorized(browser().getJson("/api/info/v1/blob"));
    assertUnauthorized(browser().getJson("/api/does-not-exist"));
  }

  @Test
  void beingSignedInOpensNoApi() {
    var admin = signIn(given.admin("admin"));

    for (String path :
        new String[] {
          "/api/client/v1/groups",
          "/api/info/v1/blob",
          "/api/account-scaffold/v1/users",
          "/api/allow-list/v1"
        }) {
      assertUnauthorized(admin.getJson(path));
    }
  }

  @Test
  void theKeyOfOneCannotBeUsedWithTheTokenOfAnother() {
    var one = given.apiKey("INFO");
    var other = given.apiKey("INFO");

    assertUnauthorized(with(new ApiKey(one.uuid(), other.token())).getJson("/api/info/v1/blob"));
  }

  @Test
  void aClientKeyThatNoClientHasIsRefused() {
    var key = given.apiKey("INFO");
    db.update("UPDATE g_api_key SET key_type='CLIENT'");

    assertUnauthorized(with(key).getJson("/api/client/v1/groups"));
  }

  @Test
  void theClientOfALockedOwnerStillReadsTheApi() {
    var key = given.keyOf(given.clientOf(given.lockedMember("bruno"), "own"));

    assertThat(with(key).getJson("/api/client/v1/groups").status()).isEqualTo(200);
  }

  @Test
  void aKeyIsNoSessionAndGetsNone() {
    var program = with(given.apiKey("INFO"));

    program.getJson("/api/info/v1/blob");

    assertThat(program.sessionId()).isNull();
    assertThat(redis.keys("spring:session:sessions:*")).isEmpty();
  }

  @Test
  void aKeyIsNoAdminOutsideTheApi() {
    var program = with(given.apiKey("INFO")).rpc(ApiKeysServiceRpc.class);

    var refused = refused(() -> program.listApiKeys(ListApiKeysRequest.getDefaultInstance()));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).startsWith("/login");
  }

  @Test
  void theSecretOfAClientIsNoAdminEither() {
    var client = given.officialClient("official");
    String basic =
        Base64.getEncoder()
            .encodeToString(
                (client.clientId() + ":" + client.secret()).getBytes(StandardCharsets.UTF_8));
    var program = browser().with("Authorization", "Basic " + basic).rpc(ApiKeysServiceRpc.class);

    var refused = refused(() -> program.listApiKeys(ListApiKeysRequest.getDefaultInstance()));

    assertThat(refused.code()).isEqualTo("unauthenticated");
  }

  @Test
  void eachKindOfKeyOpensItsOwnApi() {
    var alice = given.member("alice");
    var client = given.officialClient("official");
    given.approval(alice, client);
    var programs =
        new Browser[] {
          with(given.keyOf(client)),
          with(given.apiKey("INFO")),
          with(given.apiKey("ACCOUNT_SCAFFOLD")),
          with(given.apiKey("ALLOW_LIST"))
        };
    var table = new ArrayList<String>();
    for (String path :
        new String[] {
          "client/v1/groups",
          "client/v1/superGroups",
          "client/v1/users",
          "client/v1/users/ALICE",
          "client/v1/groups/for/ALICE",
          "client/v1/authorities",
          "client/v1/authorities/staff",
          "client/v1/authorities/for/ALICE",
          "info/v1/blob",
          "info/v1/users/ALICE",
          "account-scaffold/v1/supergroups",
          "account-scaffold/v1/users",
          "allow-list/v1"
        }) {
      var row = new StringBuilder("%-32s".formatted(path));
      for (Browser program : programs) {
        var answer = program.getJson("/api/" + path.replace("ALICE", alice.id()));
        if (answer.status() == 403) assertThat(answer.body()).isEqualTo(FORBIDDEN);
        row.append(' ').append(answer.status());
      }
      table.add(row.toString());
    }

    assertThat(String.join("\n", table))
        .isEqualTo(
            """
            client/v1/groups                 200 403 403 403
            client/v1/superGroups            200 403 403 403
            client/v1/users                  200 403 403 403
            client/v1/users/ALICE            200 200 404 404
            client/v1/groups/for/ALICE       200 200 404 404
            client/v1/authorities            200 403 403 403
            client/v1/authorities/staff      404 403 403 403
            client/v1/authorities/for/ALICE  200 403 403 403
            info/v1/blob                     403 200 403 403
            info/v1/users/ALICE              200 200 403 403
            account-scaffold/v1/supergroups  403 403 200 403
            account-scaffold/v1/users        403 403 200 403
            allow-list/v1                    403 403 403 403\
            """);
  }

  @Test
  void aPathThatDoesNotExistIsNotFound() {
    var program = with(given.apiKey("INFO"));

    var answer = program.getJson("/api/info/v1/does-not-exist");
    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.body())
        .isEqualTo("{\"status\":404,\"error\":\"Not Found\",\"message\":\"Not Found\"}");

    var page = program.get("/api/info/v1/does-not-exist");
    assertThat(page.status()).isEqualTo(404);
    assertThat(page.header("Content-Type")).startsWith("text/html");
    assertThat(page.body()).contains("<meta name=\"gamma-error-kind\" content=\"not-found\">");
  }

  @Test
  void aWrongRequestGetsAnErrorOfTheSameShape() {
    var program = with(given.apiKey("INFO"));

    var noId = program.getJson("/api/info/v1/users/alice");
    assertThat(noId.status()).isEqualTo(400);
    assertThat(noId.body())
        .isEqualTo("{\"status\":400,\"error\":\"Bad Request\",\"message\":\"Bad Request\"}");

    var wrongMethod =
        program.send(program.request("/api/info/v1/blob").DELETE().header("Accept", "*/*").build());
    assertThat(wrongMethod.status()).isEqualTo(405);
    assertThat(wrongMethod.header("Allow")).isEqualTo("GET");
    assertThat(wrongMethod.body())
        .isEqualTo(
            json(
                """
                {"status": 405, "error": "Method Not Allowed", "message": "Method Not Allowed"}
                """));
  }

  @Test
  void anAnswerIsNeverCached() {
    var answer = with(given.apiKey("INFO")).getJson("/api/info/v1/blob");

    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.header("Cache-Control"))
        .isEqualTo("no-cache, no-store, max-age=0, must-revalidate");
  }

  @Test
  void aProgramPostsWithoutACsrfToken() {
    var program = with(given.apiKey("ALLOW_LIST"));

    var answer =
        program.send(
            program
                .request("/api/allow-list/v1")
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{\"cids\":[\"newcid\"]}"))
                .build());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(db.queryForList("SELECT cid FROM g_allow_list", String.class))
        .containsExactly("newcid");
  }

  private static void assertUnauthorized(Page answer) {
    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.body()).isEmpty();
    assertThat(answer.location()).isNull();
  }
}
