package it.chalmers.gamma.signin.methods;

import static it.chalmers.gamma.access.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AccountLock;
import it.chalmers.gamma.people.UserRepository.UserNotFoundException;
import it.chalmers.gamma.registration.PasswordResetRepository;
import it.chalmers.gamma.registration.PasswordResetRepository.TokenNotFoundRuntimeException;
import it.chalmers.gamma.registration.PasswordResetToken;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.RecoveryCredentials;
import it.chalmers.gamma.signin.SignInChanged;
import it.chalmers.gamma.signin.SignInRequirements;
import it.chalmers.gamma.signin.UsableAdminGuard;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminRecovery {
  private static final Logger LOGGER = LoggerFactory.getLogger(AdminRecovery.class);
  private final AccessGuard access;
  private final UsableAdminGuard admins;
  private final RecentSignIn recent;
  private final AccountLock accounts;
  private final SignInRequirements requirements;
  private final PasswordResetRepository tokens;
  private final RecoveryCredentials credentials;
  private final ApplicationEventPublisher events;
  private final String baseUrl;

  public AdminRecovery(
      AccessGuard access,
      UsableAdminGuard admins,
      RecentSignIn recent,
      AccountLock accounts,
      SignInRequirements requirements,
      PasswordResetRepository tokens,
      RecoveryCredentials credentials,
      ApplicationEventPublisher events,
      @Value("${application.base-url}") String baseUrl) {
    this.access = access;
    this.admins = admins;
    this.recent = recent;
    this.accounts = accounts;
    this.requirements = requirements;
    this.tokens = tokens;
    this.credentials = credentials;
    this.events = events;
    this.baseUrl = baseUrl;
  }

  @Transactional
  public String issueLink(UUID id)
      throws RequiresDemotionException, UserLockedException, SelfRecoveryException {
    var actor = admins.lockAdminActor();
    var user = new UserId(id);
    if (user.equals(actor)) throw new SelfRecoveryException();
    accounts.lockForUpdate(user);
    if (!recent.isRecent()) throw new AccessGuard.AccessDeniedException();
    var target = requirements.find(user).orElseThrow(UserNotFoundException::new);
    if (target.admin()) throw new RequiresDemotionException();
    credentials.resetByAdmin(target.recovery().orElseThrow(UserLockedException::new));
    var token = PasswordResetToken.generate();
    tokens.issue(user, token, PasswordResetRepository.Purpose.ADMIN_RECOVERY);
    events.publishEvent(
        new SignInChanged(
            user,
            "An admin reset how you sign in. Your old credentials and sessions were revoked. Email recovery is off until you verify a current email address."));
    LOGGER.warn(
        "Admin {} reset how the user {} signs in and issued a recovery link", actor.value(), id);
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
    accounts.lockForUpdate(user);
    var recovery =
        requirements
            .find(user)
            .flatMap(SignInRequirements.UserSignInMethods::recovery)
            .orElseThrow(TokenNotFoundRuntimeException::new);
    tokens.useAdminRecoveryToken(token);
    var start = credentials.resetByAdmin(recovery);
    events.publishEvent(
        new SignInChanged(
            user,
            "An admin-issued recovery link was used to set up new sign-in credentials. Email recovery remains off."));
    return start;
  }

  public static final class RequiresDemotionException extends Exception {}

  public static final class UserLockedException extends Exception {}

  public static final class SelfRecoveryException extends Exception {}
}
