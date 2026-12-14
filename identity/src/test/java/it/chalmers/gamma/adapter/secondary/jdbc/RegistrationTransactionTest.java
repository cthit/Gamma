package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.allowlist.AllowListRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcAccountSecurity;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserActivationRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserRepositoryAdapter;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.activation.domain.UserActivation;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.activation.domain.UserActivationToken;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.registration.AccountRegistration;
import it.chalmers.gamma.app.user.registration.AccountRegistration.NewUserByCode;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

class RegistrationTransactionTest extends PostgresTest {
  private final Cid cid = new Cid("newbie");
  private final NewUserByCode details =
      new NewUserByCode("a-good-password-1337", "Newbie", "Test", "Person", 2020, "EN");
  private AccountRegistration registration;
  private UserActivationRepository activations;
  private UserRepository accounts;
  private TransactionTemplate tx;
  private Runnable beforeCancel;

  @Override
  protected void configure() {
    context.registerBean(MasterSecret.class, () -> new MasterSecret(new byte[MasterSecret.BYTES]));
    context.registerBean(
        PasswordEncoder.class, PasswordEncoderFactories::createDelegatingPasswordEncoder);
    context.register(QueuedMail.class);
    context.register(
        AccountQueries.class,
        JdbcAccountSecurity.class,
        UserRepositoryAdapter.class,
        UserActivationRepositoryAdapter.class,
        AllowListRepositoryAdapter.class,
        NotificationOutbox.class,
        AccountRegistration.class);
  }

  @BeforeEach
  void prepare() {
    db.execute("TRUNCATE g_allow_list CASCADE");
    beforeCancel = () -> {};
    context.getBean(QueuedMail.class).beforeCancel =
        challenge -> {
          if (challenge.flow() == Flow.ACTIVATION) beforeCancel.run();
        };
    registration = context.getBean(AccountRegistration.class);
    activations = context.getBean(UserActivationRepository.class);
    accounts = context.getBean(UserRepository.class);
    tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
  }

  private PendingRegistration invite(Cid invitee, String email) throws Exception {
    context.getBean(AllowListRepository.class).allow(invitee);
    var token = activations.createActivationToken(invitee).orElseThrow();
    var mail = context.getBean(MailService.class);
    mail.sendChallenge(
        new Challenge(Flow.ACTIVATION, invitee.value()),
        email,
        "Activation",
        token.value(),
        UserActivation.LIFETIME);
    mail.sendChallenge(
        new Challenge(Flow.REGISTRATION, invitee.value()),
        email,
        "Registration",
        "code",
        UserActivation.LIFETIME);
    return new PendingRegistration(
        token.value(),
        email,
        SentCode.generate(),
        true,
        Instant.now().plus(UserActivation.LIFETIME));
  }

  private int deliveries() {
    return db.queryForObject("SELECT count(*) FROM g_notification_outbox", Integer.class);
  }

  @Test
  void registeringBeforeAReplacementHoldsTheInvitationUntilAccountAndMailCommit() throws Exception {
    var pending = invite(cid, "newbie@example.org");
    var consumed = new CompletableFuture<Void>();
    var resume = new CompletableFuture<Void>();
    beforeCancel =
        () -> {
          consumed.complete(null);
          resume.orTimeout(10, TimeUnit.SECONDS).join();
        };
    try (var pool = Executors.newFixedThreadPool(2)) {
      var completed = pool.submit(() -> registration.register(pending, details));
      var checked = new CompletableFuture<Boolean>();
      try {
        consumed.get(10, TimeUnit.SECONDS);
        assertTrue(accounts.findId(cid).isEmpty());
        assertEquals(2, deliveries());
        var replacement =
            pool.submit(() ->
                tx.executeWithoutResult(status -> {
                  var available =
                      db.queryForList(
                          "SELECT cid FROM g_allow_list WHERE cid=? FOR KEY SHARE SKIP LOCKED",
                          String.class,
                          cid.value());
                  checked.complete(available.isEmpty());
                  registration.activate(cid);
                }));
        assertTrue(checked.get(10, TimeUnit.SECONDS));
        resume.complete(null);
        assertEquals(
            completed.get(10, TimeUnit.SECONDS).userId(),
            accounts.findId(cid).orElseThrow().value());
        replacement.get(10, TimeUnit.SECONDS);
      } finally {
        resume.complete(null);
      }
    }
    assertFalse(registration.canActivate(cid));
    assertTrue(activations.getAll().isEmpty());
    assertEquals(0, deliveries());
  }

  @Test
  void replacementBeforeRegistrationPreservesTheNewTokenAndRejectsTheOldForm() throws Exception {
    var pending = invite(cid, "newbie@example.org");
    var replaced = new CompletableFuture<Void>();
    var resume = new CompletableFuture<Void>();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var replacement =
          pool.submit(() ->
              tx.executeWithoutResult(status -> {
                registration.activate(cid);
                replaced.complete(null);
                resume.orTimeout(10, TimeUnit.SECONDS).join();
              }));
      try {
        replaced.get(10, TimeUnit.SECONDS);
        var started = new CompletableFuture<Void>();
        var registering =
            pool.submit(() ->
                tx.executeWithoutResult(status -> {
                  assertTrue(activations.isTokenValid(new UserActivationToken(pending.token())));
                  started.complete(null);
                  registration.register(pending, details);
                }));
        started.get(10, TimeUnit.SECONDS);
        resume.complete(null);
        replacement.get(10, TimeUnit.SECONDS);
        var failure =
            assertThrows(ExecutionException.class, () -> registering.get(10, TimeUnit.SECONDS));
        assertInstanceOf(
            UserActivationRepository.TokenNotActivatedRuntimeException.class, failure.getCause());
      } finally {
        resume.complete(null);
      }
    }
    assertTrue(accounts.findId(cid).isEmpty());
    assertTrue(registration.canActivate(cid));
    assertFalse(activations.isTokenValid(new UserActivationToken(pending.token())));
    assertEquals(1, activations.getAll().size());
    assertEquals(1, deliveries());
    assertFalse(codeQueued());
  }

  @Test
  void onlyOneRegistrationCanClaimAnAddressRegardlessOfCase() throws Exception {
    var other = new Cid("second");
    var left = invite(cid, "First.Last@Example.org");
    var right = invite(other, "first.last@example.ORG");
    try (var pool = Executors.newFixedThreadPool(2)) {
      var start = new CyclicBarrier(2);
      var first = pool.submit(() -> register(start, cid, left));
      var second = pool.submit(() -> register(start, other, right));
      var outcomes = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
      assertEquals(1, outcomes.stream().filter(Optional::isPresent).count());
      var winner = outcomes.stream().flatMap(Optional::stream).findFirst().orElseThrow();
      var lookup = context.getBean(AccountQueries.class);
      for (String spelling : List.of(left.email(), right.email(), "FIRST.LAST@example.org")) {
        assertEquals(Optional.of(winner), accounts.findId(new Email(spelling)));
        assertEquals(winner, lookup.credentials(spelling).orElseThrow().user());
      }
    }
    assertEquals(1, activations.getAll().size());
    assertEquals(2, deliveries());
    var remaining = activations.getAll().getFirst().cid();
    assertTrue(registration.canActivate(remaining));
    assertTrue(accounts.findId(remaining).isEmpty());
  }

  private Optional<UserId> register(CyclicBarrier start, Cid cid, PendingRegistration pending)
      throws Exception {
    start.await(5, TimeUnit.SECONDS);
    try {
      return Optional.of(new UserId(registration.register(pending, details).userId()));
    } catch (AccountRegistration.RegistrationConflictException conflict) {
      return Optional.empty();
    }
  }

  @Test
  void concurrentEmailChangesCannotSplitAnIdentityAcrossAccounts() throws Exception {
    var firstEmail = new Email("Alice@example.net");
    var secondEmail = new Email("alice@EXAMPLE.net");
    db.update("UPDATE g_user SET locked=false WHERE user_id=?", hidden.value());
    try (var pool = Executors.newFixedThreadPool(2)) {
      var start = new CyclicBarrier(2);
      var left =
          pool.submit(() -> changeEmail(start, user, new Email("alice@example.org"), firstEmail));
      var right =
          pool.submit(
              () -> changeEmail(start, hidden, new Email("bruno@example.org"), secondEmail));
      var changed = left.get(10, TimeUnit.SECONDS);
      assertNotEquals(changed, right.get(10, TimeUnit.SECONDS));
      var winner = changed ? user : hidden;
      assertEquals(Optional.of(winner), accounts.findId(firstEmail));
      assertEquals(Optional.of(winner), accounts.findId(secondEmail));
      assertEquals(
          changed ? firstEmail.value() : secondEmail.value(),
          db.queryForObject(
              "SELECT email FROM g_user WHERE user_id=?", String.class, winner.value()));
    }
  }

  private boolean changeEmail(CyclicBarrier start, UserId id, Email old, Email next)
      throws Exception {
    start.await(5, TimeUnit.SECONDS);
    try {
      accounts.setEmail(id, old, next);
      return true;
    } catch (UserRepository.EmailAlreadyInUseException conflict) {
      return false;
    }
  }

  @Test
  void failedMailCancellationRollsBackAccountCreationAndLeavesTheInvitationUsable()
      throws Exception {
    var pending = invite(cid, "newbie@example.org");
    beforeCancel =
        () -> {
          throw new IllegalStateException("Outbox unavailable");
        };
    assertThrows(IllegalStateException.class, () -> registration.register(pending, details));
    assertTrue(activations.isTokenValid(new UserActivationToken(pending.token())));
    assertTrue(registration.canActivate(cid));
    assertTrue(accounts.findId(cid).isEmpty());
    assertEquals(2, deliveries());
    beforeCancel = () -> {};
    context.getBean(QueuedMail.class).beforeCancel =
        challenge -> {
          if (challenge.flow() == Flow.ACTIVATION) beforeCancel.run();
        };
    registration.register(pending, details);
    assertEquals(0, deliveries());
  }

  private boolean codeQueued() {
    return db.queryForObject(
            "SELECT count(*) FROM g_notification_outbox WHERE challenge_id=?",
            Integer.class,
            UUID.nameUUIDFromBytes(
                (Flow.REGISTRATION + "|" + cid.value()).getBytes(StandardCharsets.UTF_8)))
        == 1;
  }

  private void withdraw(Flow flow) {
    context.getBean(MailService.class).cancelChallenge(new Challenge(flow, cid.value()));
  }

  @Test
  void aCodeIsOnlyMailedForALiveActivationAndIsWithdrawnWithIt() throws Exception {
    var pending = invite(cid, "newbie@example.org");
    withdraw(Flow.REGISTRATION);
    assertTrue(registration.mailCode(pending));
    assertTrue(codeQueued());

    registration.activate(cid);
    assertFalse(codeQueued());
    assertFalse(registration.mailCode(pending));
    assertFalse(codeQueued());
    assertEquals(1, deliveries());

    var replacement = activations.createActivationToken(cid).orElseThrow();
    var again =
        new PendingRegistration(
            replacement.value(),
            "newbie@example.org",
            SentCode.generate(),
            false,
            Instant.now().plus(UserActivation.LIFETIME));
    assertTrue(registration.mailCode(again));
    assertTrue(codeQueued());
    registration.cancel(replacement);
    assertEquals(0, deliveries());
    assertFalse(registration.mailCode(again));
    assertEquals(0, deliveries());
  }

  @Test
  void anActivationRemovedWhileItsCodeIsBeingMailedLeavesNoCodeQueued() throws Exception {
    var pending = invite(cid, "newbie@example.org");
    var mailed = new CompletableFuture<Void>();
    var resume = new CompletableFuture<Void>();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var mailing =
          pool.submit(() ->
              tx.execute(status -> {
                boolean sent = registration.mailCode(pending);
                mailed.complete(null);
                resume.orTimeout(10, TimeUnit.SECONDS).join();
                return sent;
              }));
      try {
        mailed.get(10, TimeUnit.SECONDS);
        var removal =
            pool.submit(() ->
                tx.executeWithoutResult(status -> {
                  activations.removeActivation(cid);
                  withdraw(Flow.ACTIVATION);
                  withdraw(Flow.REGISTRATION);
                }));
        assertThrows(TimeoutException.class, () -> removal.get(500, TimeUnit.MILLISECONDS));
        resume.complete(null);
        assertTrue(mailing.get(10, TimeUnit.SECONDS));
        removal.get(10, TimeUnit.SECONDS);
      } finally {
        resume.complete(null);
      }
    }
    assertEquals(0, deliveries());
    assertFalse(registration.mailCode(pending));
    assertEquals(0, deliveries());
  }
}
