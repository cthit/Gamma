package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.PasswordResets;
import it.chalmers.gamma.signin.PasswordResets.Purpose;
import it.chalmers.gamma.signin.SignInLookup;
import it.chalmers.gamma.signin.SignInMethods;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.SignInReset;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ForgottenPassword {
  private final People people;
  private final SignInLookup signIn;
  private final PasswordResets links;
  private final SignInReset reset;
  private final SignInNotices notices;

  ForgottenPassword(
      People people,
      SignInLookup signIn,
      PasswordResets links,
      SignInReset reset,
      SignInNotices notices) {
    this.people = people;
    this.signIn = signIn;
    this.links = links;
    this.reset = reset;
    this.notices = notices;
  }

  Optional<SignInMethods> recoveryOptions(String token) {
    return this.links.owner(token, Purpose.EMAIL).flatMap(this.signIn::forEmailRecovery);
  }

  @Transactional
  public SessionStart setPassword(String token, NewPassword password) {
    var owner =
        lockAndRecheckRecoveryEligibility(token)
            .map(SignInMethods::user)
            .filter(user -> this.links.use(token, Purpose.EMAIL))
            .orElseThrow(
                () -> Refusal.notPossible("Token has expired, please restart the reset flow."));
    var start = this.reset.replacePasswordAndPasskeys(owner, password);
    this.notices.changed(
        owner,
        "Your password was reset through email. Old passkeys and sessions were revoked. An existing"
            + " authenticator app is still required.");
    return start;
  }

  @Transactional
  public Optional<SessionStart> startOver(String token) {
    var usable =
        lockAndRecheckRecoveryEligibility(token)
            .filter(SignInMethods::canSetUpPasskeyByEmail)
            .map(SignInMethods::user)
            .filter(user -> this.links.use(token, Purpose.EMAIL));
    if (usable.isEmpty()) return Optional.empty();
    var owner = usable.get();
    var start = this.reset.byOwner(owner);
    this.notices.changed(
        owner,
        "Email recovery was used to set up a new sign-in method. Your old credentials and sessions"
            + " were revoked.");
    return Optional.of(start);
  }

  private Optional<SignInMethods> lockAndRecheckRecoveryEligibility(String token) {
    var owner = this.links.owner(token, Purpose.EMAIL);
    owner.ifPresent(this.people::lockExisting);
    return owner.flatMap(this.signIn::forEmailRecovery);
  }
}
