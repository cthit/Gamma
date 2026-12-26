package it.chalmers.gamma.registration;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.LinkMailLimit;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EvenTiming;
import it.chalmers.gamma.signin.PasswordResets;
import it.chalmers.gamma.signin.PasswordResets.Purpose;
import it.chalmers.gamma.signin.SignInLookup;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

@Service
class PasswordResetMail {
  private static final int MAX_LINKS_PER_DAY = 3;

  private final People people;
  private final SignInLookup signIn;
  private final PasswordResets links;
  private final Mail mail;
  private final DailyCounters limits;
  private final LinkMailLimit linkLimit;
  private final EvenTiming timing;
  private final TransactionOperations transactions;
  private final String baseUrl;

  PasswordResetMail(
      People people,
      SignInLookup signIn,
      PasswordResets links,
      Mail mail,
      DailyCounters limits,
      LinkMailLimit linkLimit,
      EvenTiming timing,
      TransactionOperations transactions,
      @Value("${application.base-url}") String baseUrl) {
    this.people = people;
    this.signIn = signIn;
    this.links = links;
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
            .findForUpdate(owner)
            .filter(person -> mayGetLink(person, requestedAddress))
            .ifPresent(this::mailLink));
  }

  private boolean mayGetLink(Person person, Optional<Email> requestedAddress) {
    return this.signIn.forEmailRecovery(person.id()).isPresent()
        && requestedAddress.map(person.email()::sameAddress).orElse(true);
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
}
