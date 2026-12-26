package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.people.SessionState;
import it.chalmers.gamma.platform.db.Db;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Repository;

/**
 * How an account signs in: its password, whether it can be recovered by email, and which of its
 * sessions still count.
 *
 * <p>Email recovery works only when it is on and the address is verified. An administrator who
 * changes the address makes it unverified.
 */
@Repository
public class Credentials {
  /** What a password is checked against when someone signs in. */
  public record Login(UserId user, @Nullable String password, boolean locked, long generation) {
    @Override
    public String toString() {
      return "Login[" + this.user + "]";
    }
  }

  private final Db db;
  private final People people;
  private final PasswordEncoder passwords;

  Credentials(Db db, People people, PasswordEncoder passwords) {
    this.db = db;
    this.people = people;
    this.passwords = passwords;
  }

  /** The cid is tried first. Neither depends on case. */
  public Optional<Login> login(String cidOrEmail) {
    return login("upper(cid)=upper(?)", cidOrEmail)
        .or(() -> login("g_email_identity(email)=g_email_identity(?)", cidOrEmail));
  }

  private Optional<Login> login(String condition, String cidOrEmail) {
    return this.db.find(
        "SELECT user_id,password,locked,session_generation FROM g_user WHERE " + condition,
        row ->
            new Login(
                new UserId(row.uuid("user_id")),
                row.text("password"),
                row.is("locked"),
                row.big("session_generation")),
        cidOrEmail);
  }

  /** Empty if there is no such account. The name is that of a session: the id of its account. */
  Optional<SignInMethods> methods(String name) {
    try {
      return methods(UserId.valueOf(name));
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }

  public Optional<SignInMethods> methods(UserId id) {
    return this.db.find(
        """
        SELECT EXISTS (SELECT 1 FROM g_admin_user a WHERE a.user_id = u.user_id) AS admin,
               u.password IS NOT NULL AS has_password,
               EXISTS (SELECT 1 FROM g_passkey_holder p
                       WHERE p.name = cast(u.user_id AS varchar)) AS has_passkey,
               EXISTS (SELECT 1 FROM g_user_totp t WHERE t.user_id = u.user_id) AS has_totp,
               u.email_recovery AND NOT u.email_recovery_requires_verification AS email_recovery,
               u.locked, u.session_generation, u.sessions_revoked_at
        FROM g_user u WHERE u.user_id = ?
        """,
        row ->
            new SignInMethods(
                id,
                row.is("admin"),
                row.is("has_password"),
                row.is("has_passkey"),
                row.is("has_totp"),
                row.is("email_recovery"),
                row.is("locked"),
                new SessionState(row.big("session_generation"), row.time("sessions_revoked_at"))),
        id);
  }

  /** Before changing how someone signs in, so that two such changes can't mix. */
  public void lock(UserId id) {
    this.people.lockExisting(id);
  }

  public boolean hasPassword(UserId id) {
    return password(id).isPresent();
  }

  public boolean isPassword(UserId id, @Nullable String candidate) {
    if (candidate == null || candidate.isEmpty()) return false;
    return password(id).filter(hash -> this.passwords.matches(candidate, hash)).isPresent();
  }

  private Optional<String> password(UserId id) {
    return this.db
        .list(
            "SELECT password FROM g_user WHERE user_id=?",
            row -> Optional.ofNullable(row.text("password")),
            id)
        .stream()
        .findFirst()
        .orElseThrow(Person::notFound);
  }

  public void setPassword(UserId id, NewPassword password) {
    change(id, "password=?", this.passwords.encode(password.value()));
  }

  public void removePassword(UserId id) {
    change(id, "password=?", null);
  }

  public boolean isEmailRecoveryEnabled(UserId id) {
    return is(id, "email_recovery AND NOT email_recovery_requires_verification");
  }

  public void setEmailRecoveryEnabled(UserId id, boolean enabled) {
    change(id, "email_recovery=?", enabled);
  }

  public boolean emailRecoveryRequiresVerification(UserId id) {
    return is(id, "email_recovery_requires_verification");
  }

  public void requireEmailRecoveryVerification(UserId id) {
    change(id, "email_recovery_requires_verification=?", true);
  }

  public void confirmRecoveryEmail(UserId id) {
    change(id, "email_recovery_requires_verification=?", false);
  }

  /** Ends every session. A session that starts with the answer is not one of them. */
  public SessionStart revokeSessions(UserId id) {
    return revokeSessions(id, false);
  }

  /** Locking also ends every session. */
  public void setLocked(UserId id, boolean locked) {
    if (locked) revokeSessions(id, true);
    else change(id, "locked=?", false);
  }

  /** The database moves {@code session_generation} on when {@code sessions_revoked_at} changes. */
  private SessionStart revokeSessions(UserId id, boolean lock) {
    return this.db
        .find(
            """
            UPDATE g_user SET locked=locked OR ?,sessions_revoked_at=clock_timestamp(),
                   version=coalesce(version,0)+1,updated_at=clock_timestamp()
            WHERE user_id=? RETURNING session_generation,clock_timestamp() AS started_at
            """,
            row -> new SessionStart(id, row.time("started_at"), row.big("session_generation")),
            lock,
            id)
        .orElseThrow(Person::notFound);
  }

  private boolean is(UserId id, String condition) {
    return this.db
        .find(
            "SELECT " + condition + " AS answer FROM g_user WHERE user_id=?",
            row -> row.is("answer"),
            id)
        .orElseThrow(Person::notFound);
  }

  private void change(UserId id, String assignment, @Nullable Object value) {
    int changed =
        this.db.update(
            "UPDATE g_user SET "
                + assignment
                + ",version=coalesce(version,0)+1,updated_at=clock_timestamp() WHERE user_id=?",
            value,
            id);
    if (changed == 0) throw Person.notFound();
  }
}
