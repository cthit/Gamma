package it.chalmers.gamma.deletion;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClient;
import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.ClientOwnerContact;
import it.chalmers.gamma.rpc.v1.DismissContactReminderRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsResponse;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionRequest;
import it.chalmers.gamma.rpc.v1.GetAccountDeletionResponse;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Before deleting their account a user sees who has data about them, and how to reach them. */
class WhoToAskTest extends GammaTest {

  private Person alice;

  @BeforeEach
  void aMember() {
    alice = given.member("alice");
  }

  @Test
  void officialClientsAreNamedInAlphabeticalOrder() {
    given.approval(alice, given.officialClient("banana"));
    given.approval(alice, given.officialClient("Cherry"));
    given.approval(alice, given.officialClient("Apple"));
    given.officialClient("Not approved");

    assertThat(page(alice).getOfficialClientsList()).containsExactly("Apple", "banana", "Cherry");
  }

  @Test
  void aClientThatWasAskedButHasNotDeletedTheDataYetIsNamedToo() {
    given.approval(alice, given.officialClient("Current"));
    openRequest(alice, "Former");
    openRequest(alice, "Current");
    openRequest(given.member("bruno"), "Of someone else");

    assertThat(page(alice).getOfficialClientsList()).containsExactly("Current", "Former");
    assertThat(page(alice).getHasClearedDeletionRecords()).isFalse();
  }

  @Test
  void theUserIsToldThatClearedRecordsAboutThemAreKept() {
    openRequest(alice, "Former");
    db.update("UPDATE g_data_deletion_request SET cid=NULL,client_name=NULL,cleared_at=now()");

    assertThat(page(alice).getOfficialClientsList()).isEmpty();
    assertThat(page(alice).getHasClearedDeletionRecords()).isTrue();
    assertThat(page(given.member("bruno")).getHasClearedDeletionRecords()).isFalse();
  }

  @Test
  void ownersArePeopleToWriteToWithAllTheirClients() {
    var zoe = named(given.member("zoe" + "zoe"), "Zoe", "Zz", "Öberg");
    var bruno = named(given.member("bruno"), "bruno", "Bee", "Berg");
    given.approval(alice, given.clientOf(zoe, "Zoo"));
    given.approval(alice, given.clientOf(zoe, "alpha & beta"));
    given.approval(alice, given.clientOf(bruno, "Tool"));
    given.approval(bruno, given.clientOf(zoe, "Only for bruno"));

    var owners = page(alice).getClientOwnersList();

    assertThat(owners)
        .extracting(ClientOwnerContact::getName)
        .containsExactly("bruno 'Bee' Berg", "Zoe 'Zz' Öberg");
    var contact = owners.getLast();
    assertThat(contact.getEmail()).isEqualTo("zoezoe@example.org");
    assertThat(contact.getClientsList()).containsExactly("alpha & beta", "Zoo");
    assertThat(contact.getMailto())
        .isEqualTo(
            ("mailto:zoezoe@example.org?subject=Delete%20my%20data%20from%20alpha%20%26%20beta%2C%20Zoo"
                    + "&body=Hi%20Zoe%2C%0D%0A%0D%0A"
                    + "Please%20delete%20all%20personal%20data%20you%20have%20about%20me%20in%20alpha%20%26%20beta%2C%20Zoo.%0D%0A%0D%0A"
                    + "My%20Gamma%20user%20id%20is%20ID%20and%20my%20cid%20is%20alice.%0D%0A%0D%0A"
                    + "Thanks%2C%0D%0ATest%0D%0A")
                .replace("ID", alice.id()));
  }

  @Test
  void aLockedOwnerIsOnlyAnAddress() {
    var owner = given.lockedMember("bruno");
    given.approval(alice, given.clientOf(owner, "Tool"));

    var contact = page(alice).getClientOwners(0);

    assertThat(contact.getName()).isEqualTo("bruno@example.org");
    assertThat(contact.getEmail()).isEqualTo("bruno@example.org");
    assertThat(contact.getMailto()).contains("&body=Hi%2C%0D%0A").doesNotContain("Test%20'");
  }

  @Test
  void anAdminSeesTheNameOfALockedOwner() {
    var root = given.admin("root");
    given.approval(root, given.clientOf(given.lockedMember("bruno"), "Tool"));

    assertThat(page(root).getClientOwners(0).getName()).isEqualTo("Test 'bruno' Person");
  }

  @Test
  void theOwnClientsOfTheUserAreNamed() {
    given.clientOf(alice, "Zoo");
    given.clientOf(alice, "alpha");
    given.clientOf(given.member("bruno"), "Tool");
    given.officialClient("Official");

    assertThat(page(alice).getOwnedClientsList()).containsExactly("alpha", "Zoo");
  }

  @Test
  void theOwnerOfAWithdrawnClientStaysUntilTheReminderIsDismissed() {
    var client = given.clientOf(given.member("bruno"), "Tool");
    withdrawn(alice, client);
    var browser = signIn(alice);

    assertThat(page(browser).getClientOwners(0).getClientsList()).containsExactly("Tool");
    assertThat(acceptedClients(browser).getWithdrawnContactsList())
        .extracting(AcceptedClient::getName, AcceptedClient::getDescription)
        .containsExactly(org.assertj.core.api.Assertions.tuple("Tool", "The client Tool"));
    assertThat(acceptedClients(browser).getClientOwnersList())
        .isEqualTo(page(browser).getClientOwnersList());

    browser
        .rpc(AcceptedClientsServiceRpc.class)
        .dismissContactReminder(
            DismissContactReminderRequest.newBuilder().setClientUid(client.id()).build());

    assertThat(page(browser).getClientOwnersList()).isEmpty();
    assertThat(acceptedClients(browser).getWithdrawnContactsList()).isEmpty();
  }

  @Test
  void dismissingAReminderDoesNotDismissThatOfSomeoneElse() {
    var client = given.clientOf(given.member("bruno"), "Tool");
    var carol = given.member("carol");
    withdrawn(alice, client);
    withdrawn(carol, client);

    signIn(alice)
        .rpc(AcceptedClientsServiceRpc.class)
        .dismissContactReminder(
            DismissContactReminderRequest.newBuilder().setClientUid(client.id()).build());

    assertThat(page(carol).getClientOwnersList()).hasSize(1);
  }

  @Test
  void aClientThatIsBothApprovedAndWithdrawnIsListedOnce() {
    var client = given.clientOf(given.member("bruno"), "Tool");
    given.approval(alice, client);
    withdrawn(alice, client);

    assertThat(page(alice).getClientOwners(0).getClientsList()).containsExactly("Tool");
  }

  @Test
  void moreClientsDoNotNeedMoreQueries() {
    var browser = signIn(alice);
    given.approval(alice, given.clientOf(given.member("bruno"), "Tool"));
    browser.csrf();
    int enoughForOne = 7;
    withinQueries(enoughForOne, () -> page(browser));

    for (var cid : new String[] {"carol", "david", "erika", "frank"}) {
      given.approval(alice, given.clientOf(given.member(cid), "Tool of " + cid));
      given.approval(alice, given.officialClient("Official " + cid));
    }

    assertThat(withinQueries(enoughForOne, () -> page(browser)).getClientOwnersCount())
        .isEqualTo(5);
  }

  private Person named(Person person, String first, String nick, String last) {
    db.update(
        "UPDATE g_user SET first_name=?,nick=?,last_name=? WHERE user_id=?",
        first,
        nick,
        last,
        person.uuid());
    return person;
  }

  private void openRequest(Person person, String client) {
    new Requests(db).open(Instant.now(), person.cid(), client);
    db.update(
        "UPDATE g_data_deletion_request SET user_id=? WHERE cid=? AND client_name=?",
        person.uuid(),
        person.cid(),
        client);
  }

  private void withdrawn(Person person, Given.Client client) {
    db.update(
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?)",
        person.uuid(),
        client.uuid());
  }

  private GetAccountDeletionResponse page(Person person) {
    return page(signIn(person));
  }

  private static GetAccountDeletionResponse page(Browser browser) {
    return browser
        .rpc(AccountDeletionServiceRpc.class)
        .getAccountDeletion(GetAccountDeletionRequest.getDefaultInstance());
  }

  private static GetAcceptedClientsResponse acceptedClients(Browser browser) {
    return browser
        .rpc(AcceptedClientsServiceRpc.class)
        .getAcceptedClients(GetAcceptedClientsRequest.getDefaultInstance());
  }
}
