package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecoveryKeyUse {
  private final People accounts;
  private final SignInRequirements requirements;
  private final RecoveryKeyRepository keys;
  private final RecoveryCredentials credentials;
  private final SignInNotices notices;

  RecoveryKeyUse(
      People accounts,
      SignInRequirements requirements,
      RecoveryKeyRepository keys,
      RecoveryCredentials credentials,
      SignInNotices notices) {
    this.accounts = accounts;
    this.requirements = requirements;
    this.keys = keys;
    this.credentials = credentials;
    this.notices = notices;
  }

  @Transactional
  public Optional<SessionStart> use(UserId user, RecoveryKey key) {
    if (!key.isWellFormed()) return Optional.empty();
    accounts.lock(user);
    var recovery = requirements.find(user).flatMap(SignInRequirements.UserSignInMethods::recovery);
    if (recovery.isEmpty() || !keys.matches(user, key)) return Optional.empty();
    var start = credentials.clearSignInMethods(recovery.orElseThrow());
    notices.changed(
        user, "Your recovery key was used. Your sign-in credentials and sessions were revoked.");
    return Optional.of(start);
  }
}
