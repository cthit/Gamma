package it.chalmers.gamma.app.user.emailchange;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.CurrentPassword;
import it.chalmers.gamma.app.user.LinkDeliveryLimit;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.RecoverySettings;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository.EmailChange;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeToken;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Service
public class UserEmailChangeFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(UserEmailChangeFacade.class);
  private static final int MAX_ATTEMPTS_PER_DAY = 10;
  private static final int MAX_REQUESTS_PER_DAY = 5;

  private final AccessGuard accessGuard;
  private final UserRepository userRepository;
  private final CredentialRepository credentials;
  private final RecoverySettings recoverySettings;
  private final EmailChangeRepository emailChangeRepository;
  private final MailService mailService;
  private final ThrottlingService throttlingService;
  private final RecentSignIn recentSignIn;
  private final String baseUrl;
  private final LinkDeliveryLimit deliveryLimit;
  private final TransactionOperations transactions;

  public UserEmailChangeFacade(
      AccessGuard accessGuard,
      UserRepository userRepository,
      CredentialRepository credentials,
      RecoverySettings recoverySettings,
      EmailChangeRepository emailChangeRepository,
      MailService mailService,
      ThrottlingService throttlingService,
      RecentSignIn recentSignIn,
      TransactionOperations transactions,
      LinkDeliveryLimit deliveryLimit,
      @Value("${application.base-url}") String baseUrl) {
    this.transactions = transactions;
    this.deliveryLimit = deliveryLimit;
    this.accessGuard = accessGuard;
    this.recentSignIn = recentSignIn;
    this.userRepository = userRepository;
    this.credentials = credentials;
    this.recoverySettings = recoverySettings;
    this.emailChangeRepository = emailChangeRepository;
    this.mailService = mailService;
    this.throttlingService = throttlingService;
    this.baseUrl = baseUrl;
  }

  public void requestEmailChange(String newEmailString, String currentPassword)
      throws ConfirmationExpiredException,
          PasswordIncorrectException,
          EmailUnchangedException,
          EmailAlreadyInUseException,
          TooManyRequestsException {
    GammaUser me = signedInUser();

    boolean hasPassword = this.credentials.hasPassword(me.id());
    if (!hasPassword && !this.recentSignIn.isRecent()) {
      throw new ConfirmationExpiredException();
    }

    if (!this.throttlingService.canProceed(
        me.id().value() + "-email-change-attempt", MAX_ATTEMPTS_PER_DAY)) {
      LOGGER.info("Throttling email change attempts for user {}", me.id().value());
      throw new TooManyRequestsException();
    }

    if (hasPassword && !CurrentPassword.matches(credentials, me.id(), currentPassword)) {
      throw new PasswordIncorrectException();
    }

    Email newEmail = new Email(newEmailString);

    if (newEmail.sameAddress(me.extended().email())
        && !this.recoverySettings.emailRecoveryRequiresVerification(me.id())) {
      throw new EmailUnchangedException();
    }

    if (addressTaken(newEmail, me.id())) {
      throw new EmailAlreadyInUseException();
    }

    if (!this.throttlingService.canProceed(
        me.id().value() + "-email-change", MAX_REQUESTS_PER_DAY)) {
      LOGGER.info("Throttling email change requests for user {}", me.id().value());
      throw new TooManyRequestsException();
    }

    if (!deliveryLimit.reserve()) throw new TooManyRequestsException();
    transactions.executeWithoutResult(status -> {
      GammaUser current = lockSignedInUser();
      if (current.extended().version() != me.extended().version())
        throw new AccessGuard.AccessDeniedException();
      var token = emailChangeRepository.create(me.id(), newEmail);
      sendConfirmationMail(me.id(), newEmail, token);
    });
  }

  public Optional<String> getPendingEmail(String token) {
    return this.emailChangeRepository
        .get(new EmailChangeToken(token), accessGuard.requireUser().userId())
        .map(change -> change.newEmail().value());
  }

  @Transactional(rollbackFor = {EmailAlreadyInUseException.class, InvalidTokenException.class})
  public String confirmEmailChange(String token)
      throws InvalidTokenException, EmailAlreadyInUseException {
    GammaUser me = lockSignedInUser();
    Email oldEmail = me.extended().email();

    EmailChange change =
        this.emailChangeRepository
            .use(new EmailChangeToken(token), me.id())
            .orElseThrow(InvalidTokenException::new);

    mailService.cancelChallenge(new Challenge(Flow.EMAIL_CHANGE, me.id().value().toString()));
    if (addressTaken(change.newEmail(), me.id())) {
      throw new EmailAlreadyInUseException();
    }

    try {
      this.userRepository.setEmail(me.id(), oldEmail, change.newEmail());
      this.recoverySettings.confirmRecoveryEmail(me.id());
    } catch (UserRepository.EmailAlreadyInUseException e) {
      throw new EmailAlreadyInUseException();
    } catch (UserRepository.EmailChangedException e) {
      throw new InvalidTokenException();
    }

    this.mailService.cancelChallenge(
        new Challenge(Flow.PASSWORD_RESET, me.id().value().toString()));

    LOGGER.info("User {} confirmed a change of their email", me.id().value());

    sendChangedNotificationMail(me, oldEmail, change.newEmail());

    return change.newEmail().value();
  }

  private boolean addressTaken(Email email, UserId current) {
    return userRepository.findId(email).filter(id -> !id.equals(current)).isPresent();
  }

  private GammaUser lockSignedInUser() {
    var me =
        userRepository
            .lockForChange(accessGuard.requireUser().userId())
            .orElseThrow(AccessGuard.AccessDeniedException::new);
    if (me.extended().locked() || !recentSignIn.isCurrent()) {
      throw new AccessGuard.AccessDeniedException();
    }
    return me;
  }

  private GammaUser signedInUser() {
    return userRepository
        .get(accessGuard.requireUser().userId())
        .orElseThrow(AccessGuard.AccessDeniedException::new);
  }

  private void sendConfirmationMail(UserId owner, Email newEmail, EmailChangeToken token) {
    String link = this.baseUrl + "/me/confirm-email?token=" + token.value();

    String message =
        """
        Someone asked to use this email for an account at the IT division of Chalmers.
        If that was you, open the link below while signed in to confirm it. The link is valid for %d minutes.
        %s

        If you didn't ask for this, you can ignore this mail and nothing will change.
        """
            .formatted(EmailChangeRepository.VALIDITY.toMinutes(), link);

    this.mailService.sendChallenge(
        new Challenge(Flow.EMAIL_CHANGE, owner.value().toString()),
        newEmail.value(),
        "Confirm your new email at the IT division of Chalmers",
        message,
        EmailChangeRepository.VALIDITY);
  }

  private void sendChangedNotificationMail(GammaUser me, Email oldEmail, Email newEmail) {
    String message =
        """
        The email for the account %s at the IT division of Chalmers was changed from this address to %s.
        If you didn't do this, contact ita@chalmers.it as soon as possible.
        """
            .formatted(me.cid().value(), newEmail.value());

    this.mailService.sendSecurityNotification(
        oldEmail.value(), "Your email at the IT division of Chalmers was changed", message);
  }

  public static final class ConfirmationExpiredException extends Exception {}

  public static final class PasswordIncorrectException extends Exception {}

  public static final class EmailUnchangedException extends Exception {}

  public static final class EmailAlreadyInUseException extends Exception {}

  public static final class TooManyRequestsException extends Exception {}

  public static final class InvalidTokenException extends Exception {}
}
