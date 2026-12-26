package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.PasswordResets;
import it.chalmers.gamma.signin.PasswordResets.Purpose;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.SignInMethods;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.SignInReset;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Getting someone back in who has no way left to do it themselves.
 *
 * <p>An administrator makes a link and hands it over once they are sure who they are talking to. It
 * lets that person choose anew how they sign in.
 */
@Service
public class AdminRecovery {

  private static final Logger LOGGER = LoggerFactory.getLogger(AdminRecovery.class);

  private final UsableAdminGuard admins;
  private final RecentSignIn recentSignIn;
  private final People people;
  private final Credentials credentials;
  private final PasswordResets links;
  private final SignInReset reset;
  private final SignInNotices notices;
  private final String baseUrl;

  AdminRecovery(
      UsableAdminGuard admins,
      RecentSignIn recentSignIn,
      People people,
      Credentials credentials,
      PasswordResets links,
      SignInReset reset,
      SignInNotices notices,
      @Value("${application.base-url}") String baseUrl) {
    this.admins = admins;
    this.recentSignIn = recentSignIn;
    this.people = people;
    this.credentials = credentials;
    this.links = links;
    this.reset = reset;
    this.notices = notices;
    this.baseUrl = baseUrl;
  }

  /** Nothing they had before works after this, in case they lost it to someone else. */
  @Transactional
  public String issueLink(UserId user) {
    var admin = this.admins.lockAndVerifyAdmin();
    if (user.equals(admin)) {
      throw Refusal.notPossible("Admins can't reset how they sign in themselves.");
    }
    this.people.lock(user);
    if (!this.recentSignIn.isRecent()) throw Refusal.denied();
    var methods = this.credentials.methods(user).orElseThrow(Person::notFound);
    if (methods.admin()) {
      throw Refusal.notPossible(
          "Remove this user's admin rights first, recover their account, and give the rights back"
              + " once they have set up a new passkey.");
    }
    if (methods.locked()) {
      throw Refusal.notPossible("Unlock this user before resetting how they sign in.");
    }
    this.reset.byAdmin(user);
    String token = this.links.issue(user, Purpose.ADMIN_RECOVERY);
    this.notices.changed(
        user,
        "An admin reset how you sign in. Your old credentials and sessions were revoked. Email"
            + " recovery is off until you verify a current email address.");
    LOGGER.warn(
        "Admin {} reset how the user {} signs in and issued a recovery link",
        admin.value(),
        user.value());
    return this.baseUrl + "/admin-recovery?token=" + token;
  }

  public boolean isValid(String token) {
    return this.links.owner(token, Purpose.ADMIN_RECOVERY).filter(this::allowsRecovery).isPresent();
  }

  /** Empty if the link is not valid, or no longer. It works once. */
  @Transactional
  public Optional<SessionStart> redeem(String token) {
    var owner = this.links.owner(token, Purpose.ADMIN_RECOVERY);
    if (owner.isEmpty()) return Optional.empty();
    var user = owner.get();
    this.people.lock(user);
    if (!allowsRecovery(user) || !this.links.use(token, Purpose.ADMIN_RECOVERY)) {
      return Optional.empty();
    }
    var start = this.reset.byAdmin(user);
    this.notices.changed(
        user,
        "An admin-issued recovery link was used to set up new sign-in credentials. Email recovery"
            + " remains off.");
    return Optional.of(start);
  }

  private boolean allowsRecovery(UserId user) {
    return this.credentials.methods(user).filter(SignInMethods::allowsRecovery).isPresent();
  }
}
