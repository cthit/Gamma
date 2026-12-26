package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.LinkMailLimit;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.Credentials;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EvenTiming;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.Passkeys;
import it.chalmers.gamma.signin.PasswordResets;
import it.chalmers.gamma.signin.PasswordResets.Purpose;
import it.chalmers.gamma.signin.SignInLookup;
import it.chalmers.gamma.signin.SignInMethods;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.SignInReset;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Service
class ForgottenPassword {
  private static final int MAX_LINKS_PER_DAY = 3;

  private final People people;
  private final Credentials credentials;
  private final SignInLookup signIn;
  private final Passkeys passkeys;
  private final PasswordResets links;
  private final AccountRevocations revocations;
  private final SignInReset reset;
  private final SignInNotices notices;
  private final Mail mail;
  private final DailyCounters limits;
  private final LinkMailLimit linkLimit;
  private final EvenTiming timing;
  private final TransactionOperations transactions;
  private final String baseUrl;

  ForgottenPassword(
      People people,
      Credentials credentials,
      SignInLookup signIn,
      Passkeys passkeys,
      PasswordResets links,
      AccountRevocations revocations,
      SignInReset reset,
      SignInNotices notices,
      Mail mail,
      DailyCounters limits,
      LinkMailLimit linkLimit,
      EvenTiming timing,
      TransactionOperations transactions,
      @Value("${application.base-url}") String baseUrl) {
    this.people = people;
    this.credentials = credentials;
    this.signIn = signIn;
    this.passkeys = passkeys;
    this.links = links;
    this.revocations = revocations;
    this.reset = reset;
    this.notices = notices;
    this.mail = mail;
    this.limits = limits;
    this.linkLimit = linkLimit;
    this.timing = timing;
    this.transactions = transactions;
    this.baseUrl = baseUrl;
  }

  void requestLink(Email email) {
    this.timing.run(
        () -> this.people.findId(email).ifPresent(owner -> requestLink(owner, Optional.of(email))));
  }

  void requestLink(Cid cid) {
    this.timing.run(
        () -> this.people.findId(cid).ifPresent(owner -> requestLink(owner, Optional.empty())));
  }

  private void requestLink(UserId owner, Optional<Email> requestedAddress) {
    if (!this.limits.countUpTo(MAX_LINKS_PER_DAY, owner.value() + "-password-reset")) return;
    if (this.people.find(owner).filter(person -> mayGetLink(person, requestedAddress)).isEmpty())
      return;
    if (!this.linkLimit.countLink()) return;
    this.transactions.executeWithoutResult(transaction ->
        this.people
            .lock(owner)
            .filter(person -> mayGetLink(person, requestedAddress))
            .ifPresent(this::mailLink));
  }

  private boolean mayGetLink(Person person, Optional<Email> requestedAddress) {
    return canRecoverByEmail(person.id())
        && requestedAddress.map(person.email()::sameAddress).orElse(true);
  }

  private boolean canRecoverByEmail(UserId user) {
    return this.signIn.methods(user).filter(SignInMethods::allowsRecoveryByEmail).isPresent();
  }

  private void mailLink(Person person) {
    String token = this.links.issue(person.id(), Purpose.EMAIL);
    this.mail.sendChallenge(
        new Challenge(Flow.PASSWORD_RESET, person.id().value().toString()),
        person.email(),
        "Password reset for Account at IT division of Chalmers",
        """
        A password reset have been requested for this account, if you have not requested this mail, feel free to ignore it.
        The link is valid for %d minutes. Click here to reset password:
        %s
        """
            .formatted(
                PasswordResets.VALIDITY.toMinutes(),
                this.baseUrl + "/forgot-password/finalize?token=" + token),
        PasswordResets.VALIDITY);
  }

  Optional<UserId> owner(String token) {
    return this.links.owner(token, Purpose.EMAIL).filter(this::canRecoverByEmail);
  }

  boolean canSetUpPasskey(UserId owner) {
    return this.signIn.methods(owner).filter(methods -> !methods.hasTotp()).isPresent();
  }

  @Transactional
  public SessionStart setPassword(String token, NewPassword password) {
    var owner =
        lockAndRecheckRecoveryEligibility(token)
            .filter(user -> this.links.use(token, Purpose.EMAIL))
            .orElseThrow(
                () -> Refusal.notPossible("Token has expired, please restart the reset flow."));
    this.credentials.setPassword(owner, password);
    this.passkeys.removeAll(owner);
    var start = this.revocations.resetSignIn(owner);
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
            .filter(this::canSetUpPasskey)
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

  private Optional<UserId> lockAndRecheckRecoveryEligibility(String token) {
    var owner = this.links.owner(token, Purpose.EMAIL);
    owner.ifPresent(this.credentials::lock);
    return owner.filter(this::canRecoverByEmail);
  }
}
