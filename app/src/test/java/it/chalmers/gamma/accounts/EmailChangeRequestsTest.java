package it.chalmers.gamma.accounts;
import it.chalmers.gamma.signin.UserEmailChangeRepositoryAdapter;
import it.chalmers.gamma.signin.EmailChangeRepository;


import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.mail.LinkDeliveryLimit;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.AccountQueries;
import it.chalmers.gamma.people.JdbcProfileQueries;
import it.chalmers.gamma.people.ProfilePolicy;
import it.chalmers.gamma.people.ProfileVisibility;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.people.UserRepositoryAdapter;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.ThrottlingService;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.JdbcAccountSecurity;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoverySettings;
import it.chalmers.gamma.people.UnencryptedPassword;
import it.chalmers.gamma.testing.PostgresTest;
import it.chalmers.gamma.testing.TestActor;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class EmailChangeRequestsTest extends PostgresTest {
  private final TestActor actors = new TestActor();
  private long generation;

  private final List<String> sent = new ArrayList<>();
  private EmailChangeRepository links;
  private LinkDeliveryLimit deliveryLimit;
  private UserEmailChangeFacade changes;
  private boolean failDelivery;

  @Override
  protected void configure() {
    context.registerBean(
        PasswordEncoder.class, PasswordEncoderFactories::createDelegatingPasswordEncoder);
    context.registerBean(
        ProfilePolicy.class, () -> new ProfilePolicy(actors, (ids, client) -> java.util.Set.of()));
    context.registerBean(UserEmailChangeFacade.class, this::emailChanges);
    context.register(
        AccountQueries.class,
        UserRepositoryAdapter.class,
        JdbcAccountSecurity.class,
        UserEmailChangeRepositoryAdapter.class);
  }

  @BeforeEach
  void signIn() {
    sent.clear();
    failDelivery = false;
    deliveryLimit = () -> true;
    links = context.getBean(EmailChangeRepository.class);
    var account =
        context
            .getBean(AccountQueries.class)
            .findById(user.value())
            .orElseThrow()
            .authenticatedProfile();
    actors.signIn(account.id(), false);
    generation = context.getBean(CredentialRepository.class).sessions(user).generation();
    changes = context.getBean(UserEmailChangeFacade.class);
  }

  private UserEmailChangeFacade emailChanges() {
    var guard = new AccessGuard(actors, null);
    var mail =
        new MailService() {
          public void sendChallenge(
              Challenge challenge, String email, String subject, String body, Duration usableFor) {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(new Challenge(Flow.EMAIL_CHANGE, user.value().toString()), challenge);
            if (failDelivery) throw new IllegalStateException("Outbox unavailable");
            sent.add(email);
          }

          public void cancelChallenge(Challenge challenge) {
            assertEquals(Flow.EMAIL_CHANGE, challenge.flow());
          }

          public void sendSecurityNotification(String to, String subject, String body) {
            fail();
          }
        };
    var attempts =
        new ThrottlingService(null) {
          @Override
          public boolean canProceed(String key, int maxPerDay) {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return true;
          }
        };
    var credentials = context.getBean(CredentialRepository.class);
    var recent =
        new RecentSignIn() {
          public boolean isRecent() {
            return true;
          }

          public boolean isCurrent() {
            return !credentials.isLocked(user)
                && credentials.sessions(user).generation() == generation;
          }
        };
    return new UserEmailChangeFacade(
        guard,
        context.getBean(UserRepository.class),
        credentials,
        context.getBean(RecoverySettings.class),
        context.getBean(EmailChangeRepository.class),
        mail,
        attempts,
        recent,
        new TransactionTemplate(context.getBean(JdbcTransactionManager.class)),
        () -> {
          assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
          return deliveryLimit.reserve();
        },
        "https://gamma.example");
  }

  @Test
  void aHiddenAccountStillOwnsItsAddressAtRequestAndConfirmation() {
    var other = new Email("bruno@example.org");
    assertTrue(
        new JdbcProfileQueries(db, context.getBean(ProfileVisibility.class))
            .publicProfile(hidden)
            .isEmpty());
    deliveryLimit = () -> fail("A taken address must not consume a delivery slot");
    assertThrows(
        UserEmailChangeFacade.EmailAlreadyInUseException.class,
        () -> changes.requestEmailChange("Bruno@example.org", ""));
    var pending = links.create(user, other);
    assertThrows(
        UserEmailChangeFacade.EmailAlreadyInUseException.class,
        () -> changes.confirmEmailChange(pending.value()));
    assertTrue(links.get(pending, user).isPresent());
    assertTrue(sent.isEmpty());
  }

  @Test
  void aCredentialChangeInvalidatesTheConfirmationBeforeIssuingALink() {
    deliveryLimit =
        () -> {
          context
              .getBean(CredentialRepository.class)
              .setPassword(user, new UnencryptedPassword("long enough password"));
          return true;
        };
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () -> changes.requestEmailChange("new@example.org", ""));
    assertTrue(sent.isEmpty());
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_email_change", Integer.class));
  }

  @Test
  void aRevocationWhileWaitingForTheDeliverySlotRejectsIssuance() {
    deliveryLimit =
        () -> {
          context.getBean(CredentialRepository.class).revokeSessions(user);
          return true;
        };
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () -> changes.requestEmailChange("new@example.org", ""));
    assertTrue(sent.isEmpty());
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_email_change", Integer.class));
  }

  @Test
  void aDeniedReservationOrQueueFailurePreservesTheLastUsableLink() throws Exception {
    var previous = links.create(user, new Email("previous@example.org"));
    deliveryLimit = () -> false;
    assertThrows(
        UserEmailChangeFacade.TooManyRequestsException.class,
        () -> changes.requestEmailChange("new@example.org", ""));
    assertTrue(links.get(previous, user).isPresent());
    assertTrue(sent.isEmpty());

    deliveryLimit = () -> true;
    failDelivery = true;
    assertThrows(
        IllegalStateException.class, () -> changes.requestEmailChange("new@example.org", ""));
    assertTrue(links.get(previous, user).isPresent());

    failDelivery = false;
    changes.requestEmailChange("new@example.org", "");
    assertTrue(links.get(previous, user).isEmpty());
    assertEquals(List.of("new@example.org"), sent);
  }
}
