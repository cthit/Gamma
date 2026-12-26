package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given.ApiKey;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** {@code /api/account-scaffold/v1}, from which the accounts of other systems are created. */
class AccountScaffoldApiTest extends YearbookSetup {

  private static final String SUPER_GROUPS = "/api/account-scaffold/v1/supergroups";
  private static final String USERS = "/api/account-scaffold/v1/users";

  @Test
  void superGroupsHaveTheirGroupsWithEveryoneAndTheirEmail() {
    var chairman = given.post("Chairman");
    emailPrefix(chairman, "ordf");
    var digit = superGroup("digIT", "committee");
    var group = group("digIT24", digit, 2024, 2025);
    prettyName(group, "digIT");
    given.membership(member("alice", "Ali", "Alice", "Åberg"), group, chairman, "Boss");

    var answer = with(given.apiKey("ACCOUNT_SCAFFOLD", "committee")).getJson(SUPER_GROUPS);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("Content-Type")).isEqualTo("application/json");
    assertThat(answer.body())
        .isEqualTo(
            json(
                """
                [{"name":"digit","prettyName":"digIT","type":"committee",
                  "groups":[
                   {"name":"digit24","prettyName":"digIT 24/25",
                    "members":[
                     {"post":{"postId":"%s","svText":"Chairman (sv)","enText":"Chairman","emailPrefix":"ordf"},
                      "user":{"email":"alice@example.org","cid":"alice","firstName":"Alice","lastName":"Åberg","nick":"Ali"}}]}],
                  "useManagedAccount":false}]
                """,
                chairman));
  }

  @Test
  void superGroupsGroupsPostsAndPeopleAreInAFixedOrder() {
    var treasurer = given.post("Treasurer");
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET post_order=1-post_order");
    var styrit = superGroup("styrIT", "board");
    var styrit24 = group("styrIT24", styrit, 2024, null);
    group("styrIT23", styrit, 2023, null);
    group("armIT24", superGroup("armIT", "committee"));
    var bella = given.member("bella");
    given.membership(bella, styrit24, treasurer);
    given.membership(bella, styrit24, chairman);
    given.membership(given.member("alice"), styrit24, chairman);

    var body =
        with(given.apiKey("ACCOUNT_SCAFFOLD", "board", "committee")).getJson(SUPER_GROUPS).body();

    assertThat(values(body, "name"))
        .containsExactly("armit", "armit24", "styrit", "styrit23", "styrit24");
    assertThat(values(body, "cid")).containsExactly("alice", "bella", "bella");
    assertThat(values(body, "enText")).containsExactly("Chairman", "Chairman", "Treasurer");
  }

  @Test
  void onlyTheChosenTypesAreShownAndASuperGroupWithoutGroupsIsNot() {
    group("styrIT24", superGroup("styrIT", "board"));
    superGroup("armIT", "committee");
    group("digIT24", superGroup("digIT", "committee"));

    var body = with(given.apiKey("ACCOUNT_SCAFFOLD", "committee")).getJson(SUPER_GROUPS).body();

    assertThat(values(body, "name")).containsExactly("digit", "digit24");
    assertThat(body).contains("\"members\":[]");
  }

  @Test
  void aKeyWithoutTypesSeesNothing() {
    var group = group("digIT24", superGroup("digIT", "committee"));
    var alice = given.member("alice");
    given.membership(alice, group, given.post("Chairman"));
    gdprTrained(alice);
    var sync = with(given.apiKey("ACCOUNT_SCAFFOLD"));

    assertThat(sync.getJson(SUPER_GROUPS).body()).isEqualTo("[]");
    assertThat(sync.getJson(USERS).body()).isEqualTo("[]");
  }

  @Test
  void theTypesOfAnotherKeyAreNotShown() {
    var group = group("digIT24", superGroup("digIT", "committee"));
    var alice = given.member("alice");
    given.membership(alice, group, given.post("Chairman"));
    gdprTrained(alice);
    managed(given.apiKey("ACCOUNT_SCAFFOLD", "committee"), "committee");
    var sync = with(given.apiKey("ACCOUNT_SCAFFOLD", "board"));

    assertThat(sync.getJson(SUPER_GROUPS).body()).isEqualTo("[]");
    assertThat(sync.getJson(USERS).body()).isEqualTo("[]");
  }

  @Test
  void whereAccountsAreManagedOnlyThoseWithGdprTrainingAreIncludedLockedOrNot() {
    var chairman = given.post("Chairman");
    var member = given.post("Member");
    var group = group("digIT24", superGroup("digIT", "committee"));
    var bruno = given.lockedMember("bruno");
    var alice = given.member("alice");
    given.membership(alice, group, chairman);
    given.membership(bruno, group, member);
    given.membership(bruno, group, chairman);
    given.membership(given.member("untrained"), group, chairman);
    gdprTrained(alice);
    gdprTrained(bruno);
    var sync = with(managed(given.apiKey("ACCOUNT_SCAFFOLD", "committee"), "committee"));

    var superGroups = sync.getJson(SUPER_GROUPS).body();
    var users = sync.getJson(USERS);

    assertThat(superGroups).endsWith("\"useManagedAccount\":true}]");
    assertThat(values(superGroups, "cid")).containsExactly("alice", "bruno", "bruno");
    assertThat(values(superGroups, "enText")).containsExactly("Chairman", "Chairman", "Member");
    assertThat(users.status()).isEqualTo(200);
    assertThat(users.body())
        .isEqualTo(
            json(
                """
                [{"email":"alice@example.org","cid":"alice","firstName":"Test","lastName":"Person","nick":"alice"},
                 {"email":"bruno@example.org","cid":"bruno","firstName":"Test","lastName":"Person","nick":"bruno"}]
                """));
  }

  @Test
  void aManagedGroupIsShownEvenWhenNobodyThereHasTheTraining() {
    var group = group("digIT24", superGroup("digIT", "committee"));
    given.membership(given.member("alice"), group, given.post("Chairman"));
    var sync = with(managed(given.apiKey("ACCOUNT_SCAFFOLD", "committee"), "committee"));

    assertThat(sync.getJson(SUPER_GROUPS).body())
        .contains("\"groups\":[{\"name\":\"digit24\",\"prettyName\":\"digIT24\",\"members\":[]}]");
    assertThat(sync.getJson(USERS).body()).isEqualTo("[]");
  }

  @Test
  void whereAccountsAreNotManagedEveryoneIsIncludedButNobodyIsAManagedUser() {
    var chairman = given.post("Chairman");
    var group = group("digIT24", superGroup("digIT", "committee"));
    var alice = given.member("alice");
    given.membership(alice, group, chairman);
    given.membership(given.lockedMember("bruno"), group, chairman);
    gdprTrained(alice);
    var sync = with(given.apiKey("ACCOUNT_SCAFFOLD", "committee"));

    assertThat(values(sync.getJson(SUPER_GROUPS).body(), "cid")).containsExactly("alice", "bruno");
    assertThat(sync.getJson(USERS).body()).isEqualTo("[]");
  }

  @Test
  void managedUsersComeOnlyFromTheManagedTypes() {
    var chairman = given.post("Chairman");
    var alice = given.member("alice");
    var bella = given.member("bella");
    gdprTrained(alice);
    gdprTrained(bella);
    var styrit = superGroup("styrIT", "board");
    given.membership(alice, group("styrIT23", styrit, 2023, null), chairman);
    given.membership(alice, group("styrIT24", styrit, 2024, null), chairman);
    given.membership(bella, group("digIT24", superGroup("digIT", "committee")), chairman);
    var sync = with(managed(given.apiKey("ACCOUNT_SCAFFOLD", "board", "committee"), "board"));

    assertThat(values(sync.getJson(USERS).body(), "cid")).containsExactly("alice");
    assertThat(values(sync.getJson(SUPER_GROUPS).body(), "useManagedAccount"))
        .containsExactly("false", "true");
  }

  @Test
  void onlyAnAccountScaffoldKeyMayRead() {
    var forbidden = "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"FORBIDDEN\"}";

    for (var key :
        new ApiKey[] {
          given.apiKey("INFO", "committee"),
          given.apiKey("ALLOW_LIST"),
          given.keyOf(given.officialClient("calendar"))
        }) {
      for (String path : new String[] {SUPER_GROUPS, USERS}) {
        assertThat(with(key).getJson(path).status()).isEqualTo(403);
        assertThat(with(key).getJson(path).body()).isEqualTo(forbidden);
      }
    }
  }

  @Test
  void withoutAKeyThatExistsTheAnswerIsEmptyAndUnauthorized() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD", "committee");
    var sync = with(key);
    assertThat(sync.getJson(USERS).status()).isEqualTo(200);
    db.update("DELETE FROM g_api_key WHERE api_key_id=?", key.uuid());

    for (String path : new String[] {SUPER_GROUPS, USERS}) {
      for (var browser :
          new Browser[] {browser(), sync, with(new ApiKey(UUID.randomUUID(), "token"))}) {
        assertThat(browser.getJson(path).status()).isEqualTo(401);
        assertThat(browser.getJson(path).body()).isEmpty();
      }
    }
  }

  @Test
  void aLargerDirectoryNeedsNoMoreQueries() {
    var chairman = given.post("Chairman");
    var sync = with(managed(given.apiKey("ACCOUNT_SCAFFOLD", "committee"), "committee"));
    for (int i = 0; i < 12; i++) {
      var person = given.member("person" + (char) ('a' + i));
      gdprTrained(person);
      given.membership(
          person, group("group" + i + "-24", superGroup("group" + i, "committee")), chairman);
    }

    var superGroups = withinQueries(2, () -> sync.getJson(SUPER_GROUPS));
    var users = withinQueries(2, () -> sync.getJson(USERS));

    assertThat(values(superGroups.body(), "cid")).hasSize(12);
    assertThat(values(users.body(), "cid")).hasSize(12);
  }

  private ApiKey managed(ApiKey key, String type) {
    db.update(
        """
        INSERT INTO g_api_key_account_scaffold_requires_managed(settings_id,super_group_type_name,created_at)
        SELECT settings_id,?,now() FROM g_api_key_settings WHERE api_key_id=?
        """,
        type,
        key.uuid());
    return key;
  }
}
