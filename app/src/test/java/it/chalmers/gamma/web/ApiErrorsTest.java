package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** How {@code /api} refuses. What it answers otherwise is tested with each API. */
class ApiErrorsTest extends GammaTest {

  private static final String BLOB = "/api/info/v1/blob";

  @Test
  void aCallWithoutAKeyIsAnsweredWithNothing() {
    for (var caller : new Page[] {browser().getJson(BLOB), signedInCall()}) {
      assertThat(caller.status()).isEqualTo(401);
      assertThat(caller.body()).isEmpty();
      assertThat(caller.location()).isNull();
      assertThat(caller.headers().allValues("Set-Cookie")).isEmpty();
    }
  }

  private Page signedInCall() {
    return signIn(given.admin("root")).getJson(BLOB);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "pre-shared ID:wrong",
        "pre-shared ID",
        "pre-shared nonsense",
        "pre-shared 00000000-0000-0000-0000-000000000000:TOKEN",
        "pre-shared: ID:TOKEN",
        "Bearer ID:TOKEN"
      })
  void aKeyThatIsWrongInAnyWayIsNotAccepted(String authorization) {
    var key = given.apiKey("INFO");
    String header = authorization.replace("ID", key.id()).replace("TOKEN", key.token());

    var answer = browser().with("Authorization", header).getJson(BLOB);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.body()).isEmpty();
    assertThat(with(key).getJson(BLOB).status()).isEqualTo(200);
  }

  @Test
  void aKeyIsForTheApiAndNotForTheCallsOfThePages() {
    given.member("alice");
    var program = with(given.apiKey("INFO"));

    var refused =
        refused(() ->
            program.rpc(PeopleServiceRpc.class).listPeople(ListPeopleRequest.getDefaultInstance()));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).startsWith("/login");
  }

  @Test
  void aKeyStartsNoSession() {
    var program = with(given.apiKey("INFO"));

    assertThat(program.getJson(BLOB).headers().allValues("Set-Cookie")).isEmpty();
    assertThat(redis.keys("spring:session:*")).isEmpty();
  }

  @Test
  void aKeyOfAnotherTypeIsForbidden() {
    var answer = with(given.apiKey("ALLOW_LIST")).getJson(BLOB);

    assertJson(answer, 403, "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"FORBIDDEN\"}");
  }

  @Test
  void eachApiHasItsOwnTextForWhatIsMissing() {
    var info = with(given.apiKey("INFO"));
    var client = with(given.keyOf(given.officialClient("app")));

    assertJson(
        info.getJson("/api/info/v1/users/" + UUID.randomUUID()),
        404,
        "{\"status\":404,\"error\":\"Not Found\",\"message\":\"USER_NOT_FOUND_RESPONSE\"}");
    assertJson(
        client.getJson("/api/client/v1/users/" + UUID.randomUUID()),
        404,
        "{\"status\":404,\"error\":\"Not Found\",\"message\":\"User Not Found Or Unauthorized\"}");
    assertJson(
        client.getJson("/api/client/v1/authorities/nope"),
        404,
        "{\"status\":404,\"error\":\"Not Found\",\"message\":\"Authority Not Found\"}");
  }

  @Test
  void aPathOrIdThatIsNoneIsRefusedWithoutDetails() {
    var info = with(given.apiKey("INFO"));

    assertJson(
        info.getJson("/api/info/v1/nope"),
        404,
        "{\"status\":404,\"error\":\"Not Found\",\"message\":\"Not Found\"}");
    assertJson(
        info.getJson("/api/info/v1/users/nope"),
        400,
        "{\"status\":400,\"error\":\"Bad Request\",\"message\":\"Bad Request\"}");
    assertJson(
        info.postJson(BLOB, "{}"),
        405,
        "{\"status\":405,\"error\":\"Method Not Allowed\",\"message\":\"Method Not Allowed\"}");
  }

  @Test
  void aBodyThatCannotBeReadIsRefusedWithoutDetails() {
    var allowList = with(given.apiKey("ALLOW_LIST"));

    assertJson(
        allowList.postJson("/api/allow-list/v1", "{"),
        400,
        "{\"status\":400,\"error\":\"Bad Request\",\"message\":\"Bad Request\"}");
    assertJson(
        allowList.send(
            allowList
                .request("/api/allow-list/v1")
                .header("Content-Type", "text/plain")
                .POST(BodyPublishers.ofString("alice"))
                .build()),
        415,
        "{\"status\":415,\"error\":\"Unsupported Media Type\",\"message\":\"Unsupported Media Type\"}");
  }

  private static void assertJson(Page answer, int status, String body) {
    assertThat(answer.status()).isEqualTo(status);
    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.body()).isEqualTo(body);
  }
}
