package it.chalmers.gamma.app.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor.Setup.Reason;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.user.AccountStub;
import it.chalmers.gamma.app.user.domain.*;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SignInSetupRecoveryKeyTest {
  private final TestActor actors = new TestActor();

  private final UserId userId = new UserId(UUID.randomUUID());
  private final Instant revokedAt = Instant.now().minusSeconds(5);
  private boolean emailRecovery;
  private boolean hasPassword;
  private Instant keyCreatedAt;
  private List<Passkey> passkeys = List.of();
  private final List<Object> events = new ArrayList<>();

  @Test
  void adminRecoveryRefusesAPasswordUntilANewRecoveryKeyIsSaved() throws Exception {
    SignInSetupFacade facade = setUp(Reason.ADMIN_RECOVERY);

    assertTrue(facade.getSetup().needsRecoveryKey());
    assertThrows(
        SignInSetupFacade.RecoveryKeyFirstException.class,
        () -> facade.setPassword("a-new-password-1", "a-new-password-1"));
    assertFalse(this.hasPassword);

    facade.saveRecoveryKey(RecoveryKey.generate());
    facade.setPassword("a-new-password-1", "a-new-password-1");
    assertTrue(this.hasPassword);
    assertNotNull(this.keyCreatedAt);
    assertFalse(facade.getSetup().needsRecoveryKey());
  }

  @Test
  void theUsedRecoveryKeyDoesNotCountWhenEmailRecoveryIsOff() throws Exception {
    Instant usedKey = this.revokedAt.minusSeconds(3600);
    this.keyCreatedAt = usedKey;
    SignInSetupFacade facade = setUp(Reason.RECOVERY_KEY);

    assertTrue(facade.getSetup().needsRecoveryKey());
    assertThrows(
        SignInSetupFacade.RecoveryKeyFirstException.class,
        () -> facade.setPassword("a-new-password-1", "a-new-password-1"));
    assertEquals(usedKey, this.keyCreatedAt, "The used key must work until it is replaced");
  }

  @Test
  void settingThePasswordAgainKeepsTheNewRecoveryKey() throws Exception {
    this.keyCreatedAt = this.revokedAt.minusSeconds(3600);
    SignInSetupFacade facade = setUp(Reason.RECOVERY_KEY);

    facade.saveRecoveryKey(RecoveryKey.generate());
    Instant newKey = this.keyCreatedAt;
    facade.setPassword("a-new-password-1", "a-new-password-1");
    assertThrows(
        SignInSetupFacade.SetupDoneException.class,
        () -> facade.setPassword("a-new-password-2", "a-new-password-2"));

    assertEquals(newKey, this.keyCreatedAt);
    assertFalse(facade.getSetup().needsRecoveryKey());
  }

  @Test
  void aDoneSetupChangesNothingMore() throws Exception {
    SignInSetupFacade facade = setUp(Reason.ADMIN_RECOVERY);
    facade.saveRecoveryKey(RecoveryKey.generate());
    facade.setPassword("a-new-password-1", "a-new-password-1");
    assertTrue(facade.getSetup().done());
    assertEquals(1, this.events.size());

    this.keyCreatedAt = null;
    assertTrue(facade.getSetup().needsRecoveryKey());
    assertThrows(
        SignInSetupFacade.SetupDoneException.class,
        () -> facade.setPassword("a-new-password-2", "a-new-password-2"));
    assertThrows(
        SignInSetupFacade.RecoveryKeyNotNeededException.class,
        () -> facade.saveRecoveryKey(RecoveryKey.generate()));
    assertNull(this.keyCreatedAt);
    assertEquals(1, this.events.size());
  }

  @Test
  void aSetupIsDoneOnceAPasskeyIsAdded() {
    this.emailRecovery = true;
    SignInSetupFacade facade = setUp(Reason.EMAIL);
    assertFalse(facade.getSetup().done());

    this.passkeys = List.of(new Passkey("id", "My phone", this.revokedAt.plusSeconds(1), null));
    assertTrue(facade.getSetup().done());
    assertThrows(
        SignInSetupFacade.SetupDoneException.class,
        () -> facade.setPassword("a-new-password-1", "a-new-password-1"));
    assertFalse(this.hasPassword);
  }

  @Test
  void theUsedRecoveryKeyStopsWorkingOnceAPasswordIsSetWithEmailRecoveryOn() throws Exception {
    this.emailRecovery = true;
    this.keyCreatedAt = this.revokedAt.minusSeconds(3600);
    SignInSetupFacade facade = setUp(Reason.RECOVERY_KEY);

    assertFalse(facade.getSetup().needsRecoveryKey());
    facade.setPassword("a-new-password-1", "a-new-password-1");
    assertNull(this.keyCreatedAt);
  }

  @Test
  void anEmailSetupKeepsTheExistingRecoveryKey() throws Exception {
    this.emailRecovery = true;
    Instant existing = this.revokedAt.minusSeconds(3600);
    this.keyCreatedAt = existing;
    SignInSetupFacade facade = setUp(Reason.EMAIL);

    facade.setPassword("a-new-password-1", "a-new-password-1");
    assertEquals(existing, this.keyCreatedAt);
  }

  private SignInSetupFacade setUp(Reason reason) {
    actors.startSetup(userId, reason, revokedAt.plusMillis(1), 0);

    AccountStub users =
        stub(
            AccountStub.class,
            (name, args) ->
                switch (name) {
                  case "lockSignInMethods" -> null;
                  case "isLocked" -> false;
                  case "isEmailRecoveryEnabled" -> this.emailRecovery;
                  case "hasPassword" -> this.hasPassword;
                  case "setPassword" -> {
                    this.hasPassword = true;
                    yield null;
                  }
                  default -> throw new AssertionError(name);
                });
    RecoveryKeyRepository keys =
        stub(
            RecoveryKeyRepository.class,
            (name, args) ->
                switch (name) {
                  case "issued" ->
                      Optional.ofNullable(this.keyCreatedAt)
                          .map(created -> new RecoveryKeyRepository.Issued(created, 0));
                  case "save" -> {
                    this.keyCreatedAt = Instant.now();
                    yield null;
                  }
                  case "delete" -> {
                    this.keyCreatedAt = null;
                    yield null;
                  }
                  default -> throw new AssertionError(name);
                });
    SignInRequirements requirements =
        id ->
            Optional.of(
                new SignInRequirements.UserSignInMethods(
                    id,
                    false,
                    hasPassword,
                    !passkeys.isEmpty(),
                    false,
                    emailRecovery,
                    false,
                    new SessionState(0, revokedAt)));
    return new SignInSetupFacade(
        new AccessGuard(actors, null),
        id -> Optional.of(new SignInSetupFacade.Profile("tester", "Tester")),
        users,
        keys,
        new SignInSetup(requirements, keys),
        this.events::add);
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
