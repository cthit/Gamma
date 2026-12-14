package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.user.domain.AccountStatus;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasskeyRegistration {
  @FunctionalInterface
  public interface Session {
    Optional<Actor.Setup> requirePermission(UserId owner);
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
