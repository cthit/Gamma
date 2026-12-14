package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.user.domain.AccountLock;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecoveryKeyUse {
  private final AccountLock accounts;
  private final SignInRequirements requirements;
  private final RecoveryKeyRepository keys;
  private final RecoveryCredentials credentials;
  private final ApplicationEventPublisher events;

  RecoveryKeyUse(
      AccountLock accounts,
      SignInRequirements requirements,
      RecoveryKeyRepository keys,
      RecoveryCredentials credentials,
      ApplicationEventPublisher events) {
    this.accounts = accounts;
    this.requirements = requirements;
    this.keys = keys;
    this.credentials = credentials;
    this.events = events;
  }

  @Transactional
  public Optional<SessionStart> use(UserId user, RecoveryKey key) {
    if (!key.isWellFormed()) return Optional.empty();
    accounts.lockForUpdate(user);
    var recovery = requirements.find(user).flatMap(SignInRequirements.UserSignInMethods::recovery);
    if (recovery.isEmpty() || !keys.matches(user, key)) return Optional.empty();
    var start = credentials.clearSignInMethods(recovery.orElseThrow());
    events.publishEvent(
        new SignInChanged(
            user,
            "Your recovery key was used. Your sign-in credentials and sessions were revoked."));
    return Optional.of(start);
  }
}
