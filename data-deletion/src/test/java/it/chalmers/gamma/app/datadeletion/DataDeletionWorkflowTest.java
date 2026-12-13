package it.chalmers.gamma.app.datadeletion;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.PostgresTest;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.DataDeletionRecipientRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.domain.*;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.Cid;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class DataDeletionWorkflowTest extends PostgresTest {
  private final TestActor actor = new TestActor();
  private static final String FIRST = "first@example.org";
  private static final String SECOND = "second@example.org";
  private DataDeletionFacade deletion;
  private DataDeletionRequestRepository requests;
  private DataDeletionDigestService digests;
  private NotificationOutbox queue;
  private boolean rejectSecond;

  @Override
  protected void configure() {
    context.registerBean(AccessGuard.class, () -> new AccessGuard(actor, null));
    context.registerBean(
        PublicProfiles.class,
        () ->
            ids ->
                ids.contains(user) ? Map.of(user, new PublicProfile(seededAccount())) : Map.of());
    context.registerBean(MasterSecret.class, () -> new MasterSecret(new byte[MasterSecret.BYTES]));
    context.register(
        NotificationOutbox.class,
        DataDeletionRequestRepositoryAdapter.class,
        DataDeletionRecipientRepositoryAdapter.class,
        DataDeletionFacade.class);
    context.registerBean(
        DataDeletionDigestService.class,
        () ->
            new DataDeletionDigestService(
                context.getBean(DataDeletionRequestRepository.class),
                context.getBean(DataDeletionRecipientRepository.class),
                this::enqueue,
                "https://gamma.example.org"));
  }

  private static UUID deliveryId(String address) {
    return UUID.nameUUIDFromBytes(address.getBytes(StandardCharsets.UTF_8));
  }

  private boolean enqueue(Email recipient, String subject, String body) {
    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
    if (rejectSecond && recipient.value().equals(SECOND))
      throw new IllegalStateException("Outbox unavailable");
    return queue.enqueue(deliveryId(recipient.value()), subject + "\n" + body, Duration.ofDays(1));
  }

  @BeforeEach
  void prepare() {
    db.execute("TRUNCATE g_data_deletion_request,g_data_deletion_recipient");
    actor.signIn(seededAccount(), true);
    deletion = context.getBean(DataDeletionFacade.class);
    requests = context.getBean(DataDeletionRequestRepository.class);
    digests = context.getBean(DataDeletionDigestService.class);
    queue = context.getBean(NotificationOutbox.class);
    rejectSecond = false;
  }

  private DataDeletionRequest open(int ageInDays) {
    var client = ClientUid.generate();
    requests.create(
        hidden,
        new Cid("bruno"),
        client,
        new PrettyName("Private client"),
        DataDeletionReason.APPROVAL_REVOKED);
    db.update(
        "UPDATE g_data_deletion_request SET created_at=now()-? * INTERVAL '1 day' WHERE client_uid=?",
        ageInDays,
        client.value());
    return requests.getOpenFor(hidden).stream()
        .filter(request -> request.clientUid().equals(client))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void onlyAdministratorsCanClearAndASecondClearCannotOverwriteTheAudit() throws Exception {
    var request = open(3);
    var id = request.id().value();
    actor.signIn(seededAccount(), false);
    assertThrows(AccessGuard.AccessDeniedException.class, () -> deletion.clear(id));
    assertThrows(AccessGuard.AccessDeniedException.class, deletion::getClearedRequests);
    assertThrows(AccessGuard.AccessDeniedException.class, () -> deletion.addRecipient(FIRST));
    actor.signIn(seededAccount(), true);
    assertThrows(
        DataDeletionRequestRepository.RequestNotFoundException.class,
        () -> deletion.clear(UUID.randomUUID()));
    assertEquals("bruno", deletion.getOpenRequests().getFirst().cid());
    deletion.clear(id);
    assertTrue(deletion.getOpenRequests().isEmpty());
    var cleared = requests.getAllCleared().getFirst();
    assertNull(cleared.cid());
    assertNull(cleared.clientName());
    assertEquals(user, cleared.clearedBy());
    assertEquals("Test 'alice' Person", deletion.getClearedRequests().getFirst().clearedByName());
    assertThrows(
        DataDeletionRequestRepository.AlreadyClearedException.class, () -> deletion.clear(id));
    assertEquals(cleared, requests.getAllCleared().getFirst());
  }

  @Test
  void sendingWithNoWorkOrNoRecipientsDoesNotQueueAMessage() throws Exception {
    deletion.addRecipient(FIRST);
    digests.sendDigest();
    assertTrue(queue.next().isEmpty());
    deletion.removeRecipient(FIRST);
    open(2);
    digests.sendDigest();
    assertTrue(queue.next().isEmpty());
    assertEquals(
        new DataDeletionFacade.ActionRequiredDTO(1, 0, true),
        deletion.getActionRequired().orElseThrow());
    deletion.addRecipient(FIRST);
    assertTrue(deletion.getActionRequired().isEmpty());
  }

  @Test
  void digestIncludesOverdueAndReapprovedWorkWithoutDisclosingWhoRequestedDeletion()
      throws Exception {
    deletion.addRecipient(SECOND);
    deletion.addRecipient(FIRST);
    var oldest = open(45);
    var latest = open(1);
    requests.markReApproved(hidden, oldest.clientUid());
    deletion.clear(open(90).id().value());
    assertEquals(
        new DataDeletionFacade.ActionRequiredDTO(2, 1, false),
        deletion.getActionRequired().orElseThrow());
    digests.sendDigest();
    var first = queue.payload(queue.claim(deliveryId(FIRST)).orElseThrow());
    assertEquals(first, queue.payload(queue.claim(deliveryId(SECOND)).orElseThrow()));
    assertTrue(first.startsWith("[Gamma] ACTION REQUIRED: 1 overdue data deletion request\n"));
    assertTrue(first.contains("2 open data deletion requests"));
    assertTrue(first.contains(oldest.deadline().toString()));
    assertTrue(first.contains(latest.deadline().toString()));
    assertTrue(first.contains("https://gamma.example.org/data-deletion"));
    assertFalse(first.contains("bruno"));
    assertFalse(first.contains("Private client"));
    assertFalse(first.contains(hidden.value().toString()));
  }

  @Test
  void failureWhileEnqueuingTheDigestRollsBackEarlierRecipientsAndAllowsRetry() throws Exception {
    deletion.addRecipient(FIRST);
    deletion.addRecipient(SECOND);
    var request = open(1);
    rejectSecond = true;
    assertThrows(IllegalStateException.class, digests::sendDigest);
    assertTrue(queue.next().isEmpty());
    rejectSecond = false;
    digests.sendDigest();
    assertTrue(
        queue
            .payload(queue.claim(deliveryId(FIRST)).orElseThrow())
            .contains("the next deadline is " + request.deadline()));
    assertTrue(queue.claim(deliveryId(SECOND)).isPresent());
  }

  @Test
  void retentionUsesClearTimeAndNeverRemovesOpenWork() throws Exception {
    var pending = open(420);
    var expired = open(410);
    var recent = open(400);
    deletion.clear(expired.id().value());
    deletion.clear(recent.id().value());
    db.update(
        """
        UPDATE g_data_deletion_request SET cleared_at=now()-
          CASE WHEN data_deletion_request_id=? THEN interval '366 days' ELSE interval '364 days' END
        WHERE cleared_at IS NOT NULL
        """,
        expired.id().value());
    digests.removeOldClearedRequests();
    digests.removeOldClearedRequests();
    assertEquals(List.of(pending), requests.getAllOpen());
    assertEquals(
        List.of(recent.id()),
        requests.getAllCleared().stream().map(DataDeletionRequest::id).toList());
  }
}
