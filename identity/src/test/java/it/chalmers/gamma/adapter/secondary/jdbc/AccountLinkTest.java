package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserActivationRepositoryAdapter;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.user.AccountLinkExpiry;
import it.chalmers.gamma.app.user.AccountRevocations;
import it.chalmers.gamma.app.user.activation.ActivationCodeFacade;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.time.Duration;
import java.util.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class AccountLinkTest extends IdentityFixture {
  private CredentialRepository credentials;
  private AccountRevocations revocations;
  private PasswordResetRepository resets;
  private final List<Challenge> cancelled = new ArrayList<>();

  @Override
  protected void configure() {
    super.configure();
    context.register(
        UserActivationRepositoryAdapter.class, ActivationCodeFacade.class, AccountLinkExpiry.class);
  }

  @BeforeEach
  void start() {
    db.execute("TRUNCATE g_allow_list CASCADE");
    cancelled.clear();
    context.getBean(QueuedMail.class).beforeCancel = cancelled::add;
    credentials = context.getBean(CredentialRepository.class);
    revocations = context.getBean(AccountRevocations.class);
    resets = context.getBean(PasswordResetRepository.class);
  }

  @Test
  void eachRevocationRetiresRecoveryCredentialsEvenIfTheClockMovedBackwards() {
    db.update(
        "UPDATE g_user SET sessions_revoked_at=now()+INTERVAL '1 day' WHERE user_id=?",
        user.value());
    var cutoff = credentials.sessions(user).revokedAt();
    for (var purpose : PasswordResetRepository.Purpose.values()) {
      var token = PasswordResetToken.generate();
      resets.issue(user, token, purpose);
      boolean email = purpose == PasswordResetRepository.Purpose.EMAIL;
      assertEquals(
          Optional.of(user),
          email
              ? resets.getUserOfValidToken(token)
              : resets.getUserOfValidAdminRecoveryToken(token));
      if (email) revocations.revokeSessions(user);
      else revocations.setLocked(user, true);
      assertTrue(resets.getUserOfValidToken(token).isEmpty());
      assertTrue(resets.getUserOfValidAdminRecoveryToken(token).isEmpty());
      assertEquals(cutoff, credentials.sessions(user).revokedAt());
      assertEquals(0, db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class));
    }
  }

  @Test
  void resetLifetimeUsesTheDatabaseClockAndSurvivesOnlyTheIssuingGeneration() {
    var token = PasswordResetToken.generate();
    resets.issue(user, token, PasswordResetRepository.Purpose.EMAIL);
    db.update(
        "UPDATE g_password_reset SET session_generation=session_generation+1 WHERE user_id=?",
        user.value());
    assertTrue(resets.getUserOfValidToken(token).isEmpty());
    assertEquals(1, resets.removeInvalidPasswordResetTokens());
    resets.issue(user, token, PasswordResetRepository.Purpose.EMAIL);
    db.update(
        "UPDATE g_password_reset SET created_at=now()-INTERVAL '16 minutes' WHERE user_id=?",
        user.value());
    assertTrue(resets.getUserOfValidToken(token).isEmpty());
    assertEquals(1, resets.removeInvalidPasswordResetTokens());
  }

  @Test
  void notificationAndAccountChangeCommitOrRollBackTogether() {
    var outbox = context.getBean(NotificationOutbox.class);
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    var id = UUID.randomUUID();
    tx.executeWithoutResult(status -> {
      credentials.setLocked(user, true);
      outbox.enqueue(id, "confidential@example.org", Duration.ofMinutes(10));
      status.setRollbackOnly();
    });
    assertFalse(credentials.isLocked(user));
    assertTrue(outbox.next().isEmpty());
    assertTrue(outbox.enqueue(id, "confidential@example.org", Duration.ofMinutes(10)));
    var claim = outbox.next().orElseThrow();
    assertFalse(claim.ciphertext().contains("example.org"));
    assertEquals("confidential@example.org", outbox.payload(claim));
    assertThrows(
        IllegalStateException.class,
        () ->
            outbox.payload(new NotificationOutbox.Claim(UUID.randomUUID(), 1, claim.ciphertext())));
    outbox.acknowledge(claim);
    assertFalse(outbox.enqueue(id, "duplicate", Duration.ofMinutes(10)));
    assertTrue(outbox.claim(id).isEmpty());
    assertNull(
        db.queryForObject(
            "SELECT payload FROM g_notification_outbox WHERE delivery_id=?", String.class, id));
  }

  @Test
  void resetLinksRequireAnActiveMemberAtTheRequestedAddress() {
    var recipient = resets.recipient(user).orElseThrow();
    assertTrue(recipient.accepts(Optional.empty()));
    assertTrue(
        recipient.accepts(
            Optional.of(new Email(recipient.email().value().toUpperCase(java.util.Locale.ROOT)))));
    assertFalse(recipient.accepts(Optional.of(new Email("old@example.org"))));
    assertFalse(resets.recipient(hidden).orElseThrow().accepts(Optional.empty()));
    db.update(
        "UPDATE g_user SET email_recovery_requires_verification=true WHERE user_id=?",
        user.value());
    assertFalse(resets.recipient(user).orElseThrow().accepts(Optional.empty()));
    db.update(
        "UPDATE g_user SET email_recovery_requires_verification=false WHERE user_id=?",
        user.value());
    db.update("INSERT INTO g_admin_user(user_id,created_at) VALUES (?,now())", user.value());
    assertFalse(resets.recipient(user).orElseThrow().accepts(Optional.empty()));
  }

  @Test
  void aRecoveryTokenMustFollowSessionRevocation() throws Exception {
    db.update(
        "UPDATE g_user SET sessions_revoked_at=now()+interval '1 minute' WHERE user_id=?",
        user.value());
    var token = PasswordResetToken.generate();
    resets.issue(user, token, PasswordResetRepository.Purpose.ADMIN_RECOVERY);
    assertEquals(Optional.of(user), resets.getUserOfValidAdminRecoveryToken(token));
    assertTrue(resets.getUserOfValidToken(token).isEmpty());
    assertEquals(user, resets.useAdminRecoveryToken(token));
    assertThrows(
        PasswordResetRepository.TokenNotFoundRuntimeException.class,
        () -> resets.useAdminRecoveryToken(token));
  }

  @Test
  void revokingSessionsWithdrawsTheQueuedResetLinkItInvalidates() {
    queue(Flow.PASSWORD_RESET, user);
    assertEquals(1, queued());
    revocations.revokeSessions(user);
    assertEquals(0, queued());
    assertEquals(List.of(new Challenge(Flow.PASSWORD_RESET, user.value().toString())), cancelled);
    assertEquals(List.of(user), revokedGrants);
  }

  @Test
  void withdrawingAnEmailResetKeepsAnAdministratorsRecoveryLink() {
    var link = PasswordResetToken.generate();
    resets.issue(user, link, PasswordResetRepository.Purpose.EMAIL);
    queue(Flow.PASSWORD_RESET, user);
    revocations.withdrawPasswordReset(user);
    assertTrue(resets.getUserOfValidToken(link).isEmpty());
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class));
    assertEquals(0, queued());
    assertEquals(List.of(new Challenge(Flow.PASSWORD_RESET, user.value().toString())), cancelled);
    assertTrue(revokedGrants.isEmpty());

    var recovery = PasswordResetToken.generate();
    resets.issue(user, recovery, PasswordResetRepository.Purpose.ADMIN_RECOVERY);
    revocations.withdrawPasswordReset(user);
    assertEquals(Optional.of(user), resets.getUserOfValidAdminRecoveryToken(recovery));
  }

  @Test
  void lockingAnAccountWithdrawsItsResetAndUnlockingDoesNot() {
    revocations.setLocked(user, true);
    assertTrue(credentials.isLocked(user));
    assertEquals(List.of(new Challenge(Flow.PASSWORD_RESET, user.value().toString())), cancelled);
    assertEquals(List.of(user), revokedGrants);
    cancelled.clear();
    revocations.setLocked(user, false);
    assertFalse(credentials.isLocked(user));
    assertTrue(cancelled.isEmpty());
    assertEquals(List.of(user), revokedGrants);
  }

  @Test
  void expiryUsesTheSameClockForIssuanceReadsConsumptionAndCleanup() {
    var activations = context.getBean(UserActivationRepository.class);
    var emails = context.getBean(EmailChangeRepository.class);
    var expiry = context.getBean(AccountLinkExpiry.class);
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES('newbie',now()),('second',now())");
    var old = activations.createActivationToken(new Cid("newbie")).orElseThrow();
    var live = activations.createActivationToken(new Cid("second")).orElseThrow();
    var email = emails.create(user, new Email("new@example.org"));
    var reset = PasswordResetToken.generate();
    resets.issue(user, reset, PasswordResetRepository.Purpose.EMAIL);
    db.update(
        "UPDATE g_user_activation SET created_at=now()-INTERVAL '16 minutes' WHERE cid='newbie'");
    db.update("UPDATE g_email_change SET created_at=now()-INTERVAL '61 minutes'");
    db.update("UPDATE g_password_reset SET created_at=now()-INTERVAL '16 minutes'");
    assertTrue(activations.validUntil(old).isEmpty());
    assertTrue(activations.useToken(old).isEmpty());
    assertTrue(emails.get(email, user).isEmpty());
    assertTrue(emails.use(email, user).isEmpty());
    assertTrue(resets.getUserOfValidToken(reset).isEmpty());
    expiry.expire();
    expiry.expire();
    assertEquals(1, activations.getAll().size());
    assertTrue(activations.isTokenValid(live));
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_email_change", Integer.class));
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class));
  }

  @Test
  void removingAnActivationOrAPendingEmailChangeWithdrawsItsQueuedLink() {
    var activations = context.getBean(UserActivationRepository.class);
    var emailChanges = context.getBean(EmailChangeRepository.class);
    db.update(
        "INSERT INTO g_allow_list(cid,created_at) VALUES('newbie',now()) ON CONFLICT DO NOTHING");
    var activation = activations.createActivationToken(new Cid("newbie")).orElseThrow();
    var change = emailChanges.create(user, new Email("alice.new@example.org"));
    queue(Flow.EMAIL_CHANGE, user);
    context
        .getBean(MailService.class)
        .sendChallenge(
            new Challenge(Flow.ACTIVATION, "newbie"),
            "test@example.org",
            "Invitation",
            "fixture",
            Duration.ofMinutes(15));
    context
        .getBean(MailService.class)
        .sendChallenge(
            new Challenge(Flow.REGISTRATION, "newbie"),
            "typed@example.org",
            "Code",
            "fixture",
            Duration.ofMinutes(15));
    assertEquals(3, queued());
    signIn(admin);
    context.getBean(ActivationCodeFacade.class).removeUserActivation("newbie");
    assertEquals(1, queued());
    assertFalse(activations.isTokenValid(activation));
    assertEquals(
        List.of(
            new Challenge(Flow.ACTIVATION, "newbie"), new Challenge(Flow.REGISTRATION, "newbie")),
        cancelled);

    cancelled.clear();
    revocations.cancelEmailChange(user);
    assertEquals(0, queued());
    assertTrue(emailChanges.get(change, user).isEmpty());
    assertEquals(List.of(new Challenge(Flow.EMAIL_CHANGE, user.value().toString())), cancelled);
  }

  @Test
  void revocationInvalidatesOutstandingTokens() throws Exception {
    var token = PasswordResetToken.generate();
    resets.issue(user, token, PasswordResetRepository.Purpose.ADMIN_RECOVERY);
    revocations.revokeSessions(user);
    assertTrue(resets.getUserOfValidAdminRecoveryToken(token).isEmpty());
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class));
  }
}
