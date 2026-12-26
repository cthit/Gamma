package it.chalmers.gamma.signin.methods;

import static it.chalmers.gamma.access.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.PasswordResetRepository.TokenNotFoundRuntimeException;
import it.chalmers.gamma.signin.PasswordResetToken;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoveryCredentials;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.SignInRequirements;
import it.chalmers.gamma.signin.UsableAdminGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminRecovery {
  private static final Logger LOGGER = LoggerFactory.getLogger(AdminRecovery.class);
  private final AccessGuard access;
  private final UsableAdminGuard admins;
  private final RecentSignIn recent;
  private final People accounts;
  private final SignInRequirements requirements;
  private final PasswordResetRepository tokens;
  private final RecoveryCredentials credentials;
  private final SignInNotices notices;
  private final String baseUrl;

  public AdminRecovery(
      AccessGuard access,
      UsableAdminGuard admins,
      RecentSignIn recent,
      People accounts,
      SignInRequirements requirements,
      PasswordResetRepository tokens,
      RecoveryCredentials credentials,
      SignInNotices notices,
      @Value("${application.base-url}") String baseUrl) {
    this.access = access;
    this.admins = admins;
    this.recent = recent;
    this.accounts = accounts;
    this.requirements = requirements;
    this.tokens = tokens;
    this.credentials = credentials;
    this.notices = notices;
    this.baseUrl = baseUrl;
  }

  @Transactional
  public String issueLink(UserId user) {
    var actor = admins.lockAdminActor();
    if (user.equals(actor))
      throw Refusal.notPossible("Admins can't reset how they sign in themselves.");
    accounts.lock(user);
    if (!recent.isRecent()) throw new AccessGuard.AccessDeniedException();
    var target = requirements.find(user).orElseThrow(Person::notFound);
    if (target.admin()) {
      throw Refusal.notPossible(
          "Remove this user's admin rights first, recover their account, and give the rights back once"
              + " they have set up a new passkey.");
    }
    credentials.resetByAdmin(
        target
            .recovery()
            .orElseThrow(
                () -> Refusal.notPossible("Unlock this user before resetting how they sign in.")));
    var token = PasswordResetToken.generate();
    tokens.issue(user, token, PasswordResetRepository.Purpose.ADMIN_RECOVERY);
    notices.changed(
        user,
        "An admin reset how you sign in. Your old credentials and sessions were revoked. Email recovery is off until you verify a current email address.");
    LOGGER.warn(
        "Admin {} reset how the user {} signs in and issued a recovery link",
        actor.value(),
        user.value());
    return baseUrl + "/admin-recovery?token=" + token.value();
  }

  public boolean isValid(String input) {
    access.require(isNotSignedIn());
    return tokens
        .getUserOfValidAdminRecoveryToken(new PasswordResetToken(input))
        .flatMap(requirements::find)
        .filter(methods -> methods.account().allowsRecovery())
        .isPresent();
  }

  @Transactional
  public SessionStart redeem(String input) {
    access.require(isNotSignedIn());
    var token = new PasswordResetToken(input);
    var user =
        tokens
            .getUserOfValidAdminRecoveryToken(token)
            .orElseThrow(TokenNotFoundRuntimeException::new);
    accounts.lock(user);
    var recovery =
        requirements
            .find(user)
            .flatMap(SignInRequirements.UserSignInMethods::recovery)
            .orElseThrow(TokenNotFoundRuntimeException::new);
    tokens.useAdminRecoveryToken(token);
    var start = credentials.resetByAdmin(recovery);
    notices.changed(
        user,
        "An admin-issued recovery link was used to set up new sign-in credentials. Email recovery remains off.");
    return start;
  }
}
