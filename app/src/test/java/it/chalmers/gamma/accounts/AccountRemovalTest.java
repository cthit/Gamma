package it.chalmers.gamma.accounts;
import it.chalmers.gamma.signin.UserEmailChangeRepositoryAdapter;


import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DataDeletionRecorder;
import it.chalmers.gamma.deletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.deletion.JdbcDeletionClients;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.AccountQueries;
import it.chalmers.gamma.people.ProfileVisibility;
import it.chalmers.gamma.people.UserRepositoryAdapter;
import it.chalmers.gamma.platform.ThrottlingService;
import it.chalmers.gamma.signin.UserPasswordResetRepositoryAdapter;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.AuthorizationRevocations;
import it.chalmers.gamma.signin.EmailSignInCodes;
import it.chalmers.gamma.signin.JdbcAccountSecurity;
import it.chalmers.gamma.signin.JdbcSessionCleanupQueue;
import it.chalmers.gamma.signin.SessionCleanup;
import it.chalmers.gamma.signin.SessionCleanupQueue;
import it.chalmers.gamma.signin.SessionRevocations;
import it.chalmers.gamma.signin.SignInLimitReset;
import it.chalmers.gamma.signin.TotpCodeLimit;
import it.chalmers.gamma.testing.PostgresTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class AccountRemovalTest extends PostgresTest {
  private final List<Challenge> cancelled = new ArrayList<>();
  private final List<UserId> calls = new ArrayList<>();
  private final List<String> limits = new ArrayList<>();
  private final AtomicBoolean redisOffline = new AtomicBoolean();
  private boolean failCancellation;
  private TransactionTemplate tx;
  private SessionCleanupQueue queue;
  private SessionCleanup worker;

  @Override
  protected void configure() {
    context.registerBean(BCryptPasswordEncoder.class, () -> new BCryptPasswordEncoder(4));
    context.registerBean(
        ProfileVisibility.class, () -> (person, locked) -> ProfileVisibility.Access.HIDDEN);
    context.registerBean(
        AuthorizationRevocations.class,
        () ->
            new AuthorizationRevocations() {
              @Override
              public void revokeApproval(UserId user, ClientUid client) {
                fail();
              }

              @Override
              public void revokeUser(UserId user) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
              }
            });
    context.registerBean(
        SessionRevocations.class,
        () ->
            id -> {
              assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
              calls.add(id);
              if (redisOffline.get()) throw new IllegalStateException("Redis unavailable");
            });
    context.registerBean(
        MailService.class,
        () ->
            new MailService() {
              public void cancelChallenge(Challenge challenge) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                if (failCancellation) throw new IllegalStateException("Outbox unavailable");
                cancelled.add(challenge);
              }

              public void sendChallenge(
                  Challenge challenge,
                  String email,
                  String subject,
                  String body,
                  Duration usableFor) {
                fail();
              }

              public void sendSecurityNotification(String to, String subject, String body) {
                fail();
              }
            });
    var throttling =
        new ThrottlingService(null) {
          @Override
          public void reset(String key) {
            limits.add(key);
          }
        };
    context.registerBean(TotpCodeLimit.class, () -> new TotpCodeLimit(throttling, context));
    context.registerBean(
        EmailSignInCodes.class, () -> new EmailSignInCodes(throttling, null, null, null, null));
    context.register(
        AccountQueries.class,
        UserRepositoryAdapter.class,
        JdbcAccountSecurity.class,
        UserEmailChangeRepositoryAdapter.class,
        UserPasswordResetRepositoryAdapter.class,
        AccountRevocations.class,
        AccountRemoval.class,
        JdbcDeletionClients.class,
        DataDeletionRequestRepositoryAdapter.class,
        DataDeletionRecorder.class,
        JdbcSessionCleanupQueue.class,
        SessionCleanup.class,
        SignInLimitReset.class);
  }

  @BeforeEach
  void setUp() {
    tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    queue = context.getBean(SessionCleanupQueue.class);
    worker = context.getBean(SessionCleanup.class);
    calls.clear();
    cancelled.clear();
    limits.clear();
    redisOffline.set(false);
    failCancellation = false;
    db.execute("TRUNCATE g_session_cleanup,g_data_deletion_request");
    var official = client("Official", null);
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES (?,?,now())",
        user.value(),
        official.value());
  }

  private void remove() {
    tx.executeWithoutResult(status -> {
      context.getBean(AccountRemoval.class).remove(user);
      assertTrue(calls.isEmpty());
    });
  }

  @Test
  void cancellationFailureRollsBackDeletionHistoryAndCleanup() {
    failCancellation = true;
    assertThrows(IllegalStateException.class, this::remove);
    assertTrue(context.getBean(AccountQueries.class).findById(user.value()).isPresent());
    assertEquals(1, db.queryForObject("SELECT count(*) FROM g_user_approval", Integer.class));
    assertEquals(
        0, db.queryForObject("SELECT count(*) FROM g_data_deletion_request", Integer.class));
    assertTrue(queue.claim().isEmpty());
    worker.drain();
    assertTrue(calls.isEmpty());
  }

  @Test
  void deletionCommitsWhileRedisIsDownAndANewWorkerRetries() {
    redisOffline.set(true);
    remove();
    assertTrue(context.getBean(AccountQueries.class).findById(user.value()).isEmpty());
    assertEquals(
        "ACCOUNT_DELETED",
        db.queryForObject("SELECT reason FROM g_data_deletion_request", String.class));
    var scope = user.value().toString();
    assertEquals(
        List.of(new Challenge(Flow.PASSWORD_RESET, scope), new Challenge(Flow.EMAIL_CHANGE, scope)),
        cancelled);
    worker.drain();
    worker.drain();
    assertEquals(List.of(user), calls);
    redisOffline.set(false);
    db.update("UPDATE g_session_cleanup SET retry_after=now()");
    var restarted =
        new SessionCleanup(
            new JdbcSessionCleanupQueue(db), context.getBean(SessionRevocations.class));
    restarted.drain();
    restarted.drain();
    assertEquals(List.of(user, user), calls);
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_session_cleanup", Integer.class));
  }

  @Test
  void deadWorkerLosesItsLeaseAndCannotAcknowledgeANewerAttempt() {
    remove();
    var abandoned = queue.claim().orElseThrow();
    assertTrue(queue.claim().isEmpty());
    db.update("UPDATE g_session_cleanup SET retry_after=now()");
    var replacement = queue.claim().orElseThrow();
    queue.acknowledge(abandoned);
    queue.retry(abandoned);
    assertEquals(2, replacement.attempt());
    assertEquals(2, db.queryForObject("SELECT attempts FROM g_session_cleanup", Integer.class));
    queue.acknowledge(replacement);
    assertTrue(queue.claim().isEmpty());
  }

  @Test
  void enqueueRequiresTheDeletingTransactionAndTheWorkerRefusesToRunInsideIt() {
    assertThrows(IllegalTransactionStateException.class, () -> queue.enqueue(user));
    assertThrows(
        IllegalTransactionStateException.class,
        () -> tx.executeWithoutResult(status -> worker.drain()));
  }

  @Test
  void rateLimitsResetOnlyWhenTheNewCredentialsCommit() {
    var revocations = context.getBean(AccountRevocations.class);
    tx.executeWithoutResult(status -> {
      revocations.resetSignIn(user);
      assertTrue(limits.isEmpty());
      status.setRollbackOnly();
    });
    assertTrue(limits.isEmpty());
    tx.executeWithoutResult(status -> {
      revocations.resetSignIn(user);
      assertTrue(limits.isEmpty());
    });
    assertEquals(3, limits.size());
  }
}
