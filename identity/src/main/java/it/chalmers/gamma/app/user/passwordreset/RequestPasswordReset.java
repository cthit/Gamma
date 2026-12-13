package it.chalmers.gamma.app.user.passwordreset;

import static it.chalmers.gamma.app.authentication.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.TimerBlock;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.LinkDeliveryLimit;
import it.chalmers.gamma.app.user.domain.AccountLock;
import it.chalmers.gamma.app.user.domain.AccountLookup;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import it.chalmers.gamma.app.validation.SuccessfulValidation;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

@Service
public class RequestPasswordReset {
  private final AccessGuard access;
  private final AccountLookup users;
  private final AccountLock locks;
  private final PasswordResetRepository tokens;
  private final ThrottlingService limits;
  private final MailService mailService;
  private final TransactionOperations transactions;
  private final LinkDeliveryLimit deliveryLimit;
  private final String baseUrl;

  public RequestPasswordReset(
      AccessGuard access,
      AccountLookup users,
      AccountLock locks,
      PasswordResetRepository tokens,
      ThrottlingService limits,
      MailService mailService,
      TransactionOperations transactions,
      LinkDeliveryLimit deliveryLimit,
      @Value("${application.base-url}") String baseUrl) {
    this.deliveryLimit = deliveryLimit;
    this.access = access;
    this.users = users;
    this.locks = locks;
    this.tokens = tokens;
    this.limits = limits;
    this.mailService = mailService;
    this.transactions = transactions;
    this.baseUrl = baseUrl;
  }

  public void request(String cidOrEmail) {
    access.require(isNotSignedIn());
    TimerBlock.minimum(3000).execute(() -> findRecipient(cidOrEmail.toLowerCase(Locale.ROOT)));
  }

  private void findRecipient(String identifier) {
    if (new Email.EmailValidator().validate(identifier) instanceof SuccessfulValidation) {
      var email = new Email(identifier);
      users.findId(email).ifPresent(user -> request(user, Optional.of(email)));
    } else if (new Cid.CidValidator().validate(identifier) instanceof SuccessfulValidation) {
      users.findId(new Cid(identifier)).ifPresent(user -> request(user, Optional.empty()));
    }
  }

  private void request(UserId user, Optional<Email> expected) {
    if (!limits.canProceed(user.value() + "-password-reset", 3)) return;
    if (eligibleRecipient(user, expected).isEmpty() || !deliveryLimit.reserve()) return;
    transactions.executeWithoutResult(status -> {
      locks.lockForUpdate(user);
      eligibleRecipient(user, expected)
          .ifPresent(recipient -> {
            var token = PasswordResetToken.generate();
            tokens.issue(user, token, PasswordResetRepository.Purpose.EMAIL);
            sendPasswordResetTokenMail(user, recipient.email(), token);
          });
    });
  }

  private Optional<PasswordResetRepository.Recipient> eligibleRecipient(
      UserId user, Optional<Email> expected) {
    return tokens.recipient(user).filter(recipient -> recipient.accepts(expected));
  }

  private String generatePasswordResetLink(PasswordResetToken token) {
    return this.baseUrl + "/forgot-password/finalize?token=" + token.value();
  }

  private void sendPasswordResetTokenMail(UserId owner, Email email, PasswordResetToken token) {
    String subject = "Password reset for Account at IT division of Chalmers";

    String resetUrl = generatePasswordResetLink(token);

    String message =
        """
        A password reset have been requested for this account, if you have not requested this mail, feel free to ignore it.
        The link is valid for 15 minutes. Click here to reset password:
        %s
        """
            .formatted(resetUrl);

    this.mailService.sendChallenge(
        new Challenge(Flow.PASSWORD_RESET, owner.value().toString()),
        email.value(),
        subject,
        message,
        PasswordResetToken.LIFETIME);
  }
}
