package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.registration.AccountRegistration;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import it.chalmers.gamma.app.user.registration.PendingRegistrationRepository;
import it.chalmers.gamma.app.user.registration.RegistrationFacade;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RegistrationEmailConfirmationTest {

  private final List<Challenge> challenges = new ArrayList<>();
  private static final String TOKEN = "registration-token";
  private static final String EMAIL = "new.person@example.org";
  private static final String PASSWORD = "a-good-password-1337";
  private static final AccountRegistration.NewUserByCode DETAILS =
      new AccountRegistration.NewUserByCode(PASSWORD, "newbie", "New", "Person", 2020, "EN");

  private boolean failCreation;
  private boolean failCleanup;
  private final List<String[]> mails = new ArrayList<>();
  private final List<Duration> usableFor = new ArrayList<>();
  private final List<Object[]> created = new ArrayList<>();
  private final List<String> usedTokens = new ArrayList<>();
  private final Map<String, Long> counts = new HashMap<>();
  private final Map<String, PendingRegistration> stored = new HashMap<>();
  private Runnable beforeUpdate = () -> {};
  private boolean failSave;
  private final List<Challenge> cancelled = new ArrayList<>();
  private Optional<Object> existingAccount = Optional.empty();
  private boolean tokenValid = true;
  private boolean holdable = true;
  private Instant linkExpiresAt = Instant.now().plus(Duration.ofMinutes(15));
  private RegistrationFacade facade;

  @BeforeEach
  void setUp() {
    UserRepository users =
        stub(
            UserRepository.class,
            (name, args) ->
                switch (name) {
                  case "findId" -> this.existingAccount;
                  case "create" -> {
                    if (failCreation) throw new IllegalStateException();
                    this.created.add(args);
                    yield null;
                  }
                  default -> throw new AssertionError(name);
                });
    UserActivationRepository activations =
        stub(
            UserActivationRepository.class,
            (name, args) ->
                switch (name) {
                  case "isTokenValid" -> this.tokenValid;
                  case "validUntil" -> tokenValid ? Optional.of(linkExpiresAt) : Optional.empty();
                  case "hold" ->
                      this.tokenValid && this.holdable
                          ? Optional.of(new Cid("newcid"))
                          : Optional.empty();
                  case "useToken" -> {
                    if (!this.tokenValid) {
                      yield Optional.empty();
                    }
                    this.tokenValid = false;
                    this.usedTokens.add(args[0].toString());
                    yield Optional.of(new Cid("newcid"));
                  }
                  case "removeActivation" -> null;
                  default -> throw new AssertionError(name);
                });
    AllowListRepository allowList = stub(AllowListRepository.class, (name, args) -> null);
    MailService mail =
        stub(
            MailService.class,
            (name, args) -> {
              if (name.equals("cancelChallenge")) {
                this.cancelled.add((Challenge) args[0]);
                return null;
              }
              assertEquals("sendChallenge", name);
              this.challenges.add((Challenge) args[0]);
              this.mails.add(new String[] {(String) args[1], (String) args[3]});
              this.usableFor.add((Duration) args[4]);
              return null;
            });
    ThrottlingService throttling =
        new ThrottlingService(null) {
          @Override
          public long count(String key) {
            return counts.merge(key, 1L, Long::sum);
          }

          @Override
          public void uncount(String key) {
            counts.merge(key, -1L, Long::sum);
          }
        };
    PendingRegistrationRepository pendingRegistrations =
        new PendingRegistrationRepository() {
          @Override
          public void save(String id, PendingRegistration pending) {
            if (failSave)
              throw new org.springframework.dao.DataAccessResourceFailureException("test");
            stored.put(id, pending);
          }

          @Override
          public Optional<PendingRegistration> get(String id) {
            return Optional.ofNullable(stored.get(id));
          }

          @Override
          public boolean replaceCode(String id, SentCode expected, SentCode replacement) {
            if (!current(id, expected)) return false;
            stored.computeIfPresent(id, (key, pending) -> pending.withCode(replacement));
            return true;
          }

          @Override
          public boolean confirmEmail(String id, SentCode expected) {
            if (!current(id, expected)) return false;
            stored.computeIfPresent(id, (key, pending) -> pending.withEmailConfirmed());
            return true;
          }

          private boolean current(String id, SentCode expected) {
            beforeUpdate.run();
            beforeUpdate = () -> {};
            var pending = stored.get(id);
            return pending != null && !pending.emailConfirmed() && pending.code().equals(expected);
          }

          @Override
          public void delete(String id) {
            if (failCleanup)
              throw new org.springframework.dao.DataAccessResourceFailureException("test");
            stored.remove(id);
          }
        };

    this.facade =
        new RegistrationFacade(
            new AccessGuard(new TestActor(), null),
            activations,
            users,
            throttling,
            new AccountRegistration(
                activations, allowList, users, mail, "https://gamma.example.org"),
            pendingRegistrations,
            () -> true);
  }

  private String mailedCode() {
    String body = this.mails.getLast()[1];
    return body.lines()
        .map(String::strip)
        .filter(l -> l.matches("\\d{6}"))
        .findFirst()
        .orElseThrow();
  }

  private String wrongCode() {
    return mailedCode().equals("000000") ? "111111" : "000000";
  }

  private void allowResendNow(String id) {
    PendingRegistration pending = this.stored.get(id);
    this.stored.put(
        id,
        pending.withCode(
            new SentCode(pending.code().code(), pending.code().sentAt().minusSeconds(60))));
  }

  @Test
  void theEmailIsAllThatIsKeptWhileWaitingForTheCode() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    assertEquals(1, this.mails.size());
    assertEquals(EMAIL, this.mails.getLast()[0]);
    PendingRegistration pending = this.stored.get(id);
    assertEquals(EMAIL, pending.email());
    assertFalse(pending.emailConfirmed());
    assertFalse(pending.toString().contains(EMAIL));
    assertFalse(pending.toString().contains(mailedCode()));
    assertNotEquals(TOKEN, id);
    assertTrue(id.length() >= 64);
  }

  @Test
  void theEmailIsKeptNoLongerThanTheLink() throws Exception {
    this.linkExpiresAt = Instant.now().plus(Duration.ofMinutes(3));

    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    assertEquals(this.linkExpiresAt, this.stored.get(id).expiresAt());
  }

  @Test
  void aCodeIsMailedNoLongerThanTheRegistrationItConfirmsCanBeFinished() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    assertTrue(this.mails.getLast()[1].contains("The code is valid for 10 minutes."));
    assertFalse(this.usableFor.getLast().compareTo(Duration.ofMinutes(10)) > 0);
    assertTrue(this.usableFor.getLast().compareTo(Duration.ofMinutes(9)) > 0);

    PendingRegistration pending = this.stored.get(id);
    this.stored.put(
        id,
        new PendingRegistration(
            pending.token(),
            pending.email(),
            new SentCode(pending.code().code(), pending.code().sentAt().minusSeconds(60)),
            false,
            Instant.now().plus(Duration.ofMinutes(3))));
    this.facade.resendRegistrationCode(id);

    assertTrue(this.mails.getLast()[1].contains("The code is valid for 3 minutes."));
    assertFalse(this.usableFor.getLast().compareTo(Duration.ofMinutes(3)) > 0);
    assertTrue(this.usableFor.getLast().compareTo(Duration.ofMinutes(2)) > 0);
  }

  @Test
  void theEmailIsKeptAtMostFifteenMinutes() throws Exception {
    this.linkExpiresAt = Instant.now().plus(Duration.ofHours(1));

    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    assertFalse(
        this.stored
            .get(id)
            .expiresAt()
            .isAfter(Instant.now().plus(RegistrationFacade.REGISTRATION_VALIDITY)));
  }

  @Test
  void noAccountCanBeCreatedBeforeTheEmailIsConfirmed() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    assertThrows(
        RegistrationFacade.EmailNotConfirmedException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertThrows(
        RegistrationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.confirmRegistrationEmail(id, wrongCode()));
    assertThrows(
        RegistrationFacade.EmailNotConfirmedException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertEquals(List.of(), this.created);
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void theConfirmedEmailIsTheOneTheAccountGets() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.facade.confirmRegistrationEmail(id, mailedCode());

    assertTrue(this.facade.pendingRegistration(id).orElseThrow().emailConfirmed());
    AccountRegistration.Registered registered =
        this.facade.createAccount(id, DETAILS, PASSWORD, true);

    assertTrue(registered.withPassword());
    assertEquals(1, this.created.size());
    GammaUser user = (GammaUser) this.created.getFirst()[0];
    assertEquals(EMAIL, user.extended().email().value());
    assertEquals(new Cid("newcid"), user.cid());
    assertEquals("newbie", user.nick().value());
    assertEquals(new UnencryptedPassword(PASSWORD), this.created.getFirst()[1]);
    assertEquals(1, this.usedTokens.size());
    assertEquals(
        List.of(
            new Challenge(Flow.ACTIVATION, "newcid"), new Challenge(Flow.REGISTRATION, "newcid")),
        cancelled);
    assertTrue(this.stored.isEmpty());
    assertThrows(
        RegistrationFacade.RegistrationGoneException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
  }

  @Test
  void aPasskeyAccountHasNoPassword() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.facade.confirmRegistrationEmail(id, mailedCode());

    AccountRegistration.Registered registered =
        this.facade.createAccount(
            id,
            new AccountRegistration.NewUserByCode(null, "newbie", "New", "Person", 2020, "EN"),
            "",
            true);

    assertFalse(registered.withPassword());
    assertEquals(null, this.created.getFirst()[1]);
  }

  @Test
  void badDetailsLeaveTheLinkAndTheConfirmedEmailAsTheyWere() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.facade.confirmRegistrationEmail(id, mailedCode());

    assertThrows(
        RuntimeException.class,
        () ->
            this.facade.createAccount(
                id,
                new AccountRegistration.NewUserByCode(PASSWORD, "", "New", "Person", 2020, "EN"),
                PASSWORD,
                true));

    assertTrue(this.stored.containsKey(id));
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void aNewCodeReplacesTheOldOne() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    String firstCode = mailedCode();
    allowResendNow(id);
    this.facade.resendRegistrationCode(id);
    String secondCode = mailedCode();
    if (firstCode.equals(secondCode)) {
      return;
    }

    assertEquals(2, this.mails.size());
    var challenge = new Challenge(Flow.REGISTRATION, "newcid");
    assertEquals(List.of(challenge, challenge), this.challenges);
    assertEquals(EMAIL, this.mails.getLast()[0]);
    assertThrows(
        RegistrationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.confirmRegistrationEmail(id, firstCode));
    this.facade.confirmRegistrationEmail(id, secondCode);
    assertTrue(this.stored.get(id).emailConfirmed());
  }

  @Test
  void aResendOvertakenByAnotherKeepsTheCodeThatWasMailed() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    allowResendNow(id);
    this.facade.resendRegistrationCode(id);
    String mailed = mailedCode();
    long counted = this.counts.values().stream().mapToLong(Long::longValue).sum();
    PendingRegistration delivered = stored.get(id);
    beforeUpdate = () -> stored.put(id, delivered);
    allowResendNow(id);

    this.facade.resendRegistrationCode(id);

    assertEquals(2, this.mails.size());
    assertEquals(counted, this.counts.values().stream().mapToLong(Long::longValue).sum());
    this.facade.confirmRegistrationEmail(id, mailed);
    assertTrue(this.stored.get(id).emailConfirmed());
  }

  @Test
  void aFailedSaveCannotMailACodeWithoutARegistration() {
    failSave = true;
    assertThrows(
        org.springframework.dao.DataAccessResourceFailureException.class,
        () -> facade.startRegistration(TOKEN, EMAIL, Optional.empty()));
    assertTrue(mails.isEmpty());
    assertTrue(stored.isEmpty());
  }

  @Test
  void aCodeReplacedDuringConfirmationIsNoLongerAccepted() throws Exception {
    var id = facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    var previous = mailedCode();
    var next = new SentCode(wrongCode(), Instant.now());
    beforeUpdate = () -> stored.put(id, stored.get(id).withCode(next));
    assertThrows(
        RegistrationFacade.WrongRegistrationCodeException.class,
        () -> facade.confirmRegistrationEmail(id, previous));
    assertFalse(stored.get(id).emailConfirmed());
    facade.confirmRegistrationEmail(id, next.code());
    assertTrue(stored.get(id).emailConfirmed());
  }

  @Test
  void confirmationAndResendCannotRecreateADiscardedRegistration() throws Exception {
    var first = facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    beforeUpdate = () -> stored.remove(first);
    assertThrows(
        RegistrationFacade.RegistrationGoneException.class,
        () -> facade.confirmRegistrationEmail(first, mailedCode()));
    var second = facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    allowResendNow(second);
    beforeUpdate = () -> stored.remove(second);
    assertThrows(
        RegistrationFacade.RegistrationGoneException.class,
        () -> facade.resendRegistrationCode(second));
    assertTrue(stored.isEmpty());
    assertEquals(2, mails.size());
  }

  @Test
  void anAbandonedRegistrationWithdrawsItsUndeliveredCode() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    this.facade.discardRegistration(id);

    assertEquals(List.of(new Challenge(Flow.REGISTRATION, "newcid")), this.cancelled);
  }

  @Test
  void startingOverWithdrawsTheEarlierCodeBeforeTheNewOneIsMailed() throws Exception {
    String first = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.challenges.clear();

    String second = this.facade.startRegistration(TOKEN, "other@example.org", Optional.of(first));

    var code = new Challenge(Flow.REGISTRATION, "newcid");
    assertEquals(List.of(code), this.cancelled);
    assertEquals(List.of(code), this.challenges);
    assertEquals(Set.of(second), this.stored.keySet());
    assertEquals("other@example.org", this.mails.getLast()[0]);
  }

  @Test
  void aCodeIsNotMailedForALinkWithdrawnWhileItsRegistrationWasStarted() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    allowResendNow(id);
    this.holdable = false;

    assertThrows(
        RegistrationFacade.RegistrationGoneException.class,
        () -> this.facade.resendRegistrationCode(id));
    assertThrows(
        UserActivationRepository.TokenNotActivatedRuntimeException.class,
        () -> this.facade.startRegistration(TOKEN, EMAIL, Optional.empty()));

    assertEquals(1, this.mails.size());
    assertTrue(this.stored.isEmpty());
  }

  @Test
  void aNewCodeCantBeAskedForRightAway() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    assertThrows(
        RegistrationFacade.ResendTooSoonException.class,
        () -> this.facade.resendRegistrationCode(id));
    assertEquals(1, this.mails.size());
  }

  @Test
  void tooManyWrongCodesDeleteTheEmailAndEndTheLink() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    String code = mailedCode();
    String wrong = wrongCode();

    for (int i = 0; i < RegistrationFacade.MAX_WRONG_REGISTRATION_CODES; i++) {
      assertThrows(
          RegistrationFacade.WrongRegistrationCodeException.class,
          () -> this.facade.confirmRegistrationEmail(id, wrong));
    }

    assertThrows(
        RegistrationFacade.TooManyWrongRegistrationCodesException.class,
        () -> this.facade.confirmRegistrationEmail(id, code));
    assertTrue(this.stored.isEmpty());
    assertFalse(this.tokenValid);
  }

  @Test
  void theCodesMailedPerRegistrationLinkAreLimited() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    for (int i = 1; i < RegistrationFacade.MAX_REGISTRATION_CODES; i++) {
      allowResendNow(id);
      this.facade.resendRegistrationCode(id);
    }
    allowResendNow(id);

    assertThrows(
        RegistrationFacade.TooManyRegistrationCodesException.class,
        () -> this.facade.resendRegistrationCode(id));
    assertThrows(
        RegistrationFacade.TooManyRegistrationCodesException.class,
        () -> this.facade.startRegistration(TOKEN, "other@example.org", Optional.empty()));
    assertEquals(RegistrationFacade.MAX_REGISTRATION_CODES, this.mails.size());
  }

  @Test
  void aRegistrationWhoseLinkExpiredIsHiddenAndDeletedByItsNextStep() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.facade.confirmRegistrationEmail(id, mailedCode());
    this.tokenValid = false;

    assertEquals(Optional.empty(), this.facade.pendingRegistration(id));
    assertTrue(this.cancelled.isEmpty());
    assertThrows(
        RegistrationFacade.RegistrationGoneException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertTrue(this.stored.isEmpty());
    assertEquals(List.of(), this.created);
  }

  @Test
  void failedCreationDoesNotDiscardTheConfirmedRegistration() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.facade.confirmRegistrationEmail(id, mailedCode());
    failCreation = true;
    assertThrows(
        IllegalStateException.class, () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertTrue(stored.get(id).emailConfirmed());
    assertTrue(cancelled.isEmpty());
  }

  @Test
  void failureToClearConsumedRegistrationCannotRepeatOrUndoCreation() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.facade.confirmRegistrationEmail(id, mailedCode());
    failCleanup = true;
    this.facade.createAccount(id, DETAILS, PASSWORD, true);
    assertTrue(stored.containsKey(id));
    failCleanup = false;
    assertThrows(
        RegistrationFacade.RegistrationGoneException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertTrue(stored.isEmpty());
    assertEquals(1, created.size());
  }

  @Test
  void cancellingDeletesTheEmailAndEndsTheLink() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());

    this.facade.cancelRegistration(id);

    assertTrue(this.stored.isEmpty());
    assertFalse(this.tokenValid);
    assertEquals(Optional.empty(), this.facade.pendingRegistration(id));
  }

  @Test
  void cancellingAfterTheLinkExpiredStillDeletesTheEmail() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL, Optional.empty());
    this.tokenValid = false;

    this.facade.cancelRegistration(id);

    assertTrue(this.stored.isEmpty());
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void anEmailInUseIsRefusedBeforeAnythingIsMailedOrKept() {
    this.existingAccount = Optional.of(new Object());

    assertThrows(
        AccountRegistration.RegistrationConflictException.class,
        () -> this.facade.startRegistration(TOKEN, EMAIL, Optional.empty()));
    assertEquals(List.of(), this.mails);
    assertTrue(this.stored.isEmpty());
  }

  private interface Handler {
    Object handle(String name, Object[] args);
  }

  @SuppressWarnings("unchecked")
  private static <T> T stub(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method.getName(), args));
  }
}
