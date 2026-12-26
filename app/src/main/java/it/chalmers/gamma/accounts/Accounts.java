package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Accounts {
  private static final Logger LOGGER = LoggerFactory.getLogger(Accounts.class);

  public record Details(Person.Profile profile, String email, int acceptanceYear) {
    private static Details of(Person person) {
      return new Details(person.profile(), person.email().value(), person.acceptanceYear());
    }
  }

  private final People people;
  private final Credentials credentials;
  private final AccountRemoval removal;
  private final AccountRevocations revocations;
  private final RecentSignIn recentSignIn;
  private final SignInNotices notices;
  private final UsableAdminGuard usableAdmins;

  Accounts(
      People people,
      Credentials credentials,
      AccountRemoval removal,
      AccountRevocations revocations,
      RecentSignIn recentSignIn,
      SignInNotices notices,
      UsableAdminGuard usableAdmins) {
    this.people = people;
    this.credentials = credentials;
    this.removal = removal;
    this.revocations = revocations;
    this.recentSignIn = recentSignIn;
    this.notices = notices;
    this.usableAdmins = usableAdmins;
  }

  @Transactional
  public void create(NewPerson person, NewPassword password) {
    this.usableAdmins.lockAndVerifyAdmin();
    requireCurrentSession();
    if (this.people.findId(person.email()).isPresent()) throw emailTaken();
    try {
      this.people.create(person, password);
    } catch (People.CidTaken e) {
      throw Refusal.field("cid", "Cid is already in use");
    } catch (People.EmailTaken e) {
      throw emailTaken();
    }
  }

  @Transactional
  public void change(UserId id, Details changed, Optional<Details> loaded) {
    var admin = this.usableAdmins.lockAndVerifyAdmin();
    var before = this.people.lockExisting(id);
    if (loaded.isPresent() && !loaded.get().equals(Details.of(before))) throw Refusal.changed();

    var email = new Email(changed.email());
    boolean newAddress = !email.sameAddress(before.email());
    if (newAddress) {
      if (!this.recentSignIn.isRecent()) throw Refusal.denied();
      if (this.people.isUsedByAnother(email, id)) throw emailTaken();
    } else {
      requireCurrentSession();
    }
    try {
      this.people.change(before, changed.profile(), changed.acceptanceYear(), email);
    } catch (People.EmailTaken e) {
      throw emailTaken();
    }
    if (!email.equals(before.email())) this.revocations.withdrawMail(id);
    if (newAddress) requireVerificationAndNotifyBothAddresses(admin, before);
  }

  private void requireVerificationAndNotifyBothAddresses(UserId admin, Person before) {
    var id = before.id();
    this.revocations.withdrawEmailChange(id);
    this.credentials.requireEmailRecoveryVerification(id);
    LOGGER.warn(
        "Admin {} changed the email of the user {}; email recovery is off until it is verified",
        admin.value(),
        id.value());
    this.notices.emailChangedByAdmin(id, before.email());
  }

  private static Refusal emailTaken() {
    return Refusal.field("email", "Email is already in use");
  }

  @Transactional
  public void setLocked(UserId id, boolean locked) {
    var usableAdmin = lockAdminsAndVerifySession();
    if (locked && Caller.isMe(id)) throw Refusal.notPossible("You cannot lock your own account");
    this.revocations.setLocked(id, locked);
    usableAdmin.assertUsableAdminRemains();
  }

  @Transactional
  public void delete(UserId id) {
    lockAdminsAndVerifySession().assertUsableAdminRemainsWithout(id);
    this.removal.remove(id);
  }

  private UsableAdminGuard.Check lockAdminsAndVerifySession() {
    var usableAdmin = this.usableAdmins.lockForAdminChange();
    requireCurrentSession();
    return usableAdmin;
  }

  private void requireCurrentSession() {
    if (!this.recentSignIn.isCurrent()) throw Refusal.denied();
  }
}
