package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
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
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import it.chalmers.gamma.app.user.registration.PendingRegistrationRepository;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RegistrationEmailConfirmationTest {

  private final List<Challenge> challenges = new ArrayList<>();
  private static final String TOKEN = "registration-token";
  private static final String EMAIL = "new.person@example.org";
  private static final String PASSWORD = "a-good-password-1337";
  private static final UserCreationFacade.NewUserByCode DETAILS =
      new UserCreationFacade.NewUserByCode(PASSWORD, "newbie", "New", "Person", 2020, "EN");

  private final List<String[]> mails = new ArrayList<>();
  private final List<Object[]> created = new ArrayList<>();
  private final List<String> usedTokens = new ArrayList<>();
  private final Map<String, Long> counts = new HashMap<>();
  private final Map<String, PendingRegistration> stored = new HashMap<>();
  private final Map<String, SentCode> justIssued = new HashMap<>();
  private final List<Challenge> cancelled = new ArrayList<>();
  private Optional<Object> existingAccount = Optional.empty();
  private boolean tokenValid = true;
  private Instant linkExpiresAt = Instant.now().plus(Duration.ofMinutes(15));
  private UserCreationFacade facade;

  @BeforeEach
  void setUp() {
    UserRepository users =
        stub(
            UserRepository.class,
            (name, args) ->
                switch (name) {
                  case "findId" -> this.existingAccount;
                  case "create" -> {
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
                  case "expiresAt" -> Optional.of(this.linkExpiresAt);
                  case "useToken" -> {
                    if (!this.tokenValid) {
                      throw new UserActivationRepository.TokenNotActivatedRuntimeException();
                    }
                    this.tokenValid = false;
                    this.usedTokens.add(args[0].toString());
                    yield new Cid("newcid");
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
            stored.put(id, pending);
          }

          @Override
          public Optional<PendingRegistration> get(String id) {
            return Optional.ofNullable(stored.get(id));
          }

          @Override
          public void replaceCode(String id, SentCode code) {
            stored.computeIfPresent(id, (key, pending) -> pending.withCode(code));
          }

          @Override
          public void confirmEmail(String id) {
            stored.computeIfPresent(id, (key, pending) -> pending.withEmailConfirmed());
          }

          @Override
          public void delete(String id) {
            stored.remove(id);
          }
        };

    this.facade =
        new UserCreationFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            mail,
            activations,
            users,
            throttling,
            allowList,
            pendingRegistrations,
            (scope, candidate) -> this.justIssued.getOrDefault(scope, candidate),
            org.springframework.transaction.support.TransactionOperations.withoutTransaction(),
            "https://gamma.example.org");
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
    String id = this.facade.startRegistration(TOKEN, EMAIL);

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

    String id = this.facade.startRegistration(TOKEN, EMAIL);

    assertEquals(this.linkExpiresAt, this.stored.get(id).expiresAt());
  }

  @Test
  void theEmailIsKeptAtMostFifteenMinutes() throws Exception {
    this.linkExpiresAt = Instant.now().plus(Duration.ofHours(1));

    String id = this.facade.startRegistration(TOKEN, EMAIL);

    assertFalse(
        this.stored
            .get(id)
            .expiresAt()
            .isAfter(Instant.now().plus(UserCreationFacade.REGISTRATION_VALIDITY)));
  }

  @Test
  void noAccountCanBeCreatedBeforeTheEmailIsConfirmed() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);

    assertThrows(
        UserCreationFacade.EmailNotConfirmedException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertThrows(
        UserCreationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.confirmRegistrationEmail(id, wrongCode()));
    assertThrows(
        UserCreationFacade.EmailNotConfirmedException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertEquals(List.of(), this.created);
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void theConfirmedEmailIsTheOneTheAccountGets() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    this.facade.confirmRegistrationEmail(id, mailedCode());

    assertTrue(this.facade.pendingRegistration(id).orElseThrow().emailConfirmed());
    UserCreationFacade.Registered registered =
        this.facade.createAccount(id, DETAILS, PASSWORD, true);

    assertTrue(registered.withPassword());
    assertEquals(1, this.created.size());
    GammaUser user = (GammaUser) this.created.getFirst()[0];
    assertEquals(EMAIL, user.extended().email().value());
    assertEquals(new Cid("newcid"), user.cid());
    assertEquals("newbie", user.nick().value());
    assertEquals(new UnencryptedPassword(PASSWORD), this.created.getFirst()[1]);
    assertEquals(1, this.usedTokens.size());
    assertTrue(this.stored.isEmpty());
    assertThrows(
        UserCreationFacade.RegistrationGoneException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
  }

  @Test
  void aPasskeyAccountHasNoPassword() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    this.facade.confirmRegistrationEmail(id, mailedCode());

    UserCreationFacade.Registered registered =
        this.facade.createAccount(
            id,
            new UserCreationFacade.NewUserByCode(null, "newbie", "New", "Person", 2020, "EN"),
            "",
            true);

    assertFalse(registered.withPassword());
    assertEquals(null, this.created.getFirst()[1]);
  }

  @Test
  void badDetailsLeaveTheLinkAndTheConfirmedEmailAsTheyWere() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    this.facade.confirmRegistrationEmail(id, mailedCode());

    assertThrows(
        RuntimeException.class,
        () ->
            this.facade.createAccount(
                id,
                new UserCreationFacade.NewUserByCode(PASSWORD, "", "New", "Person", 2020, "EN"),
                PASSWORD,
                true));

    assertTrue(this.stored.containsKey(id));
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void aNewCodeReplacesTheOldOne() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    String firstCode = mailedCode();
    allowResendNow(id);
    this.facade.resendRegistrationCode(id);
    String secondCode = mailedCode();
    if (firstCode.equals(secondCode)) {
      return;
    }

    assertEquals(2, this.mails.size());
    var challenge = new Challenge(Flow.REGISTRATION, id);
    assertEquals(List.of(challenge, challenge), this.challenges);
    assertEquals(EMAIL, this.mails.getLast()[0]);
    assertThrows(
        UserCreationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.confirmRegistrationEmail(id, firstCode));
    this.facade.confirmRegistrationEmail(id, secondCode);
    assertTrue(this.stored.get(id).emailConfirmed());
  }

  @Test
  void aResendOvertakenByAnotherKeepsTheCodeThatWasMailed() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    allowResendNow(id);
    this.facade.resendRegistrationCode(id);
    String mailed = mailedCode();
    long counted = this.counts.values().stream().mapToLong(Long::longValue).sum();
    this.justIssued.put("registration:" + id, this.stored.get(id).code());
    allowResendNow(id);

    this.facade.resendRegistrationCode(id);

    assertEquals(2, this.mails.size());
    assertEquals(counted, this.counts.values().stream().mapToLong(Long::longValue).sum());
    this.facade.confirmRegistrationEmail(id, mailed);
    assertTrue(this.stored.get(id).emailConfirmed());
  }

  @Test
  void anAbandonedRegistrationWithdrawsItsUndeliveredCode() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);

    this.facade.discardRegistration(id);

    assertEquals(List.of(new Challenge(Flow.REGISTRATION, id)), this.cancelled);
  }

  @Test
  void aNewCodeCantBeAskedForRightAway() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);

    assertThrows(
        UserCreationFacade.ResendTooSoonException.class,
        () -> this.facade.resendRegistrationCode(id));
    assertEquals(1, this.mails.size());
  }

  @Test
  void tooManyWrongCodesDeleteTheEmailAndEndTheLink() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    String code = mailedCode();
    String wrong = wrongCode();

    for (int i = 0; i < UserCreationFacade.MAX_WRONG_REGISTRATION_CODES; i++) {
      assertThrows(
          UserCreationFacade.WrongRegistrationCodeException.class,
          () -> this.facade.confirmRegistrationEmail(id, wrong));
    }

    assertThrows(
        UserCreationFacade.TooManyWrongRegistrationCodesException.class,
        () -> this.facade.confirmRegistrationEmail(id, code));
    assertTrue(this.stored.isEmpty());
    assertFalse(this.tokenValid);
  }

  @Test
  void theCodesMailedPerRegistrationLinkAreLimited() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    for (int i = 1; i < UserCreationFacade.MAX_REGISTRATION_CODES; i++) {
      allowResendNow(id);
      this.facade.resendRegistrationCode(id);
    }
    allowResendNow(id);

    assertThrows(
        UserCreationFacade.TooManyRegistrationCodesException.class,
        () -> this.facade.resendRegistrationCode(id));
    assertThrows(
        UserCreationFacade.TooManyRegistrationCodesException.class,
        () -> this.facade.startRegistration(TOKEN, "other@example.org"));
    assertEquals(UserCreationFacade.MAX_REGISTRATION_CODES, this.mails.size());
  }

  @Test
  void aRegistrationWhoseLinkExpiredIsDeleted() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    this.facade.confirmRegistrationEmail(id, mailedCode());
    this.tokenValid = false;

    assertEquals(Optional.empty(), this.facade.pendingRegistration(id));
    assertTrue(this.stored.isEmpty());
    assertThrows(
        UserCreationFacade.RegistrationGoneException.class,
        () -> this.facade.createAccount(id, DETAILS, PASSWORD, true));
    assertEquals(List.of(), this.created);
  }

  @Test
  void cancellingDeletesTheEmailAndEndsTheLink() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);

    this.facade.cancelRegistration(id);

    assertTrue(this.stored.isEmpty());
    assertFalse(this.tokenValid);
    assertEquals(Optional.empty(), this.facade.pendingRegistration(id));
  }

  @Test
  void cancellingAfterTheLinkExpiredStillDeletesTheEmail() throws Exception {
    String id = this.facade.startRegistration(TOKEN, EMAIL);
    this.tokenValid = false;

    this.facade.cancelRegistration(id);

    assertTrue(this.stored.isEmpty());
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void anEmailInUseIsRefusedBeforeAnythingIsMailedOrKept() {
    this.existingAccount = Optional.of(new Object());

    assertThrows(
        UserCreationFacade.SomePropertyNotUniqueRuntimeException.class,
        () -> this.facade.startRegistration(TOKEN, EMAIL));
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
