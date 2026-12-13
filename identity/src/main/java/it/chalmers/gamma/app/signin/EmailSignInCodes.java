package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.CurrentActor;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.Accounts;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class EmailSignInCodes extends WrongCodeLimit {

  private static final Logger LOGGER = LoggerFactory.getLogger(EmailSignInCodes.class);

  public static final int MAX_WRONG_CODES_PER_DAY = 10;

  public static final int MAX_CODES_PER_DAY = 10;

  public static final Duration VALIDITY = Duration.ofMinutes(10);

  public static final Duration RESEND_AFTER = Duration.ofSeconds(30);

  private final ThrottlingService throttling;
  private final CurrentActor actors;
  private final MailService mailService;
  private final IssuedCodes issuedCodes;
  private final Accounts accounts;

  public EmailSignInCodes(
      ThrottlingService throttling,
      CurrentActor actors,
      MailService mailService,
      IssuedCodes issuedCodes,
      Accounts accounts) {
    super(throttling, "sign-in-email-code", MAX_WRONG_CODES_PER_DAY);
    this.throttling = throttling;
    this.actors = actors;
    this.mailService = mailService;
    this.issuedCodes = issuedCodes;
    this.accounts = accounts;
  }

  public Optional<MailedCode> send(UserId userId, String sessionId) {
    var user = account(userId);
    if (user.isEmpty()) return Optional.empty();

    if (!this.throttling.canProceed(mailKey(userId), MAX_CODES_PER_DAY)) {
      LOGGER.info("Throttled the sign-in codes mailed to user {}", userId.value());
      return Optional.empty();
    }

    String email = user.get().extended().email().value();
    SentCode candidate = SentCode.generate();
    SentCode sent =
        this.issuedCodes.issue(
            "sign-in:" + userId.value() + ":" + sessionId + ":" + email, candidate);
    if (!sent.equals(candidate)) this.throttling.uncount(mailKey(userId));
    this.mailService.sendChallenge(
        new Challenge(Flow.SIGN_IN, sessionId, sent.sentAt().toEpochMilli() + "|" + email),
        email,
        "Your sign-in code for the IT division of Chalmers",
        """
        Use this code to finish signing in to the account %s:

        %s

        The code is valid for %d minutes. Never share it with anyone.

        You get this code because the account was signed in to with its password, and it has no authenticator app. If that wasn't you, someone knows your password. Change it, or reset it with "Forgot password" on the sign-in page.

        If you need help getting into your account, contact ita@chalmers.it.
        """
            .formatted(user.get().cid().value(), sent.code(), VALIDITY.toMinutes()),
        sent.usableFor(Instant.now()));
    return Optional.of(new MailedCode(sent, email));
  }

  public boolean isUsable(UserId userId, MailedCode mailed, Instant now) {
    return mailed != null
        && !mailed.code().isExpired(now)
        && account(userId)
            .filter(user -> mailed.wasMailedTo(user.extended().email().value()))
            .isPresent();
  }

  public Optional<String> maskedEmail(UserId userId) {
    return account(userId).map(user -> mask(user.extended().email().value()));
  }

  private Optional<GammaUser> account(UserId expected) {
    UserId current =
        switch (actors.current()) {
          case Actor.SigningIn actor -> actor.userId();
          case Actor.SignedIn actor -> actor.userId();
          case null, default -> null;
        };
    return Optional.ofNullable(current)
        .filter(expected::equals)
        .flatMap(accounts::get)
        .filter(user -> !user.extended().locked());
  }

  public static String mask(String email) {
    int at = email.lastIndexOf('@');
    if (at <= 0) {
      return "***";
    }
    String local = email.substring(0, at);
    String domain = email.substring(at);
    String last = local.length() > 2 ? local.substring(local.length() - 1) : "";
    return local.charAt(0) + "***" + last + domain;
  }

  @Override
  public void reset(UserId userId) {
    super.reset(userId);
    try {
      this.throttling.reset(mailKey(userId));
    } catch (RuntimeException e) {
      LOGGER.error("Could not reset the sign-in code mail limit of user {}", userId.value());
    }
  }

  private static String mailKey(UserId userId) {
    return "sign-in-email-mail:" + userId.value();
  }

  public record MailedCode(SentCode code, String email) implements Serializable {

    boolean wasMailedTo(String address) {
      return this.email == null || this.email.equals(address);
    }

    @Override
    public String toString() {
      return "MailedCode[" + this.code + "]";
    }
  }

  public record SentCode(String code, Instant sentAt) implements Serializable {

    private static final SecureRandom RANDOM = new SecureRandom();

    public static SentCode generate() {
      return new SentCode(
          "%06d".formatted(RANDOM.nextInt(1_000_000)),
          Instant.now().truncatedTo(ChronoUnit.MILLIS));
    }

    public Duration usableFor(Instant now) {
      return Duration.between(now, this.sentAt.plus(VALIDITY));
    }

    public boolean isExpired(Instant now) {
      return !now.isBefore(this.sentAt.plus(VALIDITY));
    }

    public boolean canResend(Instant now) {
      return isExpired(now) || !now.isBefore(this.sentAt.plus(RESEND_AFTER));
    }

    public boolean matches(String input) {
      String typed = input == null ? "" : input.replace(" ", "");
      return MessageDigest.isEqual(
          this.code.getBytes(StandardCharsets.US_ASCII), typed.getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public String toString() {
      return "SentCode[sentAt=" + this.sentAt + "]";
    }
  }
}
