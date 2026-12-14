package it.chalmers.gamma.adapter.secondary.jdbc.signin;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.signin.SignInRequirements;
import it.chalmers.gamma.app.signin.SignInSettings;
import it.chalmers.gamma.app.signin.SignInSetupFacade;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository.UserNotFoundException;
import java.util.ArrayList;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSignInRequirements
    implements SignInRequirements, SignInSettings.Queries, SignInSetupFacade.Profiles {
  private static final String METHODS =
      """
      EXISTS(SELECT 1 FROM g_admin_user a WHERE a.user_id=u.user_id) AS admin,
      u.password IS NOT NULL AS has_password,
      EXISTS(SELECT 1 FROM g_user_totp t WHERE t.user_id=u.user_id) AS has_totp,
      u.email_recovery AND NOT u.email_recovery_requires_verification AS email_recovery
      """;
  private final JdbcTemplate db;

  public JdbcSignInRequirements(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Optional<UserSignInMethods> find(UserId id) {
    return one(
        db,
        "SELECT "
            + METHODS
            + """
              , EXISTS(SELECT 1 FROM g_passkey_holder e
                       WHERE e.name=cast(u.user_id AS varchar)) AS has_passkey,
                u.locked, u.session_generation, u.sessions_revoked_at
            FROM g_user u WHERE u.user_id=?
            """,
        (r, n) ->
            new UserSignInMethods(
                id,
                r.getBoolean("admin"),
                r.getBoolean("has_password"),
                r.getBoolean("has_passkey"),
                r.getBoolean("has_totp"),
                r.getBoolean("email_recovery"),
                r.getBoolean("locked"),
                new SessionState(
                    r.getLong("session_generation"), instant(r, "sessions_revoked_at"))),
        id.value());
  }

  @Override
  public Optional<SignInSetupFacade.Profile> setupProfile(UserId user) {
    return one(
        db,
        "SELECT cid,nick FROM g_user WHERE user_id=? AND NOT locked",
        (row, n) -> new SignInSetupFacade.Profile(row.getString("cid"), row.getString("nick")),
        user.value());
  }

  @Override
  public SignInSettings.Details get(UserId user) {
    return db.query(
        "SELECT "
            + METHODS
            + """
              , u.email_recovery_requires_verification, k.created_at AS key_created,
                c.credential_id, c.label, c.created, c.last_used
            FROM g_user u
            LEFT JOIN g_user_recovery_key k ON k.user_id=u.user_id
            LEFT JOIN user_entities e ON e.name=cast(u.user_id AS varchar)
            LEFT JOIN user_credentials c ON c.user_entity_user_id=e.id
            WHERE u.user_id=?
            ORDER BY c.created NULLS FIRST,c.credential_id
            """,
        row -> {
          if (!row.next()) throw new UserNotFoundException();
          var password = row.getBoolean("has_password");
          var admin = row.getBoolean("admin");
          var totp = row.getBoolean("has_totp");
          var email = row.getBoolean("email_recovery");
          var unverified = row.getBoolean("email_recovery_requires_verification");
          var key = instant(row, "key_created");
          var passkeys = new ArrayList<Passkey>();
          do {
            if (row.getString("credential_id") != null) passkeys.add(JdbcPasskeys.read(row));
          } while (row.next());
          return new SignInSettings.Details(
              password, passkeys, totp, !admin && email, unverified, key, admin);
        },
        user.value());
  }
}
