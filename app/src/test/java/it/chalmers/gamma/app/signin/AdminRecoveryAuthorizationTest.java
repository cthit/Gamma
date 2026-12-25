package it.chalmers.gamma.app.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.IdentityFixture;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard.AccessDeniedException;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.signin.domain.*;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository.TokenNotFoundRuntimeException;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.core.env.MapPropertySource;

class AdminRecoveryAuthorizationTest extends IdentityFixture {
  private AdminRecovery recovery;
  private RecoveryKeyRepository keys;
  private AdminRepository admins;
  private CredentialRepository credentials;
  private RecoverySettings settings;

  @Override
  protected void configure() {
    super.configure();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "test", Map.of("application.base-url", "https://gamma.example.org")));
    context.register(AdminRecovery.class, RecoveryCredentials.class, RecoveryKeyUse.class);
  }

  @BeforeEach
  void prepare() {
    recovery = context.getBean(AdminRecovery.class);
    keys = context.getBean(RecoveryKeyRepository.class);
    admins = context.getBean(AdminRepository.class);
    credentials = context.getBean(CredentialRepository.class);
    settings = context.getBean(RecoverySettings.class);
    signIn(admin);
  }

  @Test
  void issuanceRequiresCurrentAdminAuthorityAndRecentConfirmation() {
    recent = false;
    assertThrows(AccessDeniedException.class, () -> recovery.issueLink(user.value()));
    recent = true;
    credentials.setLocked(admin, true);
    assertThrows(AccessDeniedException.class, () -> recovery.issueLink(user.value()));
    credentials.setLocked(admin, false);
    admins.setAdmin(admin, false);
    assertThrows(AccessDeniedException.class, () -> recovery.issueLink(user.value()));
    assertEquals(0, credentials.sessions(user).generation());
    assertTrue(events.isEmpty());
  }

  @Test
  void anAdminCannotResetThemselvesAnotherAdminOrALockedAccount() {
    assertThrows(
        AdminRecovery.SelfRecoveryException.class, () -> recovery.issueLink(admin.value()));
    admins.setAdmin(user, true);
    assertThrows(
        AdminRecovery.RequiresDemotionException.class, () -> recovery.issueLink(user.value()));
    assertThrows(AdminRecovery.UserLockedException.class, () -> recovery.issueLink(hidden.value()));
    assertTrue(events.isEmpty());
  }

  @Test
  void aFailureAfterIssuanceRollsBackAllCredentialsLinksAndPendingMail() throws Exception {
    var token = PasswordResetToken.generate();
    var tokens = context.getBean(PasswordResetRepository.class);
    tokens.issue(user, token, PasswordResetRepository.Purpose.EMAIL);
    var changes = context.getBean(EmailChangeRepository.class);
    var change = changes.create(user, new Email("changed@example.org"));
    var key = RecoveryKey.generate();
    keys.save(user, key);
    var secret = TotpCodes.generateSecret();
    var totp = context.getBean(TotpRepository.class);
    totp.save(user, secret, 1234);
    credentials.setPassword(user, new UnencryptedPassword("password1337"));
    db.update("INSERT INTO user_entities(id,name) VALUES ('owner',?)", user.value().toString());
    db.update(
        "INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label) VALUES ('id','owner','key',false,false,'Phone')");
    queue(Flow.EMAIL_CHANGE, user);
    queue(Flow.PASSWORD_RESET, user);
    rejectNotification = true;
    var error = assertThrows(IllegalStateException.class, () -> recovery.issueLink(user.value()));
    assertEquals("Notification failure", error.getMessage());
    assertTrue(keys.matches(user, key));
    assertTrue(credentials.hasPassword(user));
    assertTrue(context.getBean(PasskeyRepository.class).hasAny(user));
    assertEquals(secret, totp.get(user).orElseThrow().secret());
    assertTrue(changes.get(change, user).isPresent());
    assertEquals(user, tokens.getUserOfValidToken(token).orElseThrow());
    assertTrue(settings.isEmailRecoveryEnabled(user));
    assertEquals(0, credentials.sessions(user).generation());
    assertEquals(2, queued());
    rejectNotification = false;
    var issued = issue();
    assertFalse(keys.matches(user, key));
    assertFalse(credentials.hasPassword(user));
    assertFalse(context.getBean(PasskeyRepository.class).hasAny(user));
    assertTrue(totp.get(user).isEmpty());
    assertTrue(changes.get(change, user).isEmpty());
    assertTrue(tokens.getUserOfValidToken(token).isEmpty());
    assertFalse(settings.isEmailRecoveryEnabled(user));
    assertTrue(settings.emailRecoveryRequiresVerification(user));
    assertEquals(1, credentials.sessions(user).generation());
    assertEquals(0, queued());
    assertTrue(recovery.isValid(issued));
  }

  @Test
  void eitherTheWholeRedemptionCommitsOnceOrTheLinkCanBeRetried() throws Exception {
    String token = issue();
    rejectNotification = true;
    assertThrows(IllegalStateException.class, () -> recovery.redeem(token));
    assertTrue(recovery.isValid(token));
    assertEquals(1, credentials.sessions(user).generation());
    rejectNotification = false;
    var start = recovery.redeem(token);
    assertEquals(user, start.userId());
    assertEquals(2, start.generation());
    assertFalse(recovery.isValid(token));
    assertThrows(TokenNotFoundRuntimeException.class, () -> recovery.redeem(token));
  }

  @Test
  void concurrentRedemptionsStartOnlyOneSetup() throws Exception {
    var token = issue();
    var start = new CyclicBarrier(2);
    Callable<Boolean> redeem =
        () -> {
          start.await(10, TimeUnit.SECONDS);
          try {
            recovery.redeem(token);
            return true;
          } catch (TokenNotFoundRuntimeException invalid) {
            return false;
          }
        };
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first = pool.submit(redeem);
      var second = pool.submit(redeem);
      assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
    }
    assertEquals(2, credentials.sessions(user).generation());
    assertFalse(recovery.isValid(token));
  }

  @Test
  void promotionAfterIssuancePreventsRedemption() throws Exception {
    var token = issue();
    admins.setAdmin(user, true);
    assertFalse(recovery.isValid(token));
    assertThrows(TokenNotFoundRuntimeException.class, () -> recovery.redeem(token));
  }

  @Test
  void aMemberCanRetryTheRecoveryKeyUntilNewCredentialsAreSaved() {
    actors.signOut();
    var key = RecoveryKey.generate();
    var use = context.getBean(RecoveryKeyUse.class);
    keys.save(user, key);
    assertTrue(use.use(user, RecoveryKey.generate()).isEmpty());
    assertTrue(use.use(admin, key).isEmpty());
    assertEquals(1, use.use(user, key).orElseThrow().generation());
    assertTrue(keys.matches(user, key));
    assertEquals(2, use.use(user, key).orElseThrow().generation());
  }

  private String issue() throws Exception {
    var link = recovery.issueLink(user.value());
    actors.signOut();
    var prefix = "https://gamma.example.org/admin-recovery?token=";
    assertTrue(link.startsWith(prefix));
    return link.substring(prefix.length());
  }
}
