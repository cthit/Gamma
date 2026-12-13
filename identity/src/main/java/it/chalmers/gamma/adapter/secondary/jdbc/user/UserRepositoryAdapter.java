package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.domain.AccountLock;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserRepositoryAdapter implements UserRepository {
  private final JdbcTemplate db;
  private final AccountQueries accounts;
  private final AccountLock locks;
  private final PasswordEncoder passwords;

  public UserRepositoryAdapter(
      JdbcTemplate db, AccountQueries accounts, AccountLock locks, PasswordEncoder passwords) {
    this.db = db;
    this.accounts = accounts;
    this.locks = locks;
    this.passwords = passwords;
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
      if (extra.avatarUri() != null) setAvatar(user.id(), extra.avatarUri());
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_cid_key")) throw new CidAlreadyInUseException();
      if (violates(e, "g_user_email_key")) throw new EmailAlreadyInUseException();
      throw e;
    }
  }

  @Override
  public void save(GammaUser user) {
    try {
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
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_email_key")) throw new EmailAlreadyInUseException();
      throw e;
    }
  }

  @Override
  public void setAvatar(UserId id, ImageUri avatar) {
    if (db.update(
            "UPDATE g_user_avatar_uri SET avatar_uri=?,updated_at=clock_timestamp() WHERE user_id=?",
            avatar.value(),
            id.value())
        == 0) {
      db.update(
          "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,version,created_at,updated_at) VALUES(?,?,0,now(),now())",
          id.value(),
          avatar.value());
    }
  }

  @Override
  public void removeAvatar(UserId id) {
    db.update("DELETE FROM g_user_avatar_uri WHERE user_id=?", id.value());
  }

  @Override
  public void delete(UserId id) {
    if (db.update("DELETE FROM g_user WHERE user_id=?", id.value()) == 0)
      throw new UserNotFoundException();
  }

  @Override
  public boolean hasMultipleAccounts() {
    return exists(db, "SELECT 1 FROM g_user OFFSET 1");
  }

  @Override
  public Optional<GammaUser> get(UserId id) {
    return accounts.findById(id.value()).map(AccountQueries.Account::authenticatedProfile);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<GammaUser> lockForChange(UserId id) {
    locks.lockForUpdate(id);
    return get(id);
  }

  @Override
  public Optional<UserId> findId(Cid cid) {
    return one(
        db,
        "SELECT user_id FROM g_user WHERE upper(cid)=upper(?)",
        (r, n) -> new UserId(uuid(r, "user_id")),
        cid.value());
  }

  @Override
  public Optional<UserId> findId(Email email) {
    return one(
        db,
        "SELECT user_id FROM g_user WHERE " + AccountQueries.BY_EMAIL,
        (r, n) -> new UserId(uuid(r, "user_id")),
        email.value());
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
        if (!exists(db, "SELECT 1 FROM g_user WHERE user_id=?", id.value()))
          throw new UserNotFoundException();
        throw new EmailChangedException();
      }
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_email_key")) throw new EmailAlreadyInUseException();
      throw e;
    }
  }

  @Override
  public void acceptUserAgreement(UserId id) {
    if (db.update(
            "UPDATE g_user SET user_agreement_accepted=clock_timestamp() WHERE user_id=?",
            id.value())
        == 0) throw new UserNotFoundException();
  }
}
