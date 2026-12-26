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

/** People and groups in {@code /api/client/v1}. The bodies are contracts, also their order. */
class ClientApiTest extends GammaTest {

  private Person alice;
  private Given.Client client;
  private Browser program;

  @BeforeEach
  void aliceApprovedTheClient() {
    this.alice = given.member("alice");
    db.update(
        """
        UPDATE g_user SET nick='Ally',first_name='Alice',last_name='Andersson',acceptance_year=2021
        WHERE cid='alice'
        """);
    this.client = given.clientOf(given.member("owner"), "app");
    given.approval(this.alice, this.client);
    this.program = with(given.keyOf(this.client));
  }

  @Test
  void aPerson() {
    assertThat(ok("users/" + this.alice.id())).isEqualTo(aliceJson());
  }

  @Test
  void thePeopleAreThoseWhoApprovedThisClient() {
    given.member("stranger");
    given.approval(given.member("other"), given.officialClient("other"));
    given.approval(given.lockedMember("locked"), this.client);

    assertThat(ok("users")).isEqualTo("[" + aliceJson() + "]");
  }

  private String aliceJson() {
    return json(
        """
        {
          "cid": "alice",
          "nick": "Ally",
          "firstName": "Alice",
          "lastName": "Andersson",
          "id": "%s",
          "acceptanceYear": 2021
        }
        """
            .formatted(this.alice.id()));
  }

  @Test
  void theSuperGroups() {
    var digit = given.superGroup("digit", "committee");
    db.update("UPDATE g_super_group SET pretty_name='digIT'");

    assertThat(ok("superGroups")).isEqualTo("[" + digitJson(digit) + "]");
  }

  @Test
  void theGroupsAreNamedWithTheirYears() {
    var digit = given.superGroup("digit", "committee");
    db.update("UPDATE g_super_group SET pretty_name='digIT'");
    var spanning = given.group("digit2526", digit, 2025, 2026);
    assertThat(ok("groups")).isEqualTo(groupsJson(spanning, "digit2526", "digit2526 25/26", digit));

    db.update("UPDATE g_group SET pretty_name='digIT',year_end=NULL");
    assertThat(ok("groups")).isEqualTo(groupsJson(spanning, "digit2526", "digIT 25", digit));

    db.update("UPDATE g_group SET year_start=NULL");
    assertThat(ok("groups")).isEqualTo(groupsJson(spanning, "digit2526", "digIT", digit));
  }

  private static String groupsJson(UUID id, String name, String prettyName, UUID superGroup) {
    return json(
        """
        [{"id": "%s", "name": "%s", "prettyName": "%s", "superGroup": %s}]
        """
            .formatted(id, name, prettyName, digitJson(superGroup)));
  }

  @Test
  void everyGroupIsListedOnceHoweverManyMembersItHas() {
    var digit = given.superGroup("digit", "committee");
    var group = given.group("digit24", digit);
    var empty = given.group("digit23", digit);
    for (String cid : List.of("bruno", "carol", "david")) {
      given.membership(given.member(cid), group, given.post("Post of " + cid));
    }

    assertThat(values(ok("groups"), "id"))
        .containsExactlyInAnyOrder(
            group.toString(), digit.toString(), empty.toString(), digit.toString());
  }

  @Test
  void theGroupsOfAPersonWithTheirPosts() {
    var digit = given.superGroup("digit", "committee");
    db.update("UPDATE g_super_group SET pretty_name='digIT'");
    var group = given.group("digit25", digit, 2025, null);
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET version=3,email_prefix='chair'");
    given.membership(this.alice, group, chairman, "Boss");
    given.membership(given.member("bruno"), group, chairman);

    assertThat(ok("groups/for/" + this.alice.id()))
        .isEqualTo(
            json(
                """
                [{
                  "id": "%s",
                  "name": "digit25",
                  "prettyName": "digit25 25",
                  "superGroup": %s,
                  "post": {
                    "id": "%s",
                    "version": 3,
                    "svName": "Chairman (sv)",
                    "enName": "Chairman"
                  }
                }]
                """
                    .formatted(group, digitJson(digit), chairman)));
  }

  @Test
  void twoPostsInOneGroupAreTwoEntries() {
    var group = given.group("digit25", given.superGroup("digit", "committee"));
    given.membership(this.alice, group, given.post("Chairman"));
    given.membership(this.alice, group, given.post("Treasurer"));

    assertThat(ok("groups/for/" + this.alice.id()))
        .contains("\"enName\":\"Chairman\"")
        .contains("\"enName\":\"Treasurer\"")
        .containsPattern("digit25.*digit25");
  }

  @Test
  void someoneInNoGroupHasNone() {
    assertThat(ok("groups/for/" + this.alice.id())).isEqualTo("[]");
  }

  @Test
  void whoDidNotApproveLooksLikeSomeoneWhoDoesNotExist() {
    var withdrawn = given.member("withdrawn");
    given.approval(withdrawn, this.client);
    assertThat(ok("users/" + withdrawn.id())).contains("withdrawn");
    db.update("DELETE FROM g_user_approval WHERE user_id=?", withdrawn.uuid());
    var locked = given.lockedMember("locked");
    given.approval(locked, this.client);
    var elsewhere = given.member("elsewhere");
    given.approval(elsewhere, given.officialClient("other"));

    for (String id :
        List.of(withdrawn.id(), locked.id(), elsewhere.id(), UUID.randomUUID().toString())) {
      for (String path : List.of("users/", "groups/for/")) {
        var answer = call(path + id);
        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.body())
            .isEqualTo(
                "{\"status\":404,\"error\":\"Not Found\",\"message\":\"User Not Found Or Unauthorized\"}");
      }
    }
  }

  @Test
  void aKeyOfTheTypeInfoSeesPeopleWithoutApprovalButOnlyGroupsOfItsTypes() {
    var bruno = given.member("bruno");
    var chairman = given.post("Chairman");
    given.membership(
        bruno, given.group("digit24", given.superGroup("digit", "committee")), chairman);
    given.membership(bruno, given.group("styrit24", given.superGroup("styrit", "board")), chairman);

    this.program = with(given.apiKey("INFO", "board"));
    assertThat(values(ok("users/" + bruno.id()), "cid")).containsExactly("bruno");
    assertThat(values(ok("groups/for/" + bruno.id()), "type")).containsExactly("board");
    assertThat(call("users/" + given.lockedMember("carol").id()).status()).isEqualTo(404);

    this.program = with(given.apiKey("INFO"));
    assertThat(ok("groups/for/" + bruno.id())).isEqualTo("[]");
  }

  @Test
  void aMembershipFromAfterTheApprovalWasWithdrawnIsNeverSeen() {
    var group = given.group("digit25", given.superGroup("digit", "committee"));
    given.membership(this.alice, group, given.post("Chairman"));
    var treasurer = given.post("Treasurer");

    var answer =
        holdTable("g_membership")
            .during(
                () -> ok("groups/for/" + this.alice.id()),
                other -> {
                  other.update("DELETE FROM g_user_approval");
                  new Given(other).membership(this.alice, group, treasurer);
                });

    assertThat(answer).contains("Chairman").doesNotContain("Treasurer");
    assertThat(call("groups/for/" + this.alice.id()).status()).isEqualTo(404);
  }

  @Test
  void manyGroupsTakeNoMoreQueriesThanOne() {
    var digit = given.superGroup("digit", "committee");
    var chairman = given.post("Chairman");
    given.membership(this.alice, given.group("digit0", digit), chairman);
    everyList();

    withinQueries(20, this::everyList);
    for (int i = 1; i <= 20; i++) {
      var group = given.group("digit" + i, given.superGroup("super" + i, "committee"));
      given.membership(this.alice, group, chairman);
      given.approval(given.member("cidx" + (char) ('a' + i)), this.client);
    }
    String all = withinQueries(20, this::everyList);

    assertThat(all).contains("digit20").contains("super20").contains("cidxu");
  }

  private String everyList() {
    return ok("groups") + ok("superGroups") + ok("users") + ok("groups/for/" + this.alice.id());
  }

  private static String digitJson(UUID id) {
    return json(
        """
        {
          "id": "%s",
          "name": "digit",
          "prettyName": "digIT",
          "type": "committee",
          "svDescription": "Beskrivning av digit",
          "enDescription": "Description of digit"
        }
        """
            .formatted(id));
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
