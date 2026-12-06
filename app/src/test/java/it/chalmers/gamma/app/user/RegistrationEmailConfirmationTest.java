package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.PasswordHash;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import it.chalmers.gamma.app.user.registration.PendingRegistrationRepository;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/** A new account is only created once the code mailed to the email on the form is entered. */
class RegistrationEmailConfirmationTest {

  private static final String TOKEN = "registration-token";
  private static final String EMAIL = "new.person@example.org";
  private static final String PASSWORD = "a-good-password-1337";

  private final List<String[]> mails = new ArrayList<>();
  private final List<Object[]> created = new ArrayList<>();
  private final List<String> usedTokens = new ArrayList<>();
  private final Map<String, Long> counts = new HashMap<>();
  private final Map<String, PendingRegistration> stored = new HashMap<>();
  private Optional<Object> existingAccount = Optional.empty();
  private boolean tokenValid = true;
  private UserCreationFacade facade;

  @BeforeEach
  void setUp() {
    UserRepository users =
        stub(
            UserRepository.class,
            (name, args) ->
                switch (name) {
                  case "findId" -> this.existingAccount;
                  case "createWithPasswordHash" -> {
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
              assertEquals("sendSecurityNotification", name);
              this.mails.add(new String[] {(String) args[0], (String) args[2]});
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
    PasswordEncoder encoder =
        new PasswordEncoder() {
          @Override
          public String encode(CharSequence raw) {
            return "hashed:" + raw;
          }

          @Override
          public boolean matches(CharSequence raw, String encoded) {
            return encoded.equals(encode(raw));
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
          public void delete(String id) {
            stored.remove(id);
          }
        };

    this.facade =
        new UserCreationFacade(
            new AccessGuard(users, null),
            mail,
            activations,
            users,
            throttling,
            allowList,
            pendingRegistrations,
            encoder,
            "https://gamma.example.org");
  }

  private String start() throws Exception {
    return this.facade.startRegistration(
        new UserCreationFacade.NewUserByCode(
            PASSWORD, "newbie", "New", "Person", EMAIL, 2020, "EN"),
        TOKEN,
        PASSWORD,
        true);
  }

  private String mailedCode() {
    String body = this.mails.getLast()[1];
    return body.lines()
        .map(String::strip)
        .filter(l -> l.matches("\\d{6}"))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void theFormOnlyMailsACodeToTheEmailItGave() throws Exception {
    String id = start();

    assertEquals(1, this.mails.size());
    assertEquals(EMAIL, this.mails.getLast()[0]);
    assertEquals(List.of(), this.created);
    assertEquals(List.of(), this.usedTokens);
    // What waits for the code holds no plain text password, and logs nothing personal.
    PendingRegistration pending = this.stored.get(id);
    assertEquals(new PasswordHash("hashed:" + PASSWORD), pending.passwordHash());
    assertFalse(pending.toString().contains(mailedCode()));
    assertFalse(pending.toString().contains(EMAIL));
    assertFalse(pending.details().toString().contains(EMAIL));
    assertFalse(pending.details().toString().contains("newbie"));
    // The id handed to the browser's session is not a key to anything else.
    assertNotEquals(TOKEN, id);
    assertTrue(id.length() >= 64);
  }

  @Test
  void aWrongCodeCreatesNoAccount() throws Exception {
    String id = start();
    String wrong = mailedCode().equals("000000") ? "111111" : "000000";

    assertThrows(
        UserCreationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.finishRegistration(id, wrong));
    assertEquals(List.of(), this.created);
    assertEquals(List.of(), this.usedTokens);
    assertTrue(this.stored.containsKey(id));
  }

  @Test
  void theMailedCodeCreatesTheAccountAndDeletesWhatWasEntered() throws Exception {
    String id = start();

    UserCreationFacade.Registered registered = this.facade.finishRegistration(id, mailedCode());

    assertTrue(registered.withPassword());
    assertEquals(1, this.created.size());
    GammaUser user = (GammaUser) this.created.getFirst()[0];
    assertEquals(EMAIL, user.extended().email().value());
    assertEquals(new Cid("newcid"), user.cid());
    assertEquals(new PasswordHash("hashed:" + PASSWORD), this.created.getFirst()[1]);
    assertEquals(1, this.usedTokens.size());
    assertTrue(this.stored.isEmpty());
    assertThrows(
        UserCreationFacade.RegistrationGoneException.class,
        () -> this.facade.finishRegistration(id, mailedCode()));
  }

  @Test
  void aNewCodeReplacesTheOldOne() throws Exception {
    String id = start();
    String firstCode = mailedCode();
    // Lets a new code be asked for right away.
    PendingRegistration pending = this.stored.get(id);
    this.stored.put(
        id,
        pending.withCode(
            new SentCode(pending.code().code(), pending.code().sentAt().minusSeconds(60))));
    this.facade.resendRegistrationCode(id);
    String secondCode = mailedCode();
    if (firstCode.equals(secondCode)) {
      return;
    }

    assertEquals(2, this.mails.size());
    assertEquals(EMAIL, this.mails.getLast()[0]);
    assertThrows(
        UserCreationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.finishRegistration(id, firstCode));
    this.facade.finishRegistration(id, secondCode);
    assertEquals(1, this.created.size());
  }

  @Test
  void aNewCodeCantBeAskedForRightAway() throws Exception {
    String id = start();

    assertThrows(
        UserCreationFacade.ResendTooSoonException.class,
        () -> this.facade.resendRegistrationCode(id));
    assertEquals(1, this.mails.size());
  }

  @Test
  void tooManyWrongCodesDeleteWhatWasEnteredAndEndTheLink() throws Exception {
    String id = start();
    String code = mailedCode();
    String wrong = code.equals("000000") ? "111111" : "000000";

    for (int i = 0; i < UserCreationFacade.MAX_WRONG_REGISTRATION_CODES; i++) {
      assertThrows(
          UserCreationFacade.WrongRegistrationCodeException.class,
          () -> this.facade.finishRegistration(id, wrong));
    }

    assertThrows(
        UserCreationFacade.TooManyWrongRegistrationCodesException.class,
        () -> this.facade.finishRegistration(id, code));
    assertEquals(List.of(), this.created);
    assertTrue(this.stored.isEmpty());
    assertFalse(this.tokenValid);
  }

  @Test
  void theCodesMailedPerRegistrationAreLimited() throws Exception {
    String id = start();
    for (int i = 1; i <= UserCreationFacade.MAX_REGISTRATION_CODES; i++) {
      PendingRegistration pending = this.stored.get(id);
      this.stored.put(
          id,
          pending.withCode(
              new SentCode(pending.code().code(), pending.code().sentAt().minusSeconds(60))));
      if (i == UserCreationFacade.MAX_REGISTRATION_CODES) {
        assertThrows(
            UserCreationFacade.TooManyRegistrationCodesException.class,
            () -> this.facade.resendRegistrationCode(id));
      } else {
        this.facade.resendRegistrationCode(id);
      }
    }

    assertEquals(UserCreationFacade.MAX_REGISTRATION_CODES, this.mails.size());
  }

  @Test
  void aRegistrationWhoseLinkExpiredIsDeleted() throws Exception {
    String id = start();
    this.tokenValid = false;

    assertEquals(Optional.empty(), this.facade.pendingRegistration(id));
    assertTrue(this.stored.isEmpty());
    assertThrows(
        UserCreationFacade.RegistrationGoneException.class,
        () -> this.facade.finishRegistration(id, mailedCode()));
    assertEquals(List.of(), this.created);
  }

  @Test
  void cancellingDeletesWhatWasEnteredAndEndsTheLink() throws Exception {
    String id = start();

    this.facade.cancelRegistration(id);

    assertTrue(this.stored.isEmpty());
    assertFalse(this.tokenValid);
    assertEquals(Optional.empty(), this.facade.pendingRegistration(id));
  }

  @Test
  void cancellingAfterTheLinkExpiredStillDeletesWhatWasEntered() throws Exception {
    String id = start();
    this.tokenValid = false;

    this.facade.cancelRegistration(id);

    assertTrue(this.stored.isEmpty());
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void anEmailInUseIsRefusedBeforeAnythingIsMailedOrKept() {
    this.existingAccount = Optional.of(new Object());

    assertThrows(UserCreationFacade.SomePropertyNotUniqueRuntimeException.class, this::start);
    assertEquals(List.of(), this.mails);
    assertTrue(this.stored.isEmpty());
    assertTrue(this.created.isEmpty());
  }

  @Test
  void aPasskeyRegistrationHasNoPassword() throws Exception {
    String id =
        this.facade.startRegistration(
            new UserCreationFacade.NewUserByCode(
                null, "newbie", "New", "Person", EMAIL, 2020, "EN"),
            TOKEN,
            "",
            true);

    UserCreationFacade.Registered registered = this.facade.finishRegistration(id, mailedCode());
    assertFalse(registered.withPassword());
    assertEquals(null, this.created.getFirst()[1]);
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
