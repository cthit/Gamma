package it.chalmers.gamma.registration;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.UPPERCASE;

import it.chalmers.gamma.mail.Challenge;
import it.chalmers.gamma.mail.Challenge.Flow;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The links that let someone on the allow list register, and the mail about it.
 *
 * <p>A cid has at most one, and only the hash of its token is stored. The database and the web call
 * that token an activation code. While its owner registers, a code of six digits is mailed to the
 * address they want to use. When the link goes, mail about either that is not delivered yet goes
 * with it.
 */
@Service
class ActivationLinks {
  private static final Duration VALIDITY = Duration.ofMinutes(15);

  private static final String VALID =
      "token=? AND created_at>statement_timestamp()-? * INTERVAL '1 second'";

  record Issued(String cid, Instant at) {}

  private final Db db;
  private final Mail mail;
  private final String baseUrl;

  ActivationLinks(Db db, Mail mail, @Value("${application.base-url}") String baseUrl) {
    this.db = db;
    this.mail = mail;
    this.baseUrl = baseUrl;
  }

  /** Also those that expired and are not removed yet. */
  List<Issued> list() {
    return this.db.list(
        "SELECT cid,created_at FROM g_user_activation",
        row -> new Issued(row.text("cid"), row.time("created_at")));
  }

  @Transactional
  public void delete(Cid cid) {
    this.db.update("DELETE FROM g_user_activation WHERE cid=?", cid);
    withdrawMail(cid);
  }

  /** Replaces an earlier link. Does nothing if the cid has left the allow list. */
  @Transactional
  public void mailLink(Cid cid) {
    String token = Tokens.generate(72, UPPERCASE, NUMBERS, LOWERCASE);
    int issued =
        this.db.update(
            """
            INSERT INTO g_user_activation(cid,token,created_at)
            SELECT cid,?,clock_timestamp() FROM g_allow_list WHERE cid=? FOR KEY SHARE
            ON CONFLICT(cid) DO UPDATE SET token=excluded.token,created_at=excluded.created_at
            """,
            Tokens.hash(token),
            cid);
    if (issued == 0) return;
    this.mail.withdraw(new Challenge(Flow.REGISTRATION, cid.value()));
    this.mail.sendChallenge(
        new Challenge(Flow.ACTIVATION, cid.value()),
        new Email(cid.value() + "@chalmers.se"),
        "Gamma activation url",
        """
        Follow the link to finish up creating your account.
        The link is valid for %d minutes.
        %s
        """
            .formatted(VALIDITY.toMinutes(), this.baseUrl + "/register?token=" + token),
        VALIDITY);
  }

  /** Until when the link works, or empty if it no longer does. */
  Optional<Instant> validUntil(String token) {
    return this.db.find(
        "SELECT created_at FROM g_user_activation WHERE " + VALID,
        row -> row.time("created_at").plus(VALIDITY),
        Tokens.hash(token),
        VALIDITY.toSeconds());
  }

  /** False, and nothing is mailed, if the link no longer works. */
  @Transactional
  public boolean mailEmailCode(PendingRegistration registration) {
    var cid = lockValidLinkForReading(registration.token());
    if (cid.isEmpty()) return false;
    var now = Instant.now();
    var untilLinkExpires = Duration.between(now, registration.expiresAt());
    var untilCodeExpires = registration.code().usableFor(now);
    var usableFor =
        untilCodeExpires.compareTo(untilLinkExpires) < 0 ? untilCodeExpires : untilLinkExpires;
    long minutes = Math.max(1, usableFor.plusSeconds(59).toMinutes());
    this.mail.sendChallenge(
        new Challenge(Flow.REGISTRATION, cid.get().value()),
        registration.email(),
        "Confirm your email for the IT division of Chalmers",
        """
        Use this code to confirm your email and finish creating your account:

        %s

        The code is valid for %s. Never share it with anyone.

        If you didn't create an account, someone typed your email by mistake and you can ignore this email.
        """
            .formatted(
                registration.code().code(), minutes == 1 ? "1 minute" : minutes + " minutes"),
        usableFor);
    return true;
  }

  @Transactional
  public void withdrawEmailCode(String token) {
    lockValidLinkForReading(token)
        .ifPresent(cid -> this.mail.withdraw(new Challenge(Flow.REGISTRATION, cid.value())));
  }

  /** Whoever deletes the activation code now has to wait, and then withdraws our mail too. */
  private Optional<Cid> lockValidLinkForReading(String token) {
    return this.db.find(
        "SELECT cid FROM g_user_activation WHERE " + VALID + " FOR SHARE",
        ActivationLinks::cid,
        Tokens.hash(token),
        VALIDITY.toSeconds());
  }

  private static Cid cid(Row row) {
    return new Cid(row.text("cid"));
  }

  /** Uses the link up without creating an account. */
  @Transactional
  public void cancel(String token) {
    consumeIfValid(token).ifPresent(this::withdrawMail);
  }

  /**
   * Uses the link up, and tells whose it was if it still worked. The row on the allow list is
   * locked first, as when a new link is made, so that the two can't happen at once.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Cid> consumeIfValid(String token) {
    var tokenHash = Tokens.hash(token);
    return lockAllowListEntry(tokenHash)
        .filter(owner ->
            this.db.update(
                    """
                    DELETE FROM g_user_activation WHERE cid=? AND token=?
                      AND created_at>clock_timestamp()-? * INTERVAL '1 second'
                    """,
                    owner,
                    tokenHash,
                    VALIDITY.toSeconds())
                == 1);
  }

  private Optional<Cid> lockAllowListEntry(String tokenHash) {
    return this.db.find(
        """
        SELECT l.cid FROM g_allow_list l JOIN g_user_activation a ON a.cid=l.cid
        WHERE a.token=? FOR UPDATE OF l
        """,
        ActivationLinks::cid,
        tokenHash);
  }

  void withdrawMail(Cid cid) {
    this.mail.withdraw(new Challenge(Flow.ACTIVATION, cid.value()));
    this.mail.withdraw(new Challenge(Flow.REGISTRATION, cid.value()));
  }

  /** The number of codes that were removed. */
  int removeExpired() {
    return this.db.update(
        "DELETE FROM g_user_activation WHERE created_at<=statement_timestamp()-? * INTERVAL '1 second'",
        VALIDITY.toSeconds());
  }
}
