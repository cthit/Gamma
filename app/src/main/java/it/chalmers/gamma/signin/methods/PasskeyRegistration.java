package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AccountStatus;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasskeyRegistration {
  @FunctionalInterface
  public interface Session {
    Optional<SignInSetupAuthentication> requirePermission(UserId owner);
  }

  private final AccountStatus accounts;
  private final Session session;
  private final PasskeyReplacesPassword credentials;
  private final SignInSetup setup;

  public PasskeyRegistration(
      AccountStatus accounts,
      Session session,
      PasskeyReplacesPassword credentials,
      SignInSetup setup) {
    this.accounts = accounts;
    this.session = session;
    this.credentials = credentials;
    this.setup = setup;
  }

  @Transactional
  public void register(UserId owner, Runnable store) {
    accounts.lockSignInMethods(owner);
    var enrollment = session.requirePermission(owner);
    store.run();
    credentials.passkeyAdded(owner);
    enrollment.ifPresent(setup::retireUsedKey);
  }
}
