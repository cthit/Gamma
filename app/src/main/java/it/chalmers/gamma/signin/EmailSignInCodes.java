package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Tokens;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/** The code that is mailed to someone who signs in with a password and has no app for codes. */
@Service
class EmailSignInCodes {

  enum Answer {
    RIGHT,
    WRONG,
    TOO_MANY,
    /** Too late, or no code was mailed. */
    EXPIRED
  }

  private static final Logger LOGGER = LoggerFactory.getLogger(EmailSignInCodes.class);

  private static final Duration ONE_CODE_FOR = SentCode.RESEND_AFTER.minusSeconds(5);
  private static final RedisScript<String> KEEP_FIRST =
      RedisScript.of(
          """
          local first = redis.call('GET', KEYS[1])
          if first then return first end
          redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
          return ARGV[1]
          """,
          String.class);

  private final SignInLimits limits;
  private final Mail mail;
  private final People people;
  private final StringRedisTemplate redis;

  EmailSignInCodes(SignInLimits limits, Mail mail, People people, StringRedisTemplate redis) {
    this.limits = limits;
    this.mail = mail;
    this.people = people;
    this.redis = redis;
  }

  /** The code this session waits for, if it can still be used. */
  Optional<SentCode> pending(UserId user, @Nullable HttpSession session) {
    return PendingEmailCode.in(session, user)
        .filter(pending -> !pending.sent().isExpired(Instant.now()))
        .filter(
            pending -> active(user).filter(p -> pending.wasMailedTo(p.email().value())).isPresent())
        .map(PendingEmailCode::sent);
  }

  Answer check(UserId user, @Nullable HttpSession session, String typed) {
    var code = pending(user, session);
    if (code.isEmpty()) return Answer.EXPIRED;
    return switch (this.limits.checkMailedCode(user, () -> code.get().matches(typed))) {
      case RIGHT -> Answer.RIGHT;
      case WRONG -> Answer.WRONG;
      case TOO_MANY -> Answer.TOO_MANY;
    };
  }

  /** False if they have been mailed too many today. */
  boolean send(UserId user, HttpSession session) {
    var person = active(user).orElse(null);
    if (person == null) return false;
    if (!this.limits.countMail(user)) {
      LOGGER.info("Throttled the sign-in codes mailed to user {}", user.value());
      return false;
    }
    String email = person.email().value();
    var newCode = SentCode.generate();
    var code = firstOf(newCode, "sign-in:" + user.value() + ":" + session.getId() + ":" + email);
    if (!code.equals(newCode)) this.limits.uncountMail(user);
    // The mail is only queued once for each challenge.
    this.mail.sendChallenge(
        new Challenge(Flow.SIGN_IN, session.getId(), code.sentAt().toEpochMilli() + "|" + email),
        person.email(),
        "Your sign-in code for the IT division of Chalmers",
        """
        Use this code to finish signing in to the account %s:

        %s

        The code is valid for %d minutes. Never share it with anyone.

        You get this code because the account was signed in to with its password, and it has no authenticator app. If that wasn't you, someone knows your password. Change it, or reset it with "Forgot password" on the sign-in page.

        If you need help getting into your account, contact ita@chalmers.it.
        """
            .formatted(person.cid().value(), code.code(), SentCode.VALIDITY.toMinutes()),
        code.usableFor(Instant.now()));
    new PendingEmailCode(user, code, email).saveIn(session);
    return true;
  }

  /** A page that is loaded twice at once must not mail two codes, of which only one works. */
  private SentCode firstOf(SentCode candidate, String scope) {
    String first =
        this.redis.execute(
            KEEP_FIRST,
            List.of("issued-code:" + Tokens.hash(scope)),
            candidate.code() + ":" + candidate.sentAt().toEpochMilli(),
            Long.toString(ONE_CODE_FOR.toMillis()));
    int separator = first.indexOf(':');
    return new SentCode(
        first.substring(0, separator),
        Instant.ofEpochMilli(Long.parseLong(first.substring(separator + 1))));
  }

  /** The address they should look in, for example {@code c***t@example.org}. */
  Optional<String> maskedEmail(UserId user) {
    return active(user).map(person -> mask(person.email().value()));
  }

  private static String mask(String email) {
    int at = email.lastIndexOf('@');
    if (at <= 0) return "***";
    String last = at > 2 ? email.substring(at - 1, at) : "";
    return email.charAt(0) + "***" + last + email.substring(at);
  }

  private Optional<Person> active(UserId user) {
    return this.people.find(user).filter(person -> !person.locked());
  }
}
