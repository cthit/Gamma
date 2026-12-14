package it.chalmers.gamma.app.consent;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.PostgresTest;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.ClientApprovalsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.JdbcApprovedClients;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.JdbcDeletionClients;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionReason;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.domain.AccountLock;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ClientApprovalsTest extends PostgresTest {
  private record Revocation(UserId user, ClientUid client) {}

  private final TestActor actor = new TestActor();
  private final List<Revocation> revocations = new ArrayList<>();
  private ClientApprovals consent;
  private ClientApprovalsRepository approvals;
  private DataDeletionRequestRepository deletions;
  private boolean failRevocation;

  @Override
  protected void configure() {
    context.registerBean(AccessGuard.class, () -> new AccessGuard(actor, null));
    context.registerBean(
        AccountLock.class,
        () ->
            id -> {
              assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
              db.queryForObject(
                  "SELECT user_id FROM g_user WHERE user_id=? FOR UPDATE", UUID.class, id.value());
            });
    context.registerBean(
        AuthorizationRevocations.class,
        () ->
            new AuthorizationRevocations() {
              @Override
              public void revokeApproval(UserId owner, ClientUid client) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                assertFalse(approvals.isApprovedByUser(owner, client));
                revocations.add(new Revocation(owner, client));
                if (failRevocation) throw new IllegalStateException("Revocation unavailable");
              }

              @Override
              public void revokeUser(UserId owner) {
                fail();
              }
            });
    context.registerBean(
        ProfileVisibility.class, () -> (id, locked) -> ProfileVisibility.Access.HIDDEN);
    context.register(
        ClientApprovalsRepositoryAdapter.class,
        JdbcApprovedClients.class,
        DataDeletionRequestRepositoryAdapter.class,
        JdbcDeletionClients.class,
        DataDeletionRecorder.class,
        ClientApprovals.class);
  }

  @BeforeEach
  void prepare() {
    db.execute("TRUNCATE g_data_deletion_request");
    actor.signIn(seededAccount().id(), false);
    consent = context.getBean(ClientApprovals.class);
    approvals = context.getBean(ClientApprovalsRepository.class);
    deletions = context.getBean(DataDeletionRequestRepository.class);
    revocations.clear();
    failRevocation = false;
  }

  private ClientUid registeredClient(String name, UserId owner) {
    var id = client(name, owner);
    db.update(
        "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES (?,'PROFILE',now())",
        id.value());
    return id;
  }

  @Test
  void grantRequiresTheRegisteredScopesAndAnUnlockedOwner() {
    var client = registeredClient("Shared", hidden);
    var scopes = Set.of("profile", "openid");
    assertThrows(
        ClientApprovals.ConsentDeniedException.class, () -> consent.grant(user, client, scopes));
    db.update("UPDATE g_user SET locked=false WHERE user_id=?", hidden.value());
    assertThrows(
        ClientApprovals.ConsentDeniedException.class,
        () -> consent.grant(user, client, Set.of("openid")));
    assertThrows(
        ClientApprovals.ConsentDeniedException.class,
        () -> consent.grant(user, client, Set.of("openid", "profile", "email")));
    assertTrue(consent.approvedScopes(user, client).isEmpty());
    consent.grant(user, client, scopes);
    assertEquals(
        scopes, withinQueries(2, () -> consent.approvedScopes(user, client)).orElseThrow());
  }

  @Test
  void officialWithdrawalRecordsOneDeletionAndReapprovalPreservesIt() {
    var client = registeredClient("Official", null);
    var scoped = Set.of("openid", "profile");
    consent.grant(user, client, scoped);
    approvals.addClientApproval(hidden, client);
    consent.deleteUserApproval(client.value());
    assertEquals(List.of(new Revocation(user, client)), revocations);
    assertTrue(approvals.isApprovedByUser(hidden, client));
    assertTrue(consent.getSignedInUserApprovals().isEmpty());
    assertTrue(consent.getWithdrawnContacts().isEmpty());
    consent.deleteUserApproval(client.value());
    var requests = deletions.getOpenFor(user);
    assertEquals(1, requests.size());
    var request = requests.getFirst();
    assertEquals(DataDeletionReason.APPROVAL_REVOKED, request.reason());
    assertEquals(client, request.clientUid());
    assertEquals("Official", request.clientName().value());
    assertEquals("alice", request.cid().value());
    assertFalse(request.isReApproved());
    consent.grant(user, client, scoped);
    var open = deletions.getOpenFor(user).getFirst();
    assertEquals(request.id(), open.id());
    assertTrue(open.isReApproved());
  }

  @Test
  void withdrawalFromAPersonalClientRetainsContactOnlyUntilReapprovalOrDismissal() {
    var owner = UserId.generate();
    insertUser(owner, "owner", false);
    var client = registeredClient("Personal", owner);
    var scoped = Set.of("openid", "profile");
    consent.grant(user, client, scoped);
    consent.deleteUserApproval(client.value());
    assertEquals(List.of(new Revocation(user, client)), revocations);
    assertTrue(deletions.getOpenFor(user).isEmpty());
    assertTrue(consent.getSignedInUserApprovals().isEmpty());
    assertEquals(client.value(), consent.getWithdrawnContacts().getFirst().clientUid());
    consent.grant(user, client, scoped);
    assertTrue(consent.getWithdrawnContacts().isEmpty());
    consent.deleteUserApproval(client.value());
    consent.dismissWithdrawnContact(client.value());
    assertTrue(consent.getWithdrawnContacts().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aFailedRevocationRollsBackBothKindsOfWithdrawal(boolean official) {
    var client = client("Integration", official ? null : hidden);
    approvals.addClientApproval(user, client);
    failRevocation = true;
    assertThrows(IllegalStateException.class, () -> consent.deleteUserApproval(client.value()));
    assertEquals(List.of(new Revocation(user, client)), revocations);
    assertTrue(approvals.isApprovedByUser(user, client));
    assertTrue(consent.getWithdrawnContacts().isEmpty());
    assertTrue(deletions.getOpenFor(user).isEmpty());
    failRevocation = false;
    consent.deleteUserApproval(client.value());
    assertFalse(approvals.isApprovedByUser(user, client));
    assertEquals(official ? 1 : 0, deletions.getOpenFor(user).size());
    assertEquals(official ? 0 : 1, consent.getWithdrawnContacts().size());
  }

  @Test
  void withdrawalRequiresTheSignedInAccount() {
    var client = client("Official", null);
    approvals.addClientApproval(user, client);
    actor.signOut();
    assertThrows(
        AccessGuard.AccessDeniedException.class, () -> consent.deleteUserApproval(client.value()));
    assertTrue(approvals.isApprovedByUser(user, client));
    assertTrue(revocations.isEmpty());
  }
}
