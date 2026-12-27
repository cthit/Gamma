package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.SessionState;
import it.chalmers.gamma.platform.db.Db;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;

@Repository
public class SignInLookup {
  record Login(UserId user, @Nullable String password, boolean locked, long generation) {
    @Override
    public String toString() {
      return "Login[" + this.user + "]";
    }
  }

  private final Db db;

  SignInLookup(Db db) {
    this.db = db;
  }

  Optional<Login> login(String cidOrEmail) {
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

  Optional<SignInMethods> methods(String name) {
    try {
      return methods(UserId.valueOf(name));
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }

  public Optional<SignInMethods> forEmailRecovery(UserId id) {
    return methods(id).filter(SignInMethods::allowsRecoveryByEmail);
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
}
