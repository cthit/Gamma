package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.LinkDeliveryLimit;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.ThrottlingService;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.EmailChangeRepository;
import it.chalmers.gamma.signin.EmailChangeToken;
import it.chalmers.gamma.signin.PageRedirects;
import it.chalmers.gamma.signin.RecentSignIn;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Changes the email of the person who is signed in, once they have followed a link mailed to the
 * new address.
 *
 * <p>The email can recover the account, so asking takes the password, or a recent sign-in from
 * those who have none.
 */
@Service
public class EmailChange {
  private static final Logger LOGGER = LoggerFactory.getLogger(EmailChange.class);
  private static final int MAX_ATTEMPTS_PER_DAY = 10;
  private static final int MAX_REQUESTS_PER_DAY = 5;

  private final People people;
  private final Credentials credentials;
  private final RecentSignIn recentSignIn;
  private final EmailChangeRepository pending;
  private final MailService mail;
  private final ThrottlingService limits;
  private final LinkDeliveryLimit deliveryLimit;
  private final TransactionOperations transactions;
  private final String baseUrl;

  EmailChange(
      People people,
      Credentials credentials,
      RecentSignIn recentSignIn,
      EmailChangeRepository pending,
      MailService mail,
      ThrottlingService limits,
      LinkDeliveryLimit deliveryLimit,
      TransactionOperations transactions,
      @Value("${application.base-url}") String baseUrl) {
    this.people = people;
    this.credentials = credentials;
    this.recentSignIn = recentSignIn;
    this.pending = pending;
    this.mail = mail;
    this.limits = limits;
    this.deliveryLimit = deliveryLimit;
    this.transactions = transactions;
    this.baseUrl = baseUrl;
  }

  /**
   * Mails the link. The limits are counted before the transaction starts, so that a refusal does
   * not give the attempt back.
   */
  public void request(Email newEmail, String currentPassword) {
    var me = this.people.find(Caller.me()).orElseThrow(Refusal::denied);
    boolean hasPassword = this.credentials.hasPassword(me.id());
    if (!hasPassword && !this.recentSignIn.isRecent()) throw PageRedirects.confirmSignIn();
    limit(me.id().value() + "-email-change-attempt", MAX_ATTEMPTS_PER_DAY);
    if (hasPassword && !this.credentials.isPassword(me.id(), currentPassword)) {
      throw Refusal.field("currentPassword", "Password is not correct");
    }
    // Someone whose address was set by an administrator verifies it by changing to the same one.
    if (newEmail.sameAddress(me.email())
        && !this.credentials.emailRecoveryRequiresVerification(me.id())) {
      throw Refusal.field("newEmail", "This is already your email");
    }
    if (this.people.isUsedByAnother(newEmail, me.id())) {
      throw Refusal.field("newEmail", "Another account already uses this email");
    }
    limit(me.id().value() + "-email-change", MAX_REQUESTS_PER_DAY);
    if (!this.deliveryLimit.reserve()) throw tooManyRequests();
    this.transactions.executeWithoutResult(transaction -> {
      if (lockMe().version() != me.version()) throw Refusal.denied();
      mailLink(me.id(), newEmail, this.pending.create(me.id(), newEmail));
    });
  }

  private void limit(String key, int perDay) {
    if (this.limits.canProceed(key, perDay)) return;
    LOGGER.info("Throttling {}", key);
    throw tooManyRequests();
  }

  private static Refusal tooManyRequests() {
    return Refusal.field("newEmail", "Too many email change requests, please try again tomorrow");
  }

  /** The address a link is for, if it is still usable by the person who is signed in. */
  Optional<Email> requested(EmailChangeToken token) {
    return this.pending.get(token, Caller.me()).map(EmailChangeRepository.EmailChange::newEmail);
  }

  @Transactional
  public Email confirm(EmailChangeToken token) {
    var me = lockMe();
    var newEmail =
        this.pending
            .use(token, me.id())
            .map(EmailChangeRepository.EmailChange::newEmail)
            .orElseThrow(() ->
                Refusal.notPossible(
                    "The confirmation link is invalid, has expired or has already been used."
                        + " Make sure you are signed in to the account that asked for the"
                        + " change, or ask for a new link from your account page."));
    this.mail.cancelChallenge(new Challenge(Flow.EMAIL_CHANGE, me.id().value().toString()));
    if (this.people.isUsedByAnother(newEmail, me.id())) throw takenMeanwhile();
    try {
      this.people.change(me, me.profile(), me.acceptanceYear(), newEmail);
    } catch (People.EmailTaken e) {
      throw takenMeanwhile();
    }
    this.credentials.confirmRecoveryEmail(me.id());
    this.mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, me.id().value().toString()));
    LOGGER.info("User {} confirmed a change of their email", me.id().value());
    tellPreviousAddress(me, newEmail);
    return newEmail;
  }

  private static Refusal takenMeanwhile() {
    return Refusal.notPossible(
        "Another account started using this email, so it could not be changed.");
  }

  private Person lockMe() {
    var me = this.people.lock(Caller.me()).orElseThrow(Refusal::denied);
    if (me.locked() || !this.recentSignIn.isCurrent()) throw Refusal.denied();
    return me;
  }

  private void mailLink(UserId owner, Email newEmail, EmailChangeToken token) {
    String link = this.baseUrl + "/me/confirm-email?token=" + token.value();
    this.mail.sendChallenge(
        new Challenge(Flow.EMAIL_CHANGE, owner.value().toString()),
        newEmail.value(),
        "Confirm your new email at the IT division of Chalmers",
        """
        Someone asked to use this email for an account at the IT division of Chalmers.
        If that was you, open the link below while signed in to confirm it. The link is valid for %d minutes.
        %s

        If you didn't ask for this, you can ignore this mail and nothing will change.
        """
            .formatted(EmailChangeRepository.VALIDITY.toMinutes(), link),
        EmailChangeRepository.VALIDITY);
  }

  private void tellPreviousAddress(Person me, Email newEmail) {
    this.mail.sendSecurityNotification(
        me.email().value(),
        "Your email at the IT division of Chalmers was changed",
        """
        The email for the account %s at the IT division of Chalmers was changed from this address to %s.
        If you didn't do this, contact ita@chalmers.it as soon as possible.
        """
            .formatted(me.cid().value(), newEmail.value()));
  }
}
