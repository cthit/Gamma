package it.chalmers.gamma.registration;

import static it.chalmers.gamma.access.AccessGuard.isNotSignedIn;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.LinkMailLimit;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EvenTiming;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.PasswordResetToken;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

@Service
public class RequestPasswordReset {
  private final AccessGuard access;
  private final People users;
  private final People locks;
  private final PasswordResetRepository tokens;
  private final DailyCounters limits;
  private final Mail mailService;
  private final TransactionOperations transactions;
  private final LinkMailLimit deliveryLimit;
  private final EvenTiming timing;
  private final String baseUrl;

  public RequestPasswordReset(
      AccessGuard access,
      People users,
      People locks,
      PasswordResetRepository tokens,
      DailyCounters limits,
      Mail mailService,
      TransactionOperations transactions,
      LinkMailLimit deliveryLimit,
      EvenTiming timing,
      @Value("${application.base-url}") String baseUrl) {
    this.deliveryLimit = deliveryLimit;
    this.timing = timing;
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
    this.timing.run(() -> findRecipient(cidOrEmail.toLowerCase(Locale.ROOT)));
  }

  private void findRecipient(String identifier) {
    if (Email.RULE.problemWith(identifier) == null) {
      var email = new Email(identifier);
      users.findId(email).ifPresent(user -> request(user, Optional.of(email)));
    } else if (Cid.RULE.problemWith(identifier) == null) {
      users.findId(new Cid(identifier)).ifPresent(user -> request(user, Optional.empty()));
    }
  }

  private void request(UserId user, Optional<Email> expected) {
    if (!limits.countUpTo(3, user.value() + "-password-reset")) return;
    if (eligibleRecipient(user, expected).isEmpty() || !deliveryLimit.countLink()) return;
    transactions.executeWithoutResult(status -> {
      locks.lock(user);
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
        email,
        subject,
        message,
        PasswordResetToken.LIFETIME);
  }
}
