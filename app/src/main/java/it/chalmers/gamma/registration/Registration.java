package it.chalmers.gamma.registration;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.UPPERCASE;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.LinkMailLimit;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.NewPerson;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.EvenTiming;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.signin.SentCode;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * How someone on the allow list creates their own account:
 *
 * <ol>
 *   <li>They type their cid, and get a link by mail at Chalmers. That proves the cid.
 *   <li>They follow the link and type the address they want to use, and get a code there.
 *   <li>They type the code. That proves the address.
 *   <li>They type the rest, and the account is created.
 * </ol>
 *
 * <p>What they have done so far is kept as a {@link PendingRegistration}. Its id is given to the
 * browser that started it, and to no one else.
 *
 * <p>The pending registrations and the limits are in Redis, where nothing is undone when a
 * transaction in the database fails. So limits are counted before a transaction starts, and a
 * pending registration is deleted after the account is saved.
 */
@Service
class Registration {
  private static final Logger LOGGER = LoggerFactory.getLogger(Registration.class);
  private static final int MAX_LINKS_PER_DAY = 3;
  private static final int MAX_CODES_PER_LINK = 5;
  private static final int MAX_WRONG_CODES_PER_LINK = 10;

  private final AllowList allowList;
  private final ActivationLinks activationLinks;
  private final PendingRegistrations pending;
  private final People people;
  private final DailyCounters limits;
  private final LinkMailLimit linkLimit;
  private final EvenTiming timing;
  private final TransactionOperations transactions;

  Registration(
      AllowList allowList,
      ActivationLinks activationLinks,
      PendingRegistrations pending,
      People people,
      DailyCounters limits,
      LinkMailLimit linkLimit,
      EvenTiming timing,
      TransactionOperations transactions) {
    this.allowList = allowList;
    this.activationLinks = activationLinks;
    this.pending = pending;
    this.people = people;
    this.limits = limits;
    this.linkLimit = linkLimit;
    this.timing = timing;
    this.transactions = transactions;
  }

  /** Neither the answer nor its time tells whether a link was mailed. */
  void mailLink(Cid cid) {
    this.timing.run(() -> {
      if (!this.limits.countUpTo(MAX_LINKS_PER_DAY, cid.value() + "-activation")) {
        LOGGER.info("Throttling an activation and its email...");
        return;
      }
      if (this.allowList.has(cid) && this.linkLimit.countLink()) this.activationLinks.mailLink(cid);
    });
  }

  boolean isLinkValid(String token) {
    return this.activationLinks.validUntil(token).isPresent();
  }

  /** If it can still be finished. Changes nothing in the database, so that a page can ask. */
  Optional<PendingRegistration> find(String id) {
    return this.pending.find(id).filter(registration -> isLinkValid(registration.token()));
  }

  /**
   * Mails a code to the address.
   *
   * @param replaced the registration this browser had before, if any
   * @return the id of the new one, or empty if the link is not valid
   */
  Optional<String> start(String token, Email email, Optional<String> replaced) {
    var linkValidUntil = this.activationLinks.validUntil(token);
    if (linkValidUntil.isEmpty()) return Optional.empty();
    if (this.people.findId(email).isPresent()) {
      LOGGER.info("An email in use was given when registering");
      // Does not say that the address has an account.
      throw Refusal.notPossible(
          "Please double check what you have entered. Contact IT support if the problem persists.");
    }
    if (!reserveCodeDelivery(token)) {
      throw Refusal.notPossible(
          "No more codes can be mailed for this registration link. Request a new registration link"
              + " to try again, or contact IT support for help.");
    }
    replaced.ifPresent(this::discardPendingEmail);
    var registration =
        new PendingRegistration(
            Tokens.generate(64, UPPERCASE, LOWERCASE, NUMBERS),
            token,
            email,
            SentCode.generate(),
            false,
            linkValidUntil.get());
    this.pending.save(registration);
    if (this.activationLinks.mailEmailCode(registration)) return Optional.of(registration.id());
    this.pending.delete(registration.id());
    return Optional.empty();
  }

  enum Resent {
    /** Or the address is already confirmed, so that no code is needed. */
    SENT,
    TOO_SOON,
    TOO_MANY,
    NO_REGISTRATION
  }

  Resent resendCode(String id) {
    var found = findOrForget(id);
    if (found.isEmpty()) return Resent.NO_REGISTRATION;
    var registration = found.get();
    if (registration.emailConfirmed()) return Resent.SENT;
    if (!registration.code().canResend(Instant.now())) return Resent.TOO_SOON;
    if (!reserveCodeDelivery(registration.token())) return Resent.TOO_MANY;

    var code = SentCode.generate();
    if (!this.pending.replaceCodeIfCurrent(registration, code)) {
      // Another click was faster. Its code is the one that counts, and ours is not mailed.
      this.limits.uncount(codesKey(registration.token()));
      return this.pending.find(id).isPresent() ? Resent.SENT : Resent.NO_REGISTRATION;
    }
    if (this.activationLinks.mailEmailCode(registration.withCode(code))) return Resent.SENT;
    this.pending.delete(id);
    return Resent.NO_REGISTRATION;
  }

  private boolean reserveCodeDelivery(String token) {
    if (this.limits.countUpTo(MAX_CODES_PER_LINK, codesKey(token))) return true;
    LOGGER.info("Throttled the codes mailed for a registration");
    return false;
  }

  private static String codesKey(String token) {
    return "register-email-mail:" + Tokens.hash(token);
  }

  enum CodeCheck {
    CONFIRMED,
    WRONG,
    EXPIRED,
    /** The link no longer works either. */
    TOO_MANY_WRONG,
    NO_REGISTRATION
  }

  CodeCheck confirmEmail(String id, String typedCode) {
    var found = findOrForget(id);
    if (found.isEmpty()) return CodeCheck.NO_REGISTRATION;
    var registration = found.get();
    if (registration.emailConfirmed()) return CodeCheck.CONFIRMED;

    // Counted before the code is compared, so that guesses sent at once can't share a count.
    String attemptCounter = "register-email-code:" + Tokens.hash(registration.token());
    if (!this.limits.countUpTo(MAX_WRONG_CODES_PER_LINK, attemptCounter)) {
      this.limits.uncount(attemptCounter);
      invalidateLinkAndRegistration(registration);
      return CodeCheck.TOO_MANY_WRONG;
    }
    if (registration.code().isExpired(Instant.now())) {
      this.limits.uncount(attemptCounter);
      return CodeCheck.EXPIRED;
    }
    if (!registration.code().matches(typedCode)) return CodeCheck.WRONG;
    this.limits.uncount(attemptCounter);

    if (this.pending.confirmEmailIfCodeMatches(registration)) return CodeCheck.CONFIRMED;
    return resultAfterConcurrentCodeChange(id);
  }

  private CodeCheck resultAfterConcurrentCodeChange(String id) {
    return this.pending
        .find(id)
        .map(latest -> latest.emailConfirmed() ? CodeCheck.CONFIRMED : CodeCheck.WRONG)
        .orElse(CodeCheck.NO_REGISTRATION);
  }

  sealed interface Outcome {
    record Created(UserId user) implements Outcome {}

    /** The registration is over, or its address was never confirmed. */
    record NoRegistration() implements Outcome {}

    /** Someone else got the address, or the cid, after the address was confirmed. */
    record Taken() implements Outcome {}
  }

  /** Without a password they go on to add a passkey. */
  Outcome createAccount(
      String id, Person.Profile profile, int acceptanceYear, @Nullable NewPassword password) {
    var registration = findOrForget(id).filter(PendingRegistration::emailConfirmed);
    if (registration.isEmpty()) return new Outcome.NoRegistration();
    try {
      var user =
          this.transactions.execute(transaction ->
              createFromActivationLink(registration.get(), profile, acceptanceYear, password));
      if (user.isEmpty()) return new Outcome.NoRegistration();
      deleteAfterLinkConsumed(id);
      return new Outcome.Created(user.get());
    } catch (People.CidTaken | People.EmailTaken e) {
      LOGGER.info("Some property wasn't unique when a user tried to create an account");
      return new Outcome.Taken();
    }
  }

  private Optional<UserId> createFromActivationLink(
      PendingRegistration registration,
      Person.Profile profile,
      int acceptanceYear,
      @Nullable NewPassword password) {
    return this.activationLinks
        .consumeIfValid(registration.token())
        .map(cid -> {
          var user = UserId.generate();
          this.people.create(
              new NewPerson(user, cid, profile, acceptanceYear, registration.email()), password);
          this.activationLinks.withdrawMail(cid);
          this.allowList.remove(cid.value());
          return user;
        });
  }

  /** The person changed their mind. The link no longer works either. */
  void cancel(String id) {
    this.pending.find(id).ifPresent(this::invalidateLinkAndRegistration);
  }

  private void invalidateLinkAndRegistration(PendingRegistration registration) {
    this.activationLinks.cancel(registration.token());
    deleteAfterLinkConsumed(registration.id());
  }

  /** Forgets the address, but the link can be used to start again. */
  void discardPendingEmail(String id) {
    this.pending
        .find(id)
        .ifPresent(registration -> this.activationLinks.withdrawEmailCode(registration.token()));
    this.pending.delete(id);
  }

  private Optional<PendingRegistration> findOrForget(String id) {
    var registration = find(id);
    if (registration.isEmpty()) discardPendingEmail(id);
    return registration;
  }

  /**
   * The link is already used up, so nothing can be done with the registration even if it stays.
   * Redis removes it when it expires.
   */
  private void deleteAfterLinkConsumed(String id) {
    try {
      this.pending.delete(id);
    } catch (DataAccessException unavailable) {
      LOGGER.warn("Pending registration could not be removed before its expiry");
    }
  }
}
