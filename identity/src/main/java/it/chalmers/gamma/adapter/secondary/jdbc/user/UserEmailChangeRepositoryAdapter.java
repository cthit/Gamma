package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeToken;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserEmailChangeRepositoryAdapter implements EmailChangeRepository {
  private final JdbcTemplate db;
  private final MailService mail;

  public UserEmailChangeRepositoryAdapter(JdbcTemplate db, MailService mail) {
    this.db = db;
    this.mail = mail;
  }

  private static final String VALID =
      " FROM g_email_change WHERE token_hash=? AND user_id=? AND created_at>? ";

  @Override
  public EmailChangeToken create(UserId id, Email email) {
    var token = EmailChangeToken.generate();
    db.update(
        """
        INSERT INTO g_email_change(user_id,new_email,token_hash,created_at) VALUES(?,?,?,clock_timestamp())
        ON CONFLICT(user_id) DO UPDATE SET new_email=excluded.new_email,token_hash=excluded.token_hash,created_at=excluded.created_at
        """,
        id.value(),
        email.value(),
        token.hashed());
    return token;
  }

  @Override
  public Optional<EmailChange> get(EmailChangeToken token, UserId id) {
    return lookup("SELECT new_email" + VALID, token, id);
  }

  @Override
  public Optional<EmailChange> use(EmailChangeToken token, UserId id) {
    return lookup("DELETE" + VALID + "RETURNING new_email", token, id);
  }

  private Optional<EmailChange> lookup(String query, EmailChangeToken token, UserId id) {
    return one(
        db,
        query,
        (r, n) -> new EmailChange(id, new Email(r.getString(1))),
        token.hashed(),
        id.value(),
        timestamp(Instant.now().minus(VALIDITY)));
  }

  @Override
  public void delete(UserId id) {
    db.update("DELETE FROM g_email_change WHERE user_id=?", id.value());
    mail.cancelChallenge(new Challenge(Flow.EMAIL_CHANGE, id.value().toString()));
  }

  @Override
  public int removeExpired() {
    return db.update(
        "DELETE FROM g_email_change WHERE created_at<=?", timestamp(Instant.now().minus(VALIDITY)));
  }
}
