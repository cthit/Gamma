package it.chalmers.gamma.directory;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Picture;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InfoApiTest extends GammaTest {

  private static final String BLOB = "/api/info/v1/blob";
  private static final String USERS = "/api/info/v1/users/";

  @Test
  void theBlobHasTheMembersOfTheChosenTypes() {
    var chairman = given.post("Chairman", "ordf");
    var digit = given.committee("digIT");
    var group = given.group("digIT24", digit, 2024, null);
    given.images(group, null, "cover.jpg");
    var alice = given.member("alice", "Ali", "Alice", "Åberg");
    given.membership(alice, group, chairman, "Boss");
    given.board("styrIT");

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
  void olderImageRowsDoNotRepeatMembersOrAdvertiseAnOldBanner() {
    var group = given.group("digIT24", given.committee("digIT"));
    given.membership(given.member("alice"), group, given.post("Chairman"));
    given.images(group, "new.png", null);
    given.images(group, null, "old.jpg");
    db.update("UPDATE g_group_images_uri SET updated_at='2001-01-01' WHERE banner_uri='old.jpg'");

    var body = with(given.apiKey("INFO", "committee")).getJson(BLOB).body();

    assertThat(values(body, "cid")).containsExactly("alice");
    assertThat(body).contains("\"hasBanner\":false,\"hasAvatar\":true");
  }

  @Test
  void whatIsMissingIsNullOrEmptyButAlwaysThere() {
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET email_prefix=NULL");
    var digit = given.committee("digIT");
    var alice = given.member("alice");
    given.membership(alice, given.group("digIT24", digit), chairman);

    var body = with(given.apiKey("INFO", "committee")).getJson(BLOB).body();

    assertThat(body).contains("\"hasBanner\":false,\"hasAvatar\":false");
    assertThat(body).contains("\"emailPrefix\":null},\"unofficialPostName\":null}");
  }

  @Test
  void typesSuperGroupsPostsAndPeopleAreInAFixedOrder() {
    var treasurer = given.post("Treasurer");
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET post_order=1-post_order");
    var styrit = given.board("styrIT");
    given.committee("Zebra");
    given.committee("armIT");
    var group = given.group("styrIT24", styrit);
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
    given.committee("digIT");

    assertThat(with(key).getJson(BLOB).body())
        .contains("\"members\":[]")
        .endsWith("{\"type\":\"society\",\"superGroups\":[]}]");
  }

  @Test
  void aKeyWithoutTypesSeesNothing() {
    given.committee("digIT");

    assertThat(with(given.apiKey("INFO")).getJson(BLOB).body()).isEqualTo("[]");
  }

  @Test
  void theTypesOfAnotherKeyAreNotShown() {
    var alice = given.member("alice");
    given.membership(
        alice, given.group("digIT24", given.committee("digIT")), given.post("Chairman"));
    given.apiKey("INFO", "committee");
    var website = with(given.apiKey("INFO", "board"));

    assertThat(website.getJson(BLOB).body()).isEqualTo("[{\"type\":\"board\",\"superGroups\":[]}]");
    assertThat(website.getJson(USERS + alice.id()).body()).endsWith("\"groups\":[]}");
  }

  @Test
  void theMembersOfAllYearsAreIncludedAndTheImagesOfAnyYearCount() {
    var chairman = given.post("Chairman");
    var digit = given.committee("digIT");
    var older = given.group("digIT23", digit, 2023, null);
    given.images(older, "us.png", null);
    given.membership(given.member("bella"), older, chairman);
    given.membership(given.member("alice"), given.group("digIT24", digit, 2024, null), chairman);

    var body = with(given.apiKey("INFO", "committee")).getJson(BLOB).body();

    assertThat(values(body, "cid")).containsExactly("alice", "bella");
    assertThat(body).contains("\"hasBanner\":false,\"hasAvatar\":true");
  }

  @Test
  void lockedPeopleAreNotIncluded() {
    var chairman = given.post("Chairman");
    var group = given.group("digIT24", given.committee("digIT"));
    var bruno = given.lockedMember("bruno");
    given.membership(bruno, group, chairman);
    given.membership(given.member("alice"), group, chairman);
    var website = with(given.apiKey("INFO", "committee"));

    assertThat(values(website.getJson(BLOB).body(), "cid")).containsExactly("alice");
    assertNotFound(website.getJson(USERS + bruno.id()));
  }

  @Test
  void aPersonIsShownWithTheirGroupsOfTheChosenTypes() {
    var chairman = given.post("Chairman", "ordf");
    var digit = given.committee("digIT");
    var group = given.group("digit24", "digIT", digit, 2024, 2025);
    db.update("UPDATE g_super_group SET version=2");
    db.update("UPDATE g_group SET version=4,created_at='2024-09-01 12:30:15.25'");
    db.update("UPDATE g_post SET version=3");
    given.images(group, null, "cover.jpg");
    var alice = given.member("alice", "Ali", "Alice", "Andersson");
    given.membership(alice, group, chairman, "Boss");
    given.membership(alice, given.group("styrIT24", given.board("styrIT")), chairman);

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
                      {"id":"%s","version":2,"name":"digit","prettyName":"digIT","type":"committee",
                       "svDescription":"Beskrivning av digit","enDescription":"Description of digit"},
                     "version":4,"createdAt":"2024-09-01T12:30:15.250Z",
                     "avatarVersion":"%s","bannerVersion":"%s"},
                   "post":{"id":"%s","version":3,"svName":"Chairman (sv)","enName":"Chairman","emailPrefix":"ordf","order":0}}]}
                """,
                alice.uuid(),
                group,
                digit,
                Picture.NO_GROUP_AVATAR,
                Picture.versionOf("cover.jpg"),
                chairman));
  }

  @Test
  void aGroupWithoutYearsHasNullYears() {
    var alice = given.member("alice");
    given.membership(
        alice, given.group("digIT24", given.committee("digIT")), given.post("Chairman"));

    assertThat(with(given.apiKey("INFO", "committee")).getJson(USERS + alice.id()).body())
        .contains(
            "\"prettyName\":\"digIT24\",\"baseName\":\"digIT24\",\"yearStart\":null,\"yearEnd\":null,\"years\":null");
  }

  @Test
  void aPersonWhoDoesNotExistIsNotFound() {
    assertNotFound(with(given.apiKey("INFO")).getJson(USERS + UUID.randomUUID()));
  }

  @Test
  void aClientReadsOnlyPeopleWhoApprovedIt() {
    var alice = given.member("alice");
    var client = given.officialClient("calendar");
    var program = with(given.keyOf(client));
    assertThat(program.getJson(USERS + alice.id()).status()).isEqualTo(403);

    given.approval(alice, client);

    var response = withinQueries(3, () -> program.getJson(USERS + alice.id()));
    assertThat(response.status()).isEqualTo(200);
  }

  @Test
  void aClientCannotLookUpALockedPersonOrUseAWithdrawnApproval() {
    var client = given.officialClient("calendar");
    var locked = given.lockedMember("locked");
    var withdrawn = given.member("withdrawn");
    given.approval(locked, client);
    given.contactReminder(withdrawn, client);
    var program = with(given.keyOf(client));

    assertNotFound(program.getJson(USERS + locked.id()));
    assertThat(program.getJson(USERS + withdrawn.id()).status()).isEqualTo(403);
  }

  @Test
  void aLargerDirectoryNeedsNoMoreQueries() {
    var chairman = given.post("Chairman");
    var website = with(given.apiKey("INFO", "committee"));
    var alice = given.member("alice");
    for (int i = 0; i < 12; i++) {
      var superGroup = given.committee("group" + i);
      given.membership(alice, given.group("group" + i + "-24", superGroup), chairman);
      given.membership(
          given.member("person" + (char) ('a' + i)),
          given.group("group" + i + "-25", superGroup),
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
