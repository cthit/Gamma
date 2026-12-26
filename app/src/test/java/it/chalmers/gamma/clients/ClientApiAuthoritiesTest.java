package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.json;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ClientApiAuthoritiesTest extends GammaTest {

  private Person alice;
  private Given.Client client;
  private Browser program;

  @BeforeEach
  void aliceApprovedTheClient() {
    this.alice = given.member("alice");
    this.client = given.officialClient("app");
    given.approval(this.alice, this.client);
    this.program = with(given.keyOf(this.client));
  }

  @Test
  void theNamesOfTheAuthoritiesOfThisClient() {
    given.authority(this.client, "staff", this.alice);
    given.authority(this.client, "empty");
    given.authority(given.officialClient("other"), "secret");

    assertThat(names("authorities")).containsExactlyInAnyOrder("staff", "empty");
  }

  @Test
  void anAuthority() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.authority(this.client, "staff", this.alice);
    given.authorityOfSuperGroup(this.client, "staff", digit);
    given.authorityOfPost(this.client, "staff", digit, chairman);

    assertThat(ok("authorities/staff"))
        .isEqualTo(
            json(
                """
                {
                  "name": "staff",
                  "superGroups": [DIGIT],
                  "superGroupPosts": [{
                    "superGroup": DIGIT,
                    "post": {
                      "id": "CHAIRMAN",
                      "version": 1,
                      "svName": "Chairman (sv)",
                      "enName": "Chairman"
                    }
                  }],
                  "users": [{
                    "cid": "alice",
                    "nick": "alice",
                    "firstName": "Test",
                    "lastName": "Person",
                    "id": "ALICE",
                    "acceptanceYear": 2020
                  }]
                }
                """
                    .replace(
                        "DIGIT",
                        """
                        {
                          "id": "%s",
                          "name": "digit",
                          "prettyName": "digit",
                          "type": "committee",
                          "svDescription": "Beskrivning av digit",
                          "enDescription": "Description of digit"
                        }
                        """
                            .formatted(digit))
                    .replace("CHAIRMAN", chairman.toString())
                    .replace("ALICE", this.alice.id())));
  }

  @Test
  void anAuthorityNamesOnlyPeopleWhoApprovedThisClient() {
    var locked = given.lockedMember("locked");
    given.approval(locked, this.client);
    var elsewhere = given.member("elsewhere");
    given.approval(elsewhere, given.officialClient("other"));
    given.authority(this.client, "staff", this.alice, locked, elsewhere);

    assertThat(ok("authorities/staff"))
        .contains("alice")
        .doesNotContain("locked")
        .doesNotContain("elsewhere");

    db.update("DELETE FROM g_user_approval WHERE user_id=?", this.alice.uuid());
    assertThat(ok("authorities/staff")).endsWith("\"users\":[]}");
  }

  @Test
  void aMemberWithSeveralStoredAvatarsAppearsOnceInBothLists() {
    given.authority(this.client, "staff", this.alice);
    given.avatar(this.alice, "old.png");
    given.avatar(this.alice, "new.png");

    assertThat(ok("users")).containsOnlyOnce(this.alice.id());
    assertThat(ok("authorities/staff")).containsOnlyOnce(this.alice.id());
  }

  @Test
  void anAuthorityIsShownAsItWasAtOneMoment() {
    var digit = given.committee("digit");
    given.authorityOfSuperGroup(this.client, "staff", digit);

    var answer =
        holdTable("g_super_group")
            .during(
                () -> ok("authorities/staff"),
                other -> {
                  other.update("DELETE FROM g_client_authority");
                  other.update("DELETE FROM g_super_group");
                });

    assertThat(answer).contains(digit.toString());
    assertThat(call("authorities/staff").status()).isEqualTo(404);
  }

  @Test
  void anAuthorityOfManyTakesNoMoreQueriesThanOfOne() {
    given.authority(this.client, "staff", this.alice);
    fillStaff("first");
    ok("authorities/staff");

    withinQueries(9, () -> ok("authorities/staff"));
    for (char c = 'a'; c <= 'j'; c++) fillStaff("cid" + c);
    String many = withinQueries(9, () -> ok("authorities/staff"));

    assertThat(many).contains("cida").contains("cidj");
  }

  private void fillStaff(String name) {
    var person = given.member(name);
    given.approval(person, this.client);
    var superGroup = given.committee(name);
    given.authority(this.client, "staff", person);
    given.authorityOfSuperGroup(this.client, "staff", superGroup);
    given.authorityOfPost(this.client, "staff", superGroup, given.post(name));
  }

  @Test
  void anAuthorityThatThisClientDoesNotHaveIsNotFound() {
    given.authority(given.officialClient("other"), "staff");

    for (String name : List.of("staff", "Not-a-name")) {
      var answer = call("authorities/" + name);
      assertThat(answer.status()).isEqualTo(404);
      assertThat(answer.body())
          .isEqualTo(
              "{\"status\":404,\"error\":\"Not Found\",\"message\":\"Authority Not Found\"}");
    }
  }

  @Test
  void anAuthorityIsHeldDirectlyOrThroughAGroupOrAPostInOne() {
    var digit = given.committee("digit");
    var armit = given.committee("armit");
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    given.membership(this.alice, given.group("digit25", digit), chairman);
    given.authority(this.client, "direct", this.alice);
    given.authorityOfSuperGroup(this.client, "group", digit);
    given.authorityOfPost(this.client, "post", digit, chairman);
    given.authorityOfSuperGroup(this.client, "othergroup", armit);
    given.authorityOfPost(this.client, "otherpost", digit, treasurer);
    given.authorityOfPost(this.client, "otherpost", armit, chairman);
    given.authority(this.client, "otherperson", given.member("bruno"));

    assertThat(heldByAlice()).containsExactlyInAnyOrder("direct", "group", "post");
  }

  @Test
  void anAuthorityThatIsHeldInEveryWayIsNamedOnce() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.membership(this.alice, given.group("digit24", digit), chairman);
    given.membership(this.alice, given.group("digit25", digit), chairman);
    given.authority(this.client, "staff", this.alice);
    given.authorityOfSuperGroup(this.client, "staff", digit);
    given.authorityOfPost(this.client, "staff", digit, chairman);

    assertThat(heldByAlice()).containsExactly("staff");
  }

  @Test
  void theAuthoritiesOfAnotherClientAreNotNamed() {
    var other = given.officialClient("other");
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.membership(this.alice, given.group("digit25", digit), chairman);
    given.authority(other, "direct", this.alice);
    given.authorityOfSuperGroup(other, "group", digit);
    given.authorityOfPost(other, "post", digit, chairman);

    assertThat(heldByAlice()).isEmpty();
  }

  @Test
  void theAuthoritiesOfSomeoneAreNamedWithoutTheirApproval() {
    given.authority(this.client, "staff", given.member("bruno"), given.lockedMember("carol"));

    for (String cid : List.of("bruno", "carol")) {
      var id = db.queryForObject("SELECT user_id FROM g_user WHERE cid=?", UUID.class, cid);
      assertThat(names("authorities/for/" + id)).containsExactly("staff");
    }
    assertThat(names("authorities/for/" + UUID.randomUUID())).isEmpty();
  }

  private List<String> heldByAlice() {
    return names("authorities/for/" + this.alice.id());
  }

  private List<String> names(String path) {
    return List.of(JsonMapper.builder().build().readValue(ok(path), String[].class));
  }

  private Page call(String path) {
    return this.program.getJson("/api/client/v1/" + path);
  }

  private String ok(String path) {
    var answer = call(path);
    assertThat(answer.status()).isEqualTo(200);
    return answer.body();
  }
}
