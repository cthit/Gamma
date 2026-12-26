package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Page;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** {@code /api/info/v1}, which the public website reads. */
class InfoApiTest extends YearbookSetup {

  private static final String BLOB = "/api/info/v1/blob";
  private static final String USERS = "/api/info/v1/users/";

  @Test
  void theBlobHasTheMembersOfTheChosenTypes() {
    var chairman = given.post("Chairman");
    emailPrefix(chairman, "ordf");
    var digit = superGroup("digIT", "committee");
    var group = group("digIT24", digit, 2024, null);
    images(group, null, "cover.jpg");
    var alice = member("alice", "Ali", "Alice", "Åberg");
    given.membership(alice, group, chairman, "Boss");
    superGroup("styrIT", "board");

    var answer = with(given.apiKey("INFO", "committee")).getJson(BLOB);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.body())
        .isEqualTo(
            json(
                """
                [{"type":"committee","superGroups":[
                  {"superGroup":
                    {"id":"%s","name":"digit","prettyName":"digIT","type":"committee",
                     "svDescription":"Beskrivning av digit","enDescription":"Description of digit"},
                   "hasBanner":true,"hasAvatar":false,
                   "members":[
                    {"user":{"cid":"alice","nick":"Ali","firstName":"Alice","lastName":"Åberg","id":"%s","acceptanceYear":2020},
                     "post":{"id":"%s","svName":"Chairman (sv)","enName":"Chairman","emailPrefix":"ordf"},
                     "unofficialPostName":"Boss"}]}]}]
                """,
                digit, alice.uuid(), chairman));
  }

  @Test
  void whatIsMissingIsNullOrEmptyButAlwaysThere() {
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET email_prefix=NULL");
    var digit = superGroup("digIT", "committee");
    var alice = given.member("alice");
    given.membership(alice, group("digIT24", digit), chairman);

    var body = with(given.apiKey("INFO", "committee")).getJson(BLOB).body();

    assertThat(body).contains("\"hasBanner\":false,\"hasAvatar\":false");
    assertThat(body).contains("\"emailPrefix\":null},\"unofficialPostName\":null}");
  }

  @Test
  void typesSuperGroupsPostsAndPeopleAreInAFixedOrder() {
    var treasurer = given.post("Treasurer");
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET post_order=1-post_order");
    var styrit = superGroup("styrIT", "board");
    superGroup("Zebra", "committee");
    superGroup("armIT", "committee");
    var group = group("styrIT24", styrit);
    var bella = given.member("bella");
    given.membership(bella, group, treasurer);
    given.membership(bella, group, chairman);
    given.membership(given.member("alice"), group, chairman);

    var body = with(given.apiKey("INFO", "society", "committee", "board")).getJson(BLOB).body();

    assertThat(values(body, "type"))
        .containsExactly("board", "board", "committee", "committee", "committee", "society");
    assertThat(values(body, "name")).containsExactly("styrit", "armit", "zebra");
    assertThat(values(body, "cid")).containsExactly("alice", "bella", "bella");
    assertThat(values(body, "enName")).containsExactly("Chairman", "Chairman", "Treasurer");
  }

  @Test
  void aTypeOrSuperGroupWithNothingInItIsAnEmptyList() {
    var key = given.apiKey("INFO", "committee", "society");
    superGroup("digIT", "committee");

    assertThat(with(key).getJson(BLOB).body())
        .contains("\"members\":[]")
        .endsWith("{\"type\":\"society\",\"superGroups\":[]}]");
  }

  @Test
  void aKeyWithoutTypesSeesNothing() {
    superGroup("digIT", "committee");

    assertThat(with(given.apiKey("INFO")).getJson(BLOB).body()).isEqualTo("[]");
  }

  @Test
  void theTypesOfAnotherKeyAreNotShown() {
    var alice = given.member("alice");
    given.membership(
        alice, group("digIT24", superGroup("digIT", "committee")), given.post("Chairman"));
    given.apiKey("INFO", "committee");
    var website = with(given.apiKey("INFO", "board"));

    assertThat(website.getJson(BLOB).body()).isEqualTo("[{\"type\":\"board\",\"superGroups\":[]}]");
    assertThat(website.getJson(USERS + alice.id()).body()).endsWith("\"groups\":[]}");
  }

  @Test
  void theMembersOfAllYearsAreIncludedAndTheImagesOfAnyYearCount() {
    var chairman = given.post("Chairman");
    var digit = superGroup("digIT", "committee");
    var older = group("digIT23", digit, 2023, null);
    images(older, "us.png", null);
    given.membership(given.member("bella"), older, chairman);
    given.membership(given.member("alice"), group("digIT24", digit, 2024, null), chairman);

    var body = with(given.apiKey("INFO", "committee")).getJson(BLOB).body();

    assertThat(values(body, "cid")).containsExactly("alice", "bella");
    assertThat(body).contains("\"hasBanner\":false,\"hasAvatar\":true");
  }

  @Test
  void lockedPeopleAreNotIncluded() {
    var chairman = given.post("Chairman");
    var group = group("digIT24", superGroup("digIT", "committee"));
    var bruno = given.lockedMember("bruno");
    given.membership(bruno, group, chairman);
    given.membership(given.member("alice"), group, chairman);
    var website = with(given.apiKey("INFO", "committee"));

    assertThat(values(website.getJson(BLOB).body(), "cid")).containsExactly("alice");
    assertNotFound(website.getJson(USERS + bruno.id()));
  }

  @Test
  void aPersonIsShownWithTheirGroupsOfTheChosenTypes() {
    var chairman = given.post("Chairman");
    emailPrefix(chairman, "ordf");
    var digit = superGroup("digIT", "committee");
    var group = group("digIT24", digit, 2024, 2025);
    prettyName(group, "digIT");
    createdAt(group, "2024-09-01 12:00");
    images(group, null, "cover.jpg");
    var alice = member("alice", "Ali", "Alice", "Andersson");
    given.membership(alice, group, chairman, "Boss");
    given.membership(alice, group("styrIT24", superGroup("styrIT", "board")), chairman);

    var answer = with(given.apiKey("INFO", "committee")).getJson(USERS + alice.id());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body())
        .isEqualTo(
            json(
                """
                {"user":{"cid":"alice","nick":"Ali","firstName":"Alice","lastName":"Andersson","id":"%s","acceptanceYear":2020},
                 "groups":[
                  {"group":
                    {"id":"%s","name":"digit24","prettyName":"digIT 24/25","baseName":"digIT",
                     "yearStart":2024,"yearEnd":2025,"years":"24/25",
                     "superGroup":
                      {"id":"%s","version":1,"name":"digit","prettyName":"digIT","type":"committee",
                       "svDescription":"Beskrivning av digit","enDescription":"Description of digit"},
                     "version":1,"createdAt":"2024-09-01T12:00:00Z",
                     "avatarVersion":"%s","bannerVersion":"%s"},
                   "post":{"id":"%s","version":1,"svName":"Chairman (sv)","enName":"Chairman","emailPrefix":"ordf","order":0}}]}
                """,
                alice.uuid(), group, digit, NO_GROUP_AVATAR, version("cover.jpg"), chairman));
  }

  @Test
  void aGroupWithoutYearsHasNullYears() {
    var alice = given.member("alice");
    given.membership(
        alice, group("digIT24", superGroup("digIT", "committee")), given.post("Chairman"));

    assertThat(with(given.apiKey("INFO", "committee")).getJson(USERS + alice.id()).body())
        .contains(
            "\"prettyName\":\"digIT24\",\"baseName\":\"digIT24\",\"yearStart\":null,\"yearEnd\":null,\"years\":null");
  }

  @Test
  void aPersonWhoDoesNotExistIsNotFound() {
    assertNotFound(with(given.apiKey("INFO")).getJson(USERS + UUID.randomUUID()));
  }

  @Test
  void anIdThatIsNotAnIdIsABadRequest() {
    var answer = with(given.apiKey("INFO")).getJson(USERS + "alice");

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.body())
        .isEqualTo("{\"status\":400,\"error\":\"Bad Request\",\"message\":\"Bad Request\"}");
  }

  @Test
  void onlyAnInfoKeyMayRead() {
    var alice = given.member("alice");
    var forbidden = "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"FORBIDDEN\"}";

    for (var key :
        new ApiKey[] {
          given.apiKey("ACCOUNT_SCAFFOLD", "committee"),
          given.apiKey("ALLOW_LIST"),
          given.keyOf(given.officialClient("calendar"))
        }) {
      assertThat(with(key).getJson(BLOB).status()).isEqualTo(403);
      assertThat(with(key).getJson(BLOB).body()).isEqualTo(forbidden);
      assertThat(with(key).getJson(USERS + alice.id()).body()).isEqualTo(forbidden);
    }
  }

  @Test
  void withoutAKeyThatExistsTheAnswerIsEmptyAndUnauthorized() {
    var key = given.apiKey("INFO", "committee");
    var wrongToken = new ApiKey(key.uuid(), "wrong");
    var unknown = new ApiKey(UUID.randomUUID(), key.token());

    for (var answer :
        new Page[] {
          browser().getJson(BLOB),
          with(wrongToken).getJson(BLOB),
          with(unknown).getJson(BLOB),
          browser().with("Authorization", "pre-shared nonsense").getJson(BLOB),
          browser().with("Authorization", "Bearer " + key.token()).getJson(BLOB),
          signIn(given.admin("alice")).getJson(BLOB)
        }) {
      assertThat(answer.status()).isEqualTo(401);
      assertThat(answer.body()).isEmpty();
    }
  }

  @Test
  void aDeletedKeyStopsWorkingAtOnce() {
    var key = given.apiKey("INFO", "committee");
    var website = with(key);
    assertThat(website.getJson(BLOB).status()).isEqualTo(200);

    db.update("DELETE FROM g_api_key WHERE api_key_id=?", key.uuid());

    assertThat(website.getJson(BLOB).status()).isEqualTo(401);
  }

  @Test
  void aLargerDirectoryNeedsNoMoreQueries() {
    var chairman = given.post("Chairman");
    var website = with(given.apiKey("INFO", "committee"));
    var alice = given.member("alice");
    for (int i = 0; i < 12; i++) {
      var superGroup = superGroup("group" + i, "committee");
      given.membership(alice, group("group" + i + "-24", superGroup), chairman);
      given.membership(
          given.member("person" + (char) ('a' + i)),
          group("group" + i + "-25", superGroup),
          chairman);
    }

    var blob = withinQueries(2, () -> website.getJson(BLOB));
    var person = withinQueries(3, () -> website.getJson(USERS + alice.id()));

    assertThat(values(blob.body(), "cid")).hasSize(24);
    assertThat(values(person.body(), "baseName")).hasSize(12);
  }

  private static void assertNotFound(Page answer) {
    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.body())
        .isEqualTo(
            "{\"status\":404,\"error\":\"Not Found\",\"message\":\"USER_NOT_FOUND_RESPONSE\"}");
  }
}
