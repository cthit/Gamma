package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.LinkMailLimit;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EvenTiming;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.PasskeyRepository;
import it.chalmers.gamma.signin.PasswordResets;
import it.chalmers.gamma.signin.PasswordResets.Purpose;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.TotpRepository;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Lets members who can't sign in get a link by mail, and use it to choose a new password or to
 * replace the password by a passkey. Either way the old passkeys and sessions are gone.
 *
 * <p>Administrators can't, and neither can members who turned it off or whose address is not
 * verified. An authenticator app is still asked for afterwards.
 */
@Service
public class ForgottenPassword {
  private static final int MAX_LINKS_PER_DAY = 3;

  private final People people;
  private final Admins admins;
  private final Credentials credentials;
  private final TotpRepository totp;
  private final PasskeyRepository passkeys;
  private final PasswordResets links;
  private final AccountRevocations revocations;
  private final SignInNotices notices;
  private final Mail mail;
  private final DailyCounters limits;
  private final LinkMailLimit linkLimit;
  private final EvenTiming timing;
  private final TransactionOperations transactions;
  private final String baseUrl;

  ForgottenPassword(
      People people,
      Admins admins,
      Credentials credentials,
      TotpRepository totp,
      PasskeyRepository passkeys,
      PasswordResets links,
      AccountRevocations revocations,
      SignInNotices notices,
      Mail mail,
      DailyCounters limits,
      LinkMailLimit linkLimit,
      EvenTiming timing,
      TransactionOperations transactions,
      @Value("${application.base-url}") String baseUrl) {
    this.people = people;
    this.admins = admins;
    this.credentials = credentials;
    this.totp = totp;
    this.passkeys = passkeys;
    this.links = links;
    this.revocations = revocations;
    this.notices = notices;
    this.mail = mail;
    this.limits = limits;
    this.linkLimit = linkLimit;
    this.timing = timing;
    this.transactions = transactions;
    this.baseUrl = baseUrl;
  }

  /** Neither the answer nor its time tells whether a link was mailed. */
  void requestLink(Email email) {
    this.timing.run(
        () -> this.people.findId(email).ifPresent(owner -> requestLink(owner, Optional.of(email))));
  }

  /** As {@link #requestLink(Email)}. */
  void requestLink(Cid cid) {
    this.timing.run(
        () -> this.people.findId(cid).ifPresent(owner -> requestLink(owner, Optional.empty())));
  }

  /**
   * The limits are counted before the transaction starts. The account may change until it is
   * locked, so what matters about it is checked again then.
   *
   * @param typed the address that was typed, if it was not a cid. It must still be the account's.
   */
  private void requestLink(UserId owner, Optional<Email> typed) {
    if (!this.limits.countUpTo(MAX_LINKS_PER_DAY, owner.value() + "-password-reset")) return;
    if (this.people.find(owner).filter(person -> mayGetLink(person, typed)).isEmpty()) return;
    if (!this.linkLimit.countLink()) return;
    this.transactions.executeWithoutResult(transaction ->
        this.people
            .lock(owner)
            .filter(person -> mayGetLink(person, typed))
            .ifPresent(this::mailLink));
  }

  private boolean mayGetLink(Person person, Optional<Email> typed) {
    return !person.locked()
        && canRecoverByEmail(person.id())
        && typed.map(person.email()::sameAddress).orElse(true);
  }

  private boolean canRecoverByEmail(UserId user) {
    return !this.admins.isAdmin(user) && this.credentials.isEmailRecoveryEnabled(user);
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

  /** Whose link it is, if it can be used. */
  Optional<UserId> owner(String token) {
    return this.links.owner(token, Purpose.EMAIL).filter(this::canRecoverByEmail);
  }

  /** A passkey needs no authenticator app, so with an app it would be a way around it. */
  boolean canSetUpPasskey(UserId owner) {
    return !this.totp.isEnabled(owner);
  }

  @Transactional
  public SessionStart setPassword(String token, NewPassword password) {
    var owner =
        lockOwner(token)
            .filter(user -> this.links.use(token, Purpose.EMAIL))
            .orElseThrow(
                () -> Refusal.notPossible("Token has expired, please restart the reset flow."));
    this.credentials.setPassword(owner, password);
    this.passkeys.deleteAll(owner);
    var start = this.revocations.resetSignIn(owner);
    this.notices.changed(
        owner,
        "Your password was reset through email. Old passkeys and sessions were revoked. An existing authenticator app is still required.");
    return start;
  }

  /**
   * Removes the password and the passkeys, so that the owner can add a new passkey. Empty, and
   * nothing is changed, if the link can't be used for that.
   */
  @Transactional
  public Optional<SessionStart> startOver(String token) {
    var usable =
        lockOwner(token)
            .filter(this::canSetUpPasskey)
            .filter(user -> this.links.use(token, Purpose.EMAIL));
    if (usable.isEmpty()) return Optional.empty();
    var owner = usable.get();
    this.passkeys.deleteAll(owner);
    this.credentials.removePassword(owner);
    var start = this.revocations.resetSignIn(owner);
    this.notices.changed(
        owner,
        "Email recovery was used to set up a new sign-in method. Your old credentials and sessions were revoked.");
    return Optional.of(start);
  }

  /** What the owner may do can have changed while we waited for the lock. */
  private Optional<UserId> lockOwner(String token) {
    var owner = this.links.owner(token, Purpose.EMAIL);
    owner.ifPresent(this.credentials::lock);
    return owner.filter(this::canRecoverByEmail);
  }
}
