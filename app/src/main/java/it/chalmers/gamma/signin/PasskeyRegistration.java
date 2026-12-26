package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adding a passkey, which replaces the password and the authenticator app.
 *
 * <p>It makes no difference whether they are signed in or choose how to sign in for the first time.
 */
@Service
class PasskeyRegistration {

  private static final Logger LOGGER = LoggerFactory.getLogger(PasskeyRegistration.class);

  private final People people;
  private final SignInAccess access;
  private final Credentials credentials;
  private final AuthenticatorApps apps;
  private final RecoveryKeys recoveryKeys;
  private final SignInSetup setup;
  private final SignInNotices notices;

  PasskeyRegistration(
      People people,
      SignInAccess access,
      Credentials credentials,
      AuthenticatorApps apps,
      RecoveryKeys recoveryKeys,
      SignInSetup setup,
      SignInNotices notices) {
    this.people = people;
    this.access = access;
    this.credentials = credentials;
    this.apps = apps;
    this.recoveryKeys = recoveryKeys;
    this.setup = setup;
    this.notices = notices;
  }

  @Transactional
  public void register(UserId owner, Runnable store) {
    this.people.lock(owner);
    requireStillAllowed(owner);
    store.run();
    var methods = this.credentials.methods(owner).orElseThrow(Person::notFound);
    if (methods.hasPassword()) {
      this.credentials.removePassword(owner);
      LOGGER.info("User {} added a passkey, which replaced their password", owner.value());
    }
    this.apps.remove(owner);
    if (methods.admin() || methods.emailRecovery()) this.recoveryKeys.remove(owner);
    this.notices.changed(owner, "A passkey was added to your account.");
    if (Caller.current() instanceof SignInSetupAuthentication started) {
      this.setup.removeKeyUsedToStartRecovery(started);
    }
  }

  /** Asked again now that the account is locked. */
  private void requireStillAllowed(UserId owner) {
    var session = SecurityContextHolder.getContext().getAuthentication();
    var allowed = this.access.mayAddPasskey().authorize(() -> session, null);
    if (session == null
        || !owner.value().toString().equals(session.getName())
        || allowed == null
        || !allowed.isGranted()) {
      throw new IllegalStateException("Not allowed to add a passkey");
    }
  }
}
