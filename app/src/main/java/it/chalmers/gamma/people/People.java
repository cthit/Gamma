package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.db.Db.violates;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The accounts. This only stores and finds them.
 *
 * <p>Who may see an account is decided in {@link Profiles}, and how its owner signs in is kept in
 * the signin package.
 */
@Repository
@Transactional
public class People {
  private final Db db;
  private final PasswordEncoder passwords;

  People(Db db, PasswordEncoder passwords) {
    this.db = db;
    this.passwords = passwords;
  }

  public Optional<Person> find(UserId id) {
    return this.db.find(Person.SELECT + "WHERE u.user_id=?", Person::read, id);
  }

  public Person get(UserId id) {
    return find(id).orElseThrow(Person::notFound);
  }

  public Optional<UserId> findId(Cid cid) {
    return this.db.find(
        "SELECT user_id FROM g_user WHERE upper(cid)=upper(?)", People::id, cid.value());
  }

  /** Addresses that differ only in case belong to the same account. */
  public Optional<UserId> findId(Email email) {
    return this.db.find(
        "SELECT user_id FROM g_user WHERE g_email_identity(email)=g_email_identity(?)",
        People::id,
        email.value());
  }

  public boolean isUsedByAnother(Email email, UserId than) {
    return findId(email).filter(owner -> !owner.equals(than)).isPresent();
  }

  private static UserId id(Row row) {
    return new UserId(row.uuid("user_id"));
  }

  public boolean hasSeveral() {
    return this.db.exists("SELECT 1 FROM g_user OFFSET 1");
  }

  /**
   * The account as it is once nobody else is changing it. Others who want to change it, or
   * something that belongs to it, then wait until this transaction ends.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Person> lock(UserId id) {
    this.db.list("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", row -> 1, id);
    return find(id);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public Person lockExisting(UserId id) {
    return lock(id).orElseThrow(Person::notFound);
  }

  /** Without a password they have to choose another way to sign in before they are done. */
  public void create(NewPerson person, @Nullable NewPassword password) {
    var profile = person.profile();
    try {
      this.db.update(
          """
          INSERT INTO g_user(user_id,cid,password,nick,first_name,last_name,email,language,
                             acceptance_year,version,locked,created_at,updated_at)
          VALUES(?,?,?,?,?,?,?,?,?,1,false,clock_timestamp(),clock_timestamp())
          """,
          person.id(),
          person.cid(),
          password == null ? null : this.passwords.encode(password.value()),
          profile.nick(),
          profile.firstName(),
          profile.lastName(),
          person.email(),
          profile.language(),
          person.acceptanceYear());
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_cid_key")) throw new CidTaken();
      throw emailTaken(e);
    }
  }

  /** Refused if the account changed after it was read as {@code before}. */
  public void change(Person before, Person.Profile profile, int acceptanceYear, Email email) {
    try {
      this.db.updateOne(
          """
          UPDATE g_user SET nick=?,first_name=?,last_name=?,language=?,acceptance_year=?,email=?,
                 version=coalesce(version,0)+1,updated_at=clock_timestamp()
          WHERE user_id=? AND coalesce(version,0)=?
          """,
          profile.nick(),
          profile.firstName(),
          profile.lastName(),
          profile.language(),
          acceptanceYear,
          email,
          before.id(),
          before.version());
    } catch (DataIntegrityViolationException e) {
      throw emailTaken(e);
    }
  }

  private static RuntimeException emailTaken(DataIntegrityViolationException error) {
    return violates(error, "g_user_email_key") ? new EmailTaken() : error;
  }

  public void setAvatar(UserId id, ImageUri avatar) {
    int changed =
        this.db.update(
            "UPDATE g_user_avatar_uri SET avatar_uri=?,updated_at=clock_timestamp() WHERE user_id=?",
            avatar.value(),
            id);
    if (changed > 0) return;
    this.db.update(
        """
        INSERT INTO g_user_avatar_uri(user_id,avatar_uri,version,created_at,updated_at)
        VALUES(?,?,0,now(),now())
        """,
        id,
        avatar.value());
  }

  public void removeAvatar(UserId id) {
    this.db.update("DELETE FROM g_user_avatar_uri WHERE user_id=?", id);
  }

  public Optional<ImageUri> avatar(UserId id) {
    return this.db.find(
        "SELECT avatar_uri FROM g_user_avatar_uri WHERE user_id=?",
        row -> new ImageUri(row.text("avatar_uri")),
        id);
  }

  public void delete(UserId id) {
    if (this.db.update("DELETE FROM g_user WHERE user_id=?", id) == 0) throw Person.notFound();
  }

  public static final class CidTaken extends RuntimeException {}

  public static final class EmailTaken extends RuntimeException {}
}
