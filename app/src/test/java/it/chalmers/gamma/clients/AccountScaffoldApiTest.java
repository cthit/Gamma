package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.json;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@code /api/account-scaffold/v1}, which makes Google accounts. The bodies are contracts. */
class AccountScaffoldApiTest extends GammaTest {

  private Person alice;
  private UUID digit;
  private UUID group;
  private UUID chairman;
  private ApiKey key;
  private Browser program;

  @BeforeEach
  void aliceIsChairmanOfDigit() {
    this.alice = given.member("alice");
    this.digit = given.superGroup("digit", "committee");
    this.group = given.group("digit25", this.digit, 2025, null);
    this.chairman = given.post("Chairman");
    db.update("UPDATE g_post SET email_prefix='chair'");
    given.membership(this.alice, this.group, this.chairman);
    this.key = given.apiKey("ACCOUNT_SCAFFOLD", "committee");
    this.program = with(this.key);
  }

  @Test
  void theGroupsOfThePermittedTypesWithEveryoneInThem() {
    given.group("board25", given.superGroup("board", "board"));

    assertThat(ok("supergroups")).isEqualTo(digitJson(false, member(this.alice)));
  }

  @Test
  void ofATypeWithManagedAccountsOnlyThoseWithGdprTrainingAreNamed() {
    requireManaged();
    assertThat(ok("supergroups")).isEqualTo(digitJson(true, ""));
    assertThat(ok("users")).isEqualTo("[]");

    gdprTrained(this.alice);

    assertThat(ok("supergroups")).isEqualTo(digitJson(true, member(this.alice)));
    assertThat(ok("users")).isEqualTo("[" + json(person(this.alice)) + "]");
  }

  @Test
  void lockedAccountsKeepTheirManagedAccount() {
    var bruno = given.lockedMember("bruno");
    given.membership(bruno, this.group, this.chairman);
    gdprTrained(bruno);
    requireManaged();

    assertThat(ok("supergroups")).isEqualTo(digitJson(true, member(bruno)));
    assertThat(ok("users")).isEqualTo("[" + json(person(bruno)) + "]");
  }

  @Test
  void aPersonIsNamedOnceHoweverManyPostsTheyHave() {
    var treasurer = given.post("Treasurer");
    given.membership(this.alice, this.group, treasurer);
    given.membership(this.alice, given.group("digit24", this.digit), this.chairman);
    gdprTrained(this.alice);
    requireManaged();

    assertThat(ok("users")).isEqualTo("[" + json(person(this.alice)) + "]");
  }

  @Test
  void aTypeWithoutManagedAccountsNeedsNone() {
    gdprTrained(this.alice);

    assertThat(ok("users")).isEqualTo("[]");
  }

  @Test
  void everythingIsSortedByNamePostAndCid() {
    var treasurer = given.post("Treasurer");
    given.membership(given.member("carol"), this.group, this.chairman);
    given.membership(given.member("bruno"), this.group, treasurer);
    given.group("digit24", this.digit);
    given.group("armit25", given.superGroup("armit", "committee"));

    assertThat(ok("supergroups"))
        .containsSubsequence(
            "\"name\":\"armit\"",
            "\"name\":\"armit25\"",
            "\"members\":[]",
            "\"name\":\"digit\"",
            "\"name\":\"digit24\"",
            "\"members\":[]",
            "\"name\":\"digit25\"",
            "\"cid\":\"alice\"",
            "\"cid\":\"carol\"",
            "\"cid\":\"bruno\"");
  }

  @Test
  void aSuperGroupWithoutGroupsIsLeftOut() {
    given.superGroup("empty", "committee");

    assertThat(ok("supergroups")).doesNotContain("empty");
  }

  @Test
  void aKeyWithoutTypesSeesNobody() {
    this.program = with(given.apiKey("ACCOUNT_SCAFFOLD"));

    assertThat(ok("supergroups")).isEqualTo("[]");
    assertThat(ok("users")).isEqualTo("[]");
  }

  @Test
  void theSettingsOfAnotherKeyAreNotUsed() {
    gdprTrained(this.alice);
    requireManaged();
    given.superGroupType("board");
    this.program = with(given.apiKey("ACCOUNT_SCAFFOLD", "board"));

    assertThat(ok("supergroups")).isEqualTo("[]");
    assertThat(ok("users")).isEqualTo("[]");
  }

  @Test
  void manyMembersTakeNoMoreQueriesThanOne() {
    requireManaged();
    ok("users");

    withinQueries(5, () -> ok("supergroups") + ok("users"));
    for (char c = 'a'; c <= 'j'; c++) {
      var person = given.member("cid" + c);
      gdprTrained(person);
      given.membership(
          person,
          given.group("group" + c, given.superGroup("super" + c, "committee")),
          this.chairman);
    }
    assertThat(withinQueries(5, () -> ok("supergroups") + ok("users")))
        .contains("superj")
        .contains("cidj");
  }

  private void requireManaged() {
    db.update(
        """
        INSERT INTO g_api_key_account_scaffold_requires_managed(settings_id,super_group_type_name,created_at)
        SELECT settings_id,'committee',now() FROM g_api_key_settings WHERE api_key_id=?
        """,
        this.key.uuid());
  }

  private void gdprTrained(Person person) {
    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", person.uuid());
  }

  private static String digitJson(boolean managed, String members) {
    return json(
        """
        [{
          "name": "digit",
          "prettyName": "digit",
          "type": "committee",
          "groups": [{"name": "digit25", "prettyName": "digit25 25", "members": [%s]}],
          "useManagedAccount": %s
        }]
        """
            .formatted(members, managed));
  }

  private String member(Person person) {
    return """
    {
      "post": {
        "postId": "%s",
        "svText": "Chairman (sv)",
        "enText": "Chairman",
        "emailPrefix": "chair"
      },
      "user": %s
    }
    """
        .formatted(this.chairman, person(person));
  }

  private static String person(Person person) {
    return """
    {
      "email": "%s",
      "cid": "%s",
      "firstName": "Test",
      "lastName": "Person",
      "nick": "%s"
    }
    """
        .formatted(person.email(), person.cid(), person.cid());
  }

  private String ok(String path) {
    var answer = this.program.getJson("/api/account-scaffold/v1/" + path);
    assertThat(answer.status()).isEqualTo(200);
    return answer.body();
  }
}
