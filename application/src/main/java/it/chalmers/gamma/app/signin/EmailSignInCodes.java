package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Codes mailed to the account's email, asked for after the password by accounts that have no
 * authenticator app. Also limits the wrong codes entered per day, like {@link TotpCodeLimit}.
 */
@Service
public class EmailSignInCodes extends WrongCodeLimit {

  private static final Logger LOGGER = LoggerFactory.getLogger(EmailSignInCodes.class);

  // A guess matches the one code mailed with odds of 1 in a million.
  public static final int MAX_WRONG_CODES_PER_DAY = 10;

  /** Codes mailed per account and day, so that a password guesser can't flood the inbox. */
  public static final int MAX_CODES_PER_DAY = 10;

  public static final Duration VALIDITY = Duration.ofMinutes(10);

  /** How long to wait before a new code can be asked for, unless the last one has expired. */
  public static final Duration RESEND_AFTER = Duration.ofSeconds(30);

  private final ThrottlingService throttling;
  private final UserRepository userRepository;
  private final MailService mailService;

  public EmailSignInCodes(
      ThrottlingService throttling, UserRepository userRepository, MailService mailService) {
    super(throttling, "sign-in-email-code", MAX_WRONG_CODES_PER_DAY);
    this.throttling = throttling;
    this.userRepository = userRepository;
    this.mailService = mailService;
  }

  /**
   * Mails a new code to the account, or returns empty if too many codes have been mailed today or
   * the account has no email to mail it to.
   */
  public Optional<SentCode> send(UserId userId) {
    Optional<GammaUser> user = this.userRepository.get(userId);
    Optional<String> email = user.map(GammaUser::extended).map(e -> e.email().value());
    if (email.isEmpty()) {
      return Optional.empty();
    }

    if (!this.throttling.canProceed(mailKey(userId), MAX_CODES_PER_DAY)) {
      LOGGER.info("Throttled the sign-in codes mailed to user {}", userId.value());
      return Optional.empty();
    }

    SentCode sent = SentCode.generate();
    this.mailService.sendSecurityNotification(
        email.get(),
        "Your sign-in code for the IT division of Chalmers",
        """
        Use this code to finish signing in to the account %s:

        %s

        The code is valid for %d minutes. Never share it with anyone.

        You get this code because the account was signed in to with its password, and it has no authenticator app. If that wasn't you, someone knows your password. Change it, or reset it with "Forgot password" on the sign-in page.

        If you need help getting into your account, contact ita@chalmers.it.
        """
            .formatted(user.get().cid().value(), sent.code(), VALIDITY.toMinutes()));
    return Optional.of(sent);
  }

  /** The account's email with most of it hidden, to show which inbox the code was sent to. */
  public Optional<String> maskedEmail(UserId userId) {
    return this.userRepository
        .get(userId)
        .map(GammaUser::extended)
        .map(UserExtended::email)
        .map(email -> mask(email.value()));
  }

  /**
   * Shows the first and the last character before the @ and the whole domain, with a fixed number
   * of stars in between so that the length isn't given away. Two characters or fewer show only the
   * first one.
   */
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

  /** Also lets the owner be mailed new codes again. */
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

  public record SentCode(String code, Instant sentAt) implements Serializable {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** A new six digit code, sent now. */
    public static SentCode generate() {
      return new SentCode("%06d".formatted(RANDOM.nextInt(1_000_000)), Instant.now());
    }

    public boolean isExpired(Instant now) {
      return !now.isBefore(this.sentAt.plus(VALIDITY));
    }

    public boolean canResend(Instant now) {
      return isExpired(now) || !now.isBefore(this.sentAt.plus(RESEND_AFTER));
    }

    /** Spaces are ignored, since some people type codes in groups of three. */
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
