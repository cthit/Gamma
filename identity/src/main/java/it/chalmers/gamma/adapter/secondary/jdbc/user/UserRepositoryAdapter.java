package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.SessionRevocations;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserRepositoryAdapter implements UserRepository {
  private final JdbcTemplate db;
  private final AccountQueries accounts;
  private final PasswordEncoder passwords;
  private final AuthorizationRevocations authorizations;
  private final SessionRevocations sessions;
  private final MailService mail;

  public UserRepositoryAdapter(
      JdbcTemplate db,
      AccountQueries accounts,
      PasswordEncoder passwords,
      AuthorizationRevocations authorizations,
      SessionRevocations sessions,
      MailService mail) {
    this.mail = mail;
    this.db = db;
    this.accounts = accounts;
    this.passwords = passwords;
    this.authorizations = authorizations;
    this.sessions = sessions;
  }

  @Override
  @Transactional(rollbackFor = {CidAlreadyInUseException.class, EmailAlreadyInUseException.class})
  public void create(GammaUser user, UnencryptedPassword password)
      throws CidAlreadyInUseException, EmailAlreadyInUseException {
    var extra = user.extended();
    try {
      db.update(
          """
          INSERT INTO g_user(user_id,cid,password,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
          VALUES(?,?,?,?,?,?,?,?,?,?,?,clock_timestamp(),clock_timestamp())
          """,
          user.id().value(),
          user.cid().value(),
          password == null ? null : passwords.encode(password.value()),
          user.nick().value(),
          user.firstName().value(),
          user.lastName().value(),
          extra.email().value(),
          user.language() == null ? null : user.language().name(),
          user.acceptanceYear().value(),
          extra.version() + 1,
          extra.locked());
      if (extra.avatarUri() != null) saveAvatar(user);
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_cid_key")) throw new CidAlreadyInUseException();
      if (violates(e, "g_user_email_key")) throw new EmailAlreadyInUseException();
      throw e;
    }
  }

  @Override
  public void save(GammaUser user) {
    var email = user.extended().email().value();
    boolean emailRewritten =
        db
            .queryForList(
                "SELECT email FROM g_user WHERE user_id=?", String.class, user.id().value())
            .stream()
            .anyMatch(stored -> !email.equals(stored));
    requireUpdated(
        db.update(
            """
            UPDATE g_user SET cid=?,nick=?,first_name=?,last_name=?,email=?,language=?,acceptance_year=?,version=coalesce(version, 0)+1,updated_at=clock_timestamp()
            WHERE user_id=? AND coalesce(version, 0)=?
            """,
            user.cid().value(),
            user.nick().value(),
            user.firstName().value(),
            user.lastName().value(),
            user.extended().email().value(),
            user.language() == null ? null : user.language().name(),
            user.acceptanceYear().value(),
            user.id().value(),
            user.extended().version()));
    saveAvatar(user);
    if (emailRewritten) {
      withdrawMailedLinks(user.id());
    }
  }

  private void withdrawMailedLinks(UserId id) {
    mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, id.value().toString()));
    mail.cancelChallenge(new Challenge(Flow.EMAIL_CHANGE, id.value().toString()));
  }

  private void saveAvatar(GammaUser user) {
    var id = user.id().value();
    var avatar = user.extended().avatarUri();
    if (avatar == null) {
      db.update("DELETE FROM g_user_avatar_uri WHERE user_id=?", id);
      return;
    }
    if (db.update(
            "UPDATE g_user_avatar_uri SET avatar_uri=?,updated_at=clock_timestamp() WHERE user_id=?",
            avatar.value(),
            id)
        == 0) {
      db.update(
          "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,version,created_at,updated_at) VALUES(?,?,0,now(),now())",
          id,
          avatar.value());
    }
  }

  @Override
  public void delete(UserId id) {
    lockForUpdate(id);
    var clients =
        db.queryForList(
            "SELECT client_uid FROM g_client WHERE created_by=?", UUID.class, id.value());
    db.update("DELETE FROM g_user WHERE user_id=?", id.value());
    authorizations.revokeForUser(id.value().toString(), null);
    clients.forEach(uid -> authorizations.revokeForClient(uid.toString()));
    sessions.revokeAll(id);
    withdrawMailedLinks(id);
  }

  @Override
  public boolean isActive(UserId id) {
    return exists(db, "SELECT 1 FROM g_user WHERE user_id=? AND NOT locked", id.value());
  }

  @Override
  public void lockForUpdate(UserId id) {
    lock(id);
  }

  private boolean lock(UserId id) {
    return one(
            db,
            "SELECT user_id FROM g_user WHERE user_id=? FOR UPDATE",
            (r, n) -> uuid(r, "user_id"),
            id.value())
        .isPresent();
  }

  @Override
  public void lockSignInMethods(UserId id) {
    if (!lock(id)) throw new UserNotFoundException();
  }

  @Override
  public List<GammaUser> getAll() {
    return accounts.allVisible();
  }

  @Override
  public Optional<GammaUser> get(UserId id) {
    return accounts.findById(id.value()).flatMap(accounts::visible);
  }

  @Override
  public Optional<GammaUser> get(Cid cid) {
    return accounts.findByCid(cid.value()).flatMap(accounts::visible);
  }

  @Override
  public Optional<GammaUser> get(Email email) {
    return accounts.findByEmailIgnoreCase(email.value()).flatMap(accounts::visible);
  }

  @Override
  public Optional<UserId> findId(Cid cid) {
    return accounts.findByCidIgnoreCase(cid.value()).map(a -> new UserId(a.id()));
  }

  @Override
  public Optional<UserId> findId(Email email) {
    return accounts.findByEmailIgnoreCase(email.value()).map(a -> new UserId(a.id()));
  }

  private Optional<String> password(UserId id) {
    return one(
            db,
            "SELECT password FROM g_user WHERE user_id=?",
            (r, n) -> Optional.ofNullable(r.getString(1)),
            id.value())
        .orElseThrow(UserNotFoundException::new);
  }

  @Override
  public boolean checkPassword(UserId id, String candidate) {
    return password(id).filter(hash -> passwords.matches(candidate, hash)).isPresent();
  }

  @Override
  public boolean hasPassword(UserId id) {
    return password(id).isPresent();
  }

  private void change(UserId id, String assignment, Object value) {
    if (db.update(
            "UPDATE g_user SET "
                + assignment
                + ",version=coalesce(version, 0)+1,updated_at=clock_timestamp() WHERE user_id=?",
            value,
            id.value())
        == 0) throw new UserNotFoundException();
  }

  @Override
  public void setPassword(UserId id, UnencryptedPassword password) {
    change(id, "password=?", passwords.encode(password.value()));
  }

  @Override
  public void removePassword(UserId id) {
    change(id, "password=?", null);
  }

  private AccountQueries.Account account(UserId id) {
    return accounts.findById(id.value()).orElseThrow(UserNotFoundException::new);
  }

  @Override
  public boolean isLocked(UserId id) {
    return account(id).locked();
  }

  @Override
  public Optional<Instant> sessionsRevokedAt(UserId id) {
    return Optional.ofNullable(account(id).revokedAt());
  }

  @Override
  public void revokeSessions(UserId id) {
    change(
        id,
        "sessions_revoked_at=greatest(sessions_revoked_at,?)",
        timestamp(Instant.now().truncatedTo(ChronoUnit.MICROS)));
    mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, id.value().toString()));
  }

  @Override
  public boolean isEmailRecoveryEnabled(UserId id) {
    var user = account(id);
    return user.recovery() && !user.verification();
  }

  @Override
  public void setEmailRecoveryEnabled(UserId id, boolean enabled) {
    change(id, "email_recovery=?", enabled);
  }

  @Override
  public boolean emailRecoveryRequiresVerification(UserId id) {
    return account(id).verification();
  }

  @Override
  public void requireEmailRecoveryVerification(UserId id) {
    change(id, "email_recovery_requires_verification=?", true);
  }

  @Override
  public void confirmRecoveryEmail(UserId id) {
    change(id, "email_recovery_requires_verification=?", false);
  }

  @Override
  public void setEmail(UserId id, Email current, Email next)
      throws EmailAlreadyInUseException, EmailChangedException {
    try {
      if (db.update(
              "UPDATE g_user SET email=?,version=coalesce(version, 0)+1,updated_at=clock_timestamp() WHERE user_id=? AND email=?",
              next.value(),
              id.value(),
              current.value())
          == 0) {
        account(id);
        throw new EmailChangedException();
      }
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_email_key")) throw new EmailAlreadyInUseException();
      throw e;
    }
  }

  @Override
  public void setLocked(UserId id, boolean locked) {
    if (locked) {
      change(
          id,
          "locked=true,sessions_revoked_at=greatest(sessions_revoked_at,?)",
          timestamp(Instant.now().truncatedTo(ChronoUnit.MICROS)));
      mail.cancelChallenge(new Challenge(Flow.PASSWORD_RESET, id.value().toString()));
    } else change(id, "locked=?", false);
  }

  @Override
  public void acceptUserAgreement(UserId id) {
    if (db.update(
            "UPDATE g_user SET user_agreement_accepted=clock_timestamp() WHERE user_id=?",
            id.value())
        == 0) throw new UserNotFoundException();
  }
}
