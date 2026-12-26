package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Email;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RecoveryKeySignIn {

  private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryKeySignIn.class);

  private final People people;
  private final Credentials credentials;
  private final RecoveryKeys recoveryKeys;
  private final SignInReset reset;
  private final SignInNotices notices;

  RecoveryKeySignIn(
      People people,
      Credentials credentials,
      RecoveryKeys recoveryKeys,
      SignInReset reset,
      SignInNotices notices) {
    this.people = people;
    this.credentials = credentials;
    this.recoveryKeys = recoveryKeys;
    this.reset = reset;
    this.notices = notices;
  }

  @Transactional
  public Optional<SessionStart> start(String cidOrEmail, String typedKey) {
    var key = RecoveryKey.parse(typedKey);
    var found = find(cidOrEmail.trim().toLowerCase(Locale.ROOT));
    if (found.isEmpty() || !key.isWellFormed()) return Optional.empty();
    var user = found.get();
    this.people.lock(user);
    boolean isAllowed =
        this.credentials.methods(user).filter(SignInMethods::allowsRecovery).isPresent();
    if (!isAllowed || !this.recoveryKeys.isRight(user, key)) return Optional.empty();
    var start = this.reset.byOwner(user);
    this.notices.changed(
        user, "Your recovery key was used. Your sign-in credentials and sessions were revoked.");
    LOGGER.info("User {} signed in with their recovery key", user.value());
    return Optional.of(start);
  }

  private Optional<UserId> find(String cidOrEmail) {
    if (Email.RULE.problemWith(cidOrEmail) == null) {
      return this.people.findId(new Email(cidOrEmail));
    }
    return Cid.RULE.problemWith(cidOrEmail) == null
        ? this.people.findId(new Cid(cidOrEmail))
        : Optional.empty();
  }
}
