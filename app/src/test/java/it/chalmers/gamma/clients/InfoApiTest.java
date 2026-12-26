package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.json;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@code /api/info/v1}, which chalmers.it reads. The bodies are contracts, also their order. */
class InfoApiTest extends GammaTest {

  private Person alice;
  private UUID digit;
  private UUID group;
  private UUID chairman;
  private Browser program;

  @BeforeEach
  void aliceIsChairmanOfDigit() {
    this.alice = given.member("alice");
    this.digit = given.superGroup("digit", "committee");
    this.group = given.group("digit2526", this.digit, 2025, 2026);
    this.chairman = given.post("Chairman");
    db.update("UPDATE g_post SET email_prefix='chair',version=3");
    db.update("UPDATE g_super_group SET version=2,pretty_name='digIT'");
    db.update(
        "UPDATE g_group SET version=4,pretty_name='digIT',created_at='2025-07-01 12:30:15.25'");
    given.membership(this.alice, this.group, this.chairman, "Boss");
    this.program = with(given.apiKey("INFO", "committee"));
  }

  @Test
  void aPersonWithTheirGroups() {
    assertThat(ok("users/" + this.alice.id()))
        .isEqualTo(
            json(
                """
                {
                  "user": ALICE,
                  "groups": [{
                    "group": {
                      "id": "GROUP",
                      "name": "digit2526",
                      "prettyName": "digIT 25/26",
                      "baseName": "digIT",
                      "yearStart": 2025,
                      "yearEnd": 2026,
                      "years": "25/26",
                      "superGroup": {
                        "id": "DIGIT",
                        "version": 2,
                        "name": "digit",
                        "prettyName": "digIT",
                        "type": "committee",
                        "svDescription": "Beskrivning av digit",
                        "enDescription": "Description of digit"
                      },
                      "version": 4,
                      "createdAt": "2025-07-01T12:30:15.250Z",
                      "avatarVersion": "b7d29d057a6e9c48",
                      "bannerVersion": "06ce0d11c2e7bfc2"
                    },
                    "post": {
                      "id": "CHAIRMAN",
                      "version": 3,
                      "svName": "Chairman (sv)",
                      "enName": "Chairman",
                      "emailPrefix": "chair",
                      "order": 0
                    }
                  }]
                }
                """
                    .replace("ALICE", person(this.alice))
                    .replace("GROUP", this.group.toString())
                    .replace("DIGIT", this.digit.toString())
                    .replace("CHAIRMAN", this.chairman.toString())));
  }

  @Test
  void aGroupWithoutYearsHasNullsForThem() {
    db.update("UPDATE g_group SET year_start=NULL,year_end=NULL");

    assertThat(ok("users/" + this.alice.id()))
        .contains(
            "\"prettyName\":\"digIT\",\"baseName\":\"digIT\",\"yearStart\":null,\"yearEnd\":null,\"years\":null,");
  }

  @Test
  void everyoneInTheGroupsOfThePermittedTypes() {
    given.superGroup("board", "board");
    db.update(
        "INSERT INTO g_group_images_uri(group_id,banner_uri,version,created_at,updated_at) VALUES(?,'x.png',1,now(),now())",
        this.group);

    assertThat(ok("blob"))
        .isEqualTo(
            json(
                """
                [{
                  "type": "committee",
                  "superGroups": [{
                    "superGroup": {
                      "id": "DIGIT",
                      "name": "digit",
                      "prettyName": "digIT",
                      "type": "committee",
                      "svDescription": "Beskrivning av digit",
                      "enDescription": "Description of digit"
                    },
                    "hasBanner": true,
                    "hasAvatar": false,
                    "members": [{
                      "user": ALICE,
                      "post": {
                        "id": "CHAIRMAN",
                        "svName": "Chairman (sv)",
                        "enName": "Chairman",
                        "emailPrefix": "chair"
                      },
                      "unofficialPostName": "Boss"
                    }]
                  }]
                }]
                """
                    .replace("ALICE", person(this.alice))
                    .replace("DIGIT", this.digit.toString())
                    .replace("CHAIRMAN", this.chairman.toString())));
  }

  @Test
  void everythingIsSortedByTypeSuperGroupPostAndCid() {
    var treasurer = given.post("Treasurer");
    var armit = given.group("armit25", given.superGroup("armit", "committee"));
    given.membership(this.alice, armit, treasurer);
    given.membership(given.member("carol"), armit, this.chairman);
    given.membership(given.member("bruno"), armit, this.chairman);
    given.membership(
        given.member("david"),
        given.group("styrit25", given.superGroup("styrit", "board")),
        treasurer);

    String blob = ok("blob", with(given.apiKey("INFO", "committee", "board")));

    assertThat(blob)
        .containsSubsequence(
            "\"type\":\"board\"",
            "\"cid\":\"david\"",
            "\"type\":\"committee\"",
            "\"name\":\"armit\"",
            "\"cid\":\"bruno\"",
            "\"cid\":\"carol\"",
            "\"cid\":\"alice\"",
            "\"name\":\"digit\"",
            "\"cid\":\"alice\"");
  }

  @Test
  void theBlobHasTheMembersOfEveryYear() {
    given.membership(
        given.member("bruno"), given.group("digit1920", this.digit, 2019, 2020), this.chairman);

    assertThat(ok("blob"))
        .contains("\"cid\":\"alice\"")
        .contains("\"cid\":\"bruno\"")
        .endsWith("\"unofficialPostName\":null}]}]}]");
  }

  @Test
  void lockedAccountsAreHidden() {
    var bruno = given.lockedMember("bruno");
    given.membership(bruno, this.group, this.chairman);

    assertThat(ok("blob")).contains("alice").doesNotContain("bruno");
    var answer = this.program.getJson("/api/info/v1/users/" + bruno.id());
    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.body())
        .isEqualTo(
            "{\"status\":404,\"error\":\"Not Found\",\"message\":\"USER_NOT_FOUND_RESPONSE\"}");
  }

  @Test
  void aKeySeesOnlyTheTypesInItsSettings() {
    given.superGroupType("spare");
    var nothing = with(given.apiKey("INFO"));
    var spare = with(given.apiKey("INFO", "spare"));

    assertThat(ok("blob", nothing)).isEqualTo("[]");
    assertThat(ok("blob", spare)).isEqualTo("[{\"type\":\"spare\",\"superGroups\":[]}]");
    for (var program : new Browser[] {nothing, spare}) {
      assertThat(ok("users/" + this.alice.id(), program)).endsWith("\"groups\":[]}");
      assertThat(program.getJson("/api/client/v1/groups/for/" + this.alice.id()).body())
          .isEqualTo("[]");
    }
    assertThat(this.program.getJson("/api/client/v1/groups/for/" + this.alice.id()).body())
        .contains("digit2526");
  }

  @Test
  void aClientReadsOnlyPeopleWhoApprovedIt() {
    var client = given.officialClient("official");
    var key = with(given.keyOf(client));
    String path = "/api/info/v1/users/" + this.alice.id();
    assertThat(key.getJson(path).status()).isEqualTo(403);

    given.approval(this.alice, client);

    assertThat(key.getJson(path).status()).isEqualTo(200);
    assertThat(key.getJson(path).body()).contains("\"name\":\"digit2526\"");
  }

  @Test
  void aBlobOfManyTakesNoMoreQueriesThanOfOne() {
    ok("blob");

    withinQueries(3, () -> ok("blob"));
    for (char c = 'a'; c <= 'j'; c++) {
      var other = given.group("group" + c, given.superGroup("super" + c, "committee"));
      given.membership(given.member("cid" + c), other, this.chairman);
    }
    assertThat(withinQueries(3, () -> ok("blob"))).contains("cida").contains("cidj");
  }

  private static String person(Person person) {
    return """
    {
      "cid": "%s",
      "nick": "%s",
      "firstName": "Test",
      "lastName": "Person",
      "id": "%s",
      "acceptanceYear": 2020
    }
    """
        .formatted(person.cid(), person.cid(), person.id());
  }

  private String ok(String path) {
    return ok(path, this.program);
  }

  private static String ok(String path, Browser program) {
    var answer = program.getJson("/api/info/v1/" + path);
    assertThat(answer.status()).isEqualTo(200);
    return answer.body();
  }
}
