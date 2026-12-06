package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.UserCreationFacade.PendingRegistration;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.PasswordHash;
import it.chalmers.gamma.app.user.domain.UserRepository;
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
  private Optional<Object> existingAccount = Optional.empty();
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
                  case "isTokenValid" -> true;
                  case "useToken" -> {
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

    this.facade =
        new UserCreationFacade(
            new AccessGuard(users, null),
            mail,
            activations,
            users,
            throttling,
            allowList,
            encoder,
            "https://gamma.example.org");
  }

  private PendingRegistration start() throws Exception {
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
    PendingRegistration pending = start();

    assertEquals(1, this.mails.size());
    assertEquals(EMAIL, this.mails.getLast()[0]);
    assertEquals(List.of(), this.created);
    assertEquals(List.of(), this.usedTokens);
    // The pending registration is kept in the session, so it holds no plain text password.
    assertEquals(new PasswordHash("hashed:" + PASSWORD), pending.passwordHash());
    assertFalse(pending.toString().contains(mailedCode()));
  }

  @Test
  void aWrongCodeCreatesNoAccount() throws Exception {
    PendingRegistration pending = start();
    String wrong = mailedCode().equals("000000") ? "111111" : "000000";

    assertThrows(
        UserCreationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.finishRegistration(pending, wrong));
    assertEquals(List.of(), this.created);
    assertEquals(List.of(), this.usedTokens);
  }

  @Test
  void theMailedCodeCreatesTheAccountWithTheConfirmedEmail() throws Exception {
    PendingRegistration pending = start();

    this.facade.finishRegistration(pending, mailedCode());

    assertEquals(1, this.created.size());
    GammaUser user = (GammaUser) this.created.getFirst()[0];
    assertEquals(EMAIL, user.extended().email().value());
    assertEquals(new Cid("newcid"), user.cid());
    assertEquals(new PasswordHash("hashed:" + PASSWORD), this.created.getFirst()[1]);
    assertEquals(1, this.usedTokens.size());
  }

  @Test
  void aNewCodeReplacesTheOldOne() throws Exception {
    PendingRegistration first = start();
    String firstCode = mailedCode();
    PendingRegistration second = this.facade.resendRegistrationCode(first);
    String secondCode = mailedCode();
    if (firstCode.equals(secondCode)) {
      return;
    }

    assertEquals(2, this.mails.size());
    assertEquals(EMAIL, this.mails.getLast()[0]);
    assertThrows(
        UserCreationFacade.WrongRegistrationCodeException.class,
        () -> this.facade.finishRegistration(second, firstCode));
    this.facade.finishRegistration(second, secondCode);
    assertEquals(1, this.created.size());
  }

  @Test
  void tooManyWrongCodesStopTheRightOneToo() throws Exception {
    PendingRegistration pending = start();
    String code = mailedCode();
    String wrong = code.equals("000000") ? "111111" : "000000";

    for (int i = 0; i < UserCreationFacade.MAX_WRONG_REGISTRATION_CODES; i++) {
      assertThrows(
          UserCreationFacade.WrongRegistrationCodeException.class,
          () -> this.facade.finishRegistration(pending, wrong));
    }

    assertThrows(
        UserCreationFacade.TooManyWrongRegistrationCodesException.class,
        () -> this.facade.finishRegistration(pending, code));
    assertEquals(List.of(), this.created);
  }

  @Test
  void theCodesMailedPerRegistrationAreLimited() throws Exception {
    PendingRegistration pending = start();
    for (int i = 1; i < UserCreationFacade.MAX_REGISTRATION_CODES; i++) {
      pending = this.facade.resendRegistrationCode(pending);
    }
    PendingRegistration last = pending;

    assertThrows(
        UserCreationFacade.TooManyRegistrationCodesException.class,
        () -> this.facade.resendRegistrationCode(last));
    assertEquals(UserCreationFacade.MAX_REGISTRATION_CODES, this.mails.size());
  }

  @Test
  void anEmailInUseIsRefusedBeforeAnythingIsMailed() {
    this.existingAccount = Optional.of(new Object());

    assertThrows(UserCreationFacade.SomePropertyNotUniqueRuntimeException.class, this::start);
    assertEquals(List.of(), this.mails);
    assertTrue(this.created.isEmpty());
  }

  @Test
  void aPasskeyRegistrationHasNoPassword() throws Exception {
    PendingRegistration pending =
        this.facade.startRegistration(
            new UserCreationFacade.NewUserByCode(
                null, "newbie", "New", "Person", EMAIL, 2020, "EN"),
            TOKEN,
            "",
            true);

    assertFalse(pending.withPassword());
    this.facade.finishRegistration(pending, mailedCode());
    assertEquals(null, this.created.getFirst()[1]);
    assertNotEquals(0, this.created.size());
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
