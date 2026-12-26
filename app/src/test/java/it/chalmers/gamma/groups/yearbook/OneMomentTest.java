package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Message;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewRequest;
import it.chalmers.gamma.rpc.v1.GetPersonRequest;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A page made of several queries shows the directory as it was at one moment. The tests stop Gamma
 * between two of them by locking the memberships.
 */
class OneMomentTest extends YearbookSetup {

  private Person alice;
  private Person bella;
  private UUID chairman;
  private UUID digit;
  private UUID digit24;
  private Browser browser;

  @BeforeEach
  void aliceIsInDigit() {
    this.alice = given.member("alice");
    this.bella = given.member("bella");
    this.chairman = given.post("Chairman");
    this.digit = superGroup("digIT", "committee");
    this.digit24 = group("digIT24", this.digit, 2024, null);
    given.membership(this.alice, this.digit24, this.chairman);
    this.browser = signIn(this.bella);
    this.browser.csrf();
  }

  @Test
  void thePageOfAPerson() throws Exception {
    var request = GetPersonRequest.newBuilder().setId(this.alice.id()).build();

    assertFromOneMoment(() -> this.browser.rpc(PeopleServiceRpc.class).getPerson(request));
  }

  @Test
  void theListOfPeople() throws Exception {
    assertFromOneMoment(() ->
        this.browser
            .rpc(PeopleServiceRpc.class)
            .listPeople(ListPeopleRequest.getDefaultInstance()));
  }

  @Test
  void theOverviewOfGroups() throws Exception {
    assertFromOneMoment(() ->
        this.browser
            .rpc(GroupsServiceRpc.class)
            .getGroupsOverview(GetGroupsOverviewRequest.getDefaultInstance()));
  }

  @Test
  void theYearbook() throws Exception {
    var request = GetSuperGroupRequest.newBuilder().setId(this.digit.toString()).build();

    assertFromOneMoment(() -> this.browser.rpc(SuperGroupsServiceRpc.class).getSuperGroup(request));
  }

  @Test
  void thePageOfAPost() throws Exception {
    var request = GetPostRequest.newBuilder().setId(this.chairman.toString()).build();

    assertFromOneMoment(() -> this.browser.rpc(PostServiceRpc.class).getPost(request));
  }

  @Test
  void theSearchIndex() throws Exception {
    assertFromOneMoment(() ->
        this.browser
            .rpc(SearchServiceRpc.class)
            .getSearchIndex(GetSearchIndexRequest.getDefaultInstance()));
  }

  /** A client may not see what someone does after they withdrew their approval. */
  @Test
  void aClientNeverSeesAMembershipFromAfterTheApprovalWasWithdrawn() throws Exception {
    var calendar = given.officialClient("calendar");
    given.approval(this.alice, calendar);
    var client = with(given.keyOf(calendar));
    var treasurer = given.post("Treasurer");
    String groups = "/api/client/v1/groups/for/" + this.alice.id();

    try (var lock = holdMemberships()) {
      var call = inBackground(() -> client.getJson(groups));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_user_approval WHERE user_id=?", this.alice.uuid());
      lock.db()
          .update(
              "INSERT INTO g_membership(user_id,group_id,post_id,created_at) VALUES(?,?,?,now())",
              this.alice.uuid(),
              this.digit24,
              treasurer);
      lock.commit();

      var answer = call.answer();

      assertThat(answer.status()).isEqualTo(200);
      assertThat(values(answer.body(), "enName")).containsExactly("Chairman");
    }
    assertThat(client.getJson(groups).status()).isEqualTo(404);
  }

  private void assertFromOneMoment(Callable<Message> page) throws Exception {
    var before = page.call();
    try (var lock = holdMemberships()) {
      var call = inBackground(page);
      lock.awaitWaiter();
      changeEverything(lock);
      lock.commit();

      assertThat(call.answer()).isEqualTo(before);
    }
    assertThat(page.call()).isNotEqualTo(before);
  }

  private HeldLock holdMemberships() {
    var lock = hold("SELECT 1");
    lock.db().execute("LOCK TABLE g_membership IN ACCESS EXCLUSIVE MODE");
    return lock;
  }

  private void changeEverything(HeldLock lock) {
    var db = lock.db();
    db.update("UPDATE g_user SET nick='changed'");
    db.update("UPDATE g_text SET en='changed',sv='ändrad'");
    db.update("UPDATE g_super_group SET pretty_name='changed'");
    db.update("UPDATE g_group SET pretty_name='changed'");
    db.update("UPDATE g_membership SET user_id=?", this.bella.uuid());
  }
}
