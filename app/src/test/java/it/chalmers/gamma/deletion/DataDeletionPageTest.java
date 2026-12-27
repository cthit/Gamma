package it.chalmers.gamma.deletion;

import static it.chalmers.gamma.deletion.Requests.daysAgo;
import static it.chalmers.gamma.deletion.Requests.today;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AddDataDeletionRecipientRequest;
import it.chalmers.gamma.rpc.v1.ClearDataDeletionRequestRequest;
import it.chalmers.gamma.rpc.v1.ClearedDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.DataDeletionReason;
import it.chalmers.gamma.rpc.v1.DataDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetDataDeletionResponse;
import it.chalmers.gamma.rpc.v1.OpenDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.RemoveDataDeletionRecipientRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DataDeletionPageTest extends GammaTest {

  private Requests requests;
  private Person root;
  private Browser browser;
  private DataDeletionServiceRpc page;

  @BeforeEach
  void anAdmin() {
    requests = new Requests(db);
    root = given.admin("root");
    browser = signIn(root);
    page = browser.rpc(DataDeletionServiceRpc.class);
  }

  @Test
  void openRequestsAreShownOldestFirst() {
    var newer = requests.open(daysAgo(1), "bruno", "Newer");
    var older = requests.open(daysAgo(2), "Ali.1", "Older");

    var open = shown().getOpenRequestsList();

    assertThat(open)
        .extracting(OpenDataDeletionRequest::getId)
        .containsExactly(older.toString(), newer.toString());
    var first = open.getFirst();
    assertThat(first.getCid()).as("even a cid from before today's rules").isEqualTo("Ali.1");
    assertThat(first.getClientName()).isEqualTo("Older");
    assertThat(first.getReason())
        .isEqualTo(DataDeletionReason.DATA_DELETION_REASON_APPROVAL_RETRACTED);
    assertThat(first.getUserId()).isNotEmpty();
    assertThat(first.getClientUid()).isNotEmpty();
    assertThat(first.getReApprovedOn()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "2026-03-10T12:00:00Z, 2026-03-10, 2026-04-10",
    "2026-01-15T23:30:00Z, 2026-01-16, 2026-02-16",
    "2026-07-15T22:30:00Z, 2026-07-16, 2026-08-16",
    "2026-01-31T12:00:00Z, 2026-01-31, 2026-02-28"
  })
  void theDeadlineIsAMonthAfterTheDayInStockholm(
      Instant created, String createdOn, String deadline) {
    requests.open(created, "alice", "App");

    var open = shown().getOpenRequests(0);

    assertThat(open.getCreatedOn()).isEqualTo(createdOn);
    assertThat(open.getDeadline()).isEqualTo(deadline);
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 0, 1})
  void aRequestIsOverdueFromTheDayAfterItsDeadline(int later) {
    var created = today().minusMonths(1).plusDays(later);
    long left = ChronoUnit.DAYS.between(today(), created.plusMonths(1));
    requests.open(created);

    var open = shown().getOpenRequests(0);

    assertThat(open.getDaysLeft()).isEqualTo((int) left);
    assertThat(open.getOverdue()).isEqualTo(left < 0);
  }

  @Test
  void clearingForgetsWhoItWasAboutAndRemembersWhoDidIt() {
    var id = requests.open(daysAgo(3), "alice", "App");
    var before = shown().getOpenRequests(0);

    clear(id.toString());

    assertThat(shown().getOpenRequestsList()).isEmpty();
    assertThat(shown().getClearedRequestsList())
        .containsExactly(
            ClearedDataDeletionRequest.newBuilder()
                .setId(id.toString())
                .setUserId(before.getUserId())
                .setClientUid(before.getClientUid())
                .setReason(before.getReason())
                .setCreatedOn(before.getCreatedOn())
                .setClearedOn(today().toString())
                .setClearedByName("Test 'root' Person")
                .build());
    assertThat(stored(id)).containsEntry("cid", null).containsEntry("client_name", null);
  }

  @Test
  void clearingAgainChangesNothing() {
    var id = requests.open(daysAgo(3));
    clear(id.toString());
    var first = stored(id);

    signIn(given.admin("other"))
        .rpc(DataDeletionServiceRpc.class)
        .clearDataDeletionRequest(
            ClearDataDeletionRequestRequest.newBuilder().setId(id.toString()).build());

    assertThat(stored(id)).isEqualTo(first);
  }

  @Test
  void whoClearsFirstIsTheOneRemembered() {
    var id = requests.open(daysAgo(3));
    var other = given.admin("other");

    hold("SELECT 1 FROM g_data_deletion_request WHERE data_deletion_request_id=? FOR UPDATE", id)
        .during(
            () -> clear(id.toString()),
            change ->
                change.update(
                    "UPDATE g_data_deletion_request SET cid=NULL,client_name=NULL,cleared_by=?,cleared_at=now()",
                    other.uuid()));

    assertThat(shown().getClearedRequests(0).getClearedByName()).isEqualTo("Test 'other' Person");
  }

  @Test
  void clearingARequestThatIsGoneIsNoError() {
    var id = requests.open(daysAgo(3));

    clear(UUID.randomUUID().toString());

    assertThat(shown().getOpenRequests(0).getId()).isEqualTo(id.toString());
    assertThat(shown().getClearedRequestsList()).isEmpty();
  }

  @Test
  void anIdThatIsNoneIsNotFound() {
    var refused = refused(() -> clear("nonsense"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The request was not found.");
  }

  @Test
  void clearedRequestsAreShownNewestFirstWithWhoClearedThem() {
    var locked = given.lockedMember("locked");
    var gone = given.member("gone");
    var oldest = requests.cleared(30, gone.uuid());
    var newest = requests.cleared(1, root.uuid());
    var middle = requests.cleared(2, locked.uuid());

    db.update("DELETE FROM g_user WHERE user_id=?", gone.uuid());
    var cleared = shown().getClearedRequestsList();

    assertThat(cleared)
        .extracting(ClearedDataDeletionRequest::getId)
        .containsExactly(newest.toString(), middle.toString(), oldest.toString());
    assertThat(cleared)
        .extracting(ClearedDataDeletionRequest::getClearedByName)
        .containsExactly("Test 'root' Person", "Test 'locked' Person", "");
    assertThat(cleared.getLast().hasClearedByName()).isFalse();
  }

  @Test
  void aYearOfClearedRequestsNeedsNoMoreQueriesThanOne() {
    var other = given.admin("other");
    requests.cleared(1, other.uuid());
    browser.csrf();
    int enoughForOne = 5;
    assertThat(withinQueries(enoughForOne, this::shown).getClearedRequestsCount()).isOne();

    for (int day = 2; day <= 365; day++) {
      requests.cleared(day, day % 2 == 0 ? root.uuid() : other.uuid());
    }

    assertThat(withinQueries(enoughForOne, this::shown).getClearedRequestsCount()).isEqualTo(365);
  }

  @Test
  void aRecipientIsKeptInLowerCaseAndOnlyOnce() {
    add("  Privacy@Example.org ");
    add("admin@example.org");

    var again = refused(() -> add("PRIVACY@example.org"));

    assertThat(again.fields()).containsExactly(Map.entry("email", "Already gets the email"));
    assertThat(shown().getRecipientsList())
        .containsExactly("admin@example.org", "privacy@example.org");
  }

  @Test
  void onlyAnAddressCanBeARecipient() {
    assertNotAnEmail(refused(() -> add("nobody")));
    assertNotAnEmail(refused(() -> add("")));
    assertNotAnEmail(refused(() -> add("a".repeat(100) + "@example.org")));

    assertThat(shown().getRecipientsList()).isEmpty();
  }

  private static void assertNotAnEmail(Refused refused) {
    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(Map.entry("email", "Not a valid email"));
  }

  @Test
  void aRemovedRecipientGetsNoMoreMail() {
    add("privacy@example.org");
    add("admin@example.org");
    requests.open(daysAgo(1));

    remove("Privacy@example.org");

    assertThat(shown().getRecipientsList()).containsExactly("admin@example.org");
    jobs.sendDataDeletionDigest();
    assertThat(mailTo("privacy@example.org")).isEmpty();
    assertThat(mailTo("admin@example.org")).hasSize(1);
  }

  @Test
  void removingWhoIsNoRecipientIsNoError() {
    add("admin@example.org");

    remove("someone@example.org");
    remove("nonsense");

    assertThat(shown().getRecipientsList()).containsExactly("admin@example.org");
  }

  @Test
  void everyAdminIsWarnedWhileNobodyGetsTheMail() {
    var warning = browser.session().getDataDeletionActionRequired();

    assertThat(warning.getNoRecipients()).isTrue();
    assertThat(warning.getOpen()).isZero();
    assertThat(warning.getOverdue()).isZero();
    add("admin@example.org");
    assertThat(browser.session().hasDataDeletionActionRequired()).isFalse();
  }

  @Test
  void everyAdminIsWarnedAboutAnOverdueRequest() {
    add("admin@example.org");
    requests.open(daysAgo(5));
    assertThat(browser.session().hasDataDeletionActionRequired()).isFalse();
    var overdue = requests.open(daysAgo(45));

    var warning = browser.session().getDataDeletionActionRequired();

    assertThat(warning.getNoRecipients()).isFalse();
    assertThat(warning.getOpen()).isEqualTo(2);
    assertThat(warning.getOverdue()).isOne();
    clear(overdue.toString());
    assertThat(browser.session().hasDataDeletionActionRequired()).isFalse();
  }

  @Test
  void theSessionWarningCountsTheSameOpenAndOverdueRequestsAsThePage() {
    add("privacy@example.org");
    requests.cleared(1, root.uuid());
    for (int days = 27; days <= 32; days++) {
      var midnight = daysAgo(days).atStartOfDay(Requests.STOCKHOLM).toInstant();
      requests.open(midnight, "alice", "First");
      requests.open(midnight.minusSeconds(1), "bruno", "Second");
    }
    var open = shown().getOpenRequestsList();

    var warning = withinQueries(3, browser::session).getDataDeletionActionRequired();

    assertThat(warning.getNoRecipients()).isFalse();
    assertThat(warning.getOpen()).isEqualTo(open.size());
    assertThat(warning.getOverdue())
        .isEqualTo((int) open.stream().filter(OpenDataDeletionRequest::getOverdue).count());
  }

  @Test
  void aMemberIsToldNothingAboutIt() {
    requests.open(daysAgo(45));

    var session = signIn(given.member("alice")).session();

    assertThat(session.hasUser()).isTrue();
    assertThat(session.hasDataDeletionActionRequired()).isFalse();
  }

  @Test
  void clearedRequestsAreForgottenAYearAfterTheyWereCleared() {
    var open = requests.open(daysAgo(420));
    requests.cleared(366, root.uuid());
    var recent = requests.cleared(364, root.uuid());

    jobs.removeOldDataDeletionRequests();
    jobs.removeOldDataDeletionRequests();

    assertThat(shown().getOpenRequestsList())
        .extracting(OpenDataDeletionRequest::getId)
        .containsExactly(open.toString());
    assertThat(shown().getClearedRequestsList())
        .extracting(ClearedDataDeletionRequest::getId)
        .containsExactly(recent.toString());
  }

  private GetDataDeletionResponse shown() {
    return page.getDataDeletion(GetDataDeletionRequest.getDefaultInstance());
  }

  private void clear(String id) {
    page.clearDataDeletionRequest(ClearDataDeletionRequestRequest.newBuilder().setId(id).build());
  }

  private void add(String email) {
    page.addDataDeletionRecipient(
        AddDataDeletionRecipientRequest.newBuilder().setEmail(email).build());
  }

  private void remove(String email) {
    page.removeDataDeletionRecipient(
        RemoveDataDeletionRecipientRequest.newBuilder().setEmail(email).build());
  }

  private Map<String, Object> stored(UUID id) {
    return db.queryForMap(
        "SELECT * FROM g_data_deletion_request WHERE data_deletion_request_id=?", id);
  }
}
