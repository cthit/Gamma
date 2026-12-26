package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Credentials;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Snapshot;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignInSetup {

  private static final Logger LOGGER = LoggerFactory.getLogger(SignInSetup.class);

  public record Progress(
      boolean hasPassword, boolean isDone, boolean canAddPasskey, boolean needsRecoveryKey) {

    boolean mayChooseNow() {
      return !this.isDone && !this.needsRecoveryKey;
    }

    boolean mayAddPasskeyNow() {
      return mayChooseNow() && this.canAddPasskey;
    }
  }

  public record Page(String cid, String nick, Reason reason, Progress progress) {}

  private final Credentials credentials;
  private final SignInLookup signIn;
  private final RecoveryKeys recoveryKeys;
  private final People people;
  private final SignInNotices notices;

  SignInSetup(
      Credentials credentials,
      SignInLookup signIn,
      RecoveryKeys recoveryKeys,
      People people,
      SignInNotices notices) {
    this.credentials = credentials;
    this.signIn = signIn;
    this.recoveryKeys = recoveryKeys;
    this.people = people;
    this.notices = notices;
  }

  @Snapshot
  public Page page() {
    var setup = Caller.setup();
    var progress = progress(setup).orElseThrow(Refusal::denied);
    var person = this.people.find(new UserId(setup.userId())).orElseThrow(Refusal::denied);
    return new Page(person.cid().value(), person.profile().nick(), setup.reason(), progress);
  }

  @Transactional
  public Optional<SessionStart> setPassword(NewPassword password) {
    var setup = Caller.setup();
    var user = new UserId(setup.userId());
    this.people.lockExisting(user);
    var progress = progress(setup).orElseThrow(Refusal::denied);
    if (progress.isDone()) throw alreadyDone();
    if (!progress.mayChooseNow()) throw Refusal.notPossible("Save a new recovery key first.");
    this.credentials.setPassword(user, password);
    removeKeyUsedToStartRecovery(setup);
    this.notices.changed(user, "A password was set for your account.");
    LOGGER.info("User {} set a password while setting up how they sign in", user.value());
    return switch (setup.reason()) {
      case ADMIN_RECOVERY, RECOVERY_KEY ->
          Optional.of(new SessionStart(user, Instant.now(), setup.generation()));
      case NEW_ACCOUNT, EMAIL -> Optional.empty();
    };
  }

  public static Refusal alreadyDone() {
    return Refusal.notPossible("You have already set up how you sign in. Continue to signing in.");
  }

  @Transactional
  public void saveRecoveryKey(RecoveryKey key) {
    var setup = Caller.setup();
    var user = new UserId(setup.userId());
    this.people.lockExisting(user);
    var progress = progress(setup).orElseThrow(Refusal::denied);
    if (setup.reason() == Reason.EMAIL || progress.isDone() || !progress.needsRecoveryKey()) return;
    this.recoveryKeys.save(user, key);
    LOGGER.info("User {} saved a new recovery key", user.value());
  }

  boolean isAllowed(SignInSetupAuthentication setup) {
    return methods(setup).isPresent();
  }

  Optional<Progress> progress(SignInSetupAuthentication setup) {
    return methods(setup)
        .map(methods ->
            new Progress(
                methods.hasPassword(),
                methods.hasPassword() || methods.hasPasskey(),
                mayReplaceAuthenticatorWithPasskey(setup, methods),
                methods.needsRecoveryKey() && !hasReplacementKey(setup, methods.user())));
  }

  private static boolean mayReplaceAuthenticatorWithPasskey(
      SignInSetupAuthentication setup, SignInMethods methods) {
    return setup.reason() != Reason.EMAIL || !methods.hasTotp();
  }

  private Optional<SignInMethods> methods(SignInSetupAuthentication setup) {
    if (setup.isExpired()) return Optional.empty();
    return this.signIn
        .methods(new UserId(setup.userId()))
        .filter(SignInMethods::allowsRecovery)
        .filter(methods -> methods.sessions().accepts(setup.generation(), setup.startedAt()))
        .filter(methods -> setup.reason() != Reason.EMAIL || methods.emailRecovery());
  }

  private boolean hasReplacementKey(SignInSetupAuthentication setup, UserId user) {
    return this.recoveryKeys
        .find(user)
        .filter(key -> !keyUsedToStartRecovery(setup, key))
        .isPresent();
  }

  void removeKeyUsedToStartRecovery(SignInSetupAuthentication setup) {
    if (setup.reason() != Reason.RECOVERY_KEY) return;
    var user = new UserId(setup.userId());
    if (this.recoveryKeys
        .find(user)
        .filter(key -> keyUsedToStartRecovery(setup, key))
        .isPresent()) {
      this.recoveryKeys.remove(user);
    }
  }

  private static boolean keyUsedToStartRecovery(
      SignInSetupAuthentication setup, RecoveryKeys.Saved key) {
    if (setup.reason() != Reason.RECOVERY_KEY) return false;
    boolean isLegacy = setup.generation() == 0;
    return isLegacy
        ? key.createdAt().isBefore(setup.startedAt())
        : key.generation() != setup.generation();
  }
}
