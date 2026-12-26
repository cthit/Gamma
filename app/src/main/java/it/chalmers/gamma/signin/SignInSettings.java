package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** What someone, or an administrator who looks at them, sees about how they sign in. */
@Service
public class SignInSettings {

  /**
   * As it is shown. The rules for signing in ask {@link SignInMethods} instead.
   *
   * @param emailRecovery never for administrators, who can't recover by email even if it is on
   */
  public record Settings(
      boolean isAdmin,
      boolean hasPassword,
      boolean hasTotp,
      boolean emailRecovery,
      boolean recoveryEmailUnverified,
      @Nullable Instant recoveryKeyCreated,
      List<Passkey> passkeys) {

    public boolean hasRecoveryKey() {
      return this.recoveryKeyCreated != null;
    }

    private static Settings read(Row row) {
      boolean admin = row.is("admin");
      boolean hasPasskey = row.text("credential_id") != null;
      return new Settings(
          admin,
          row.is("has_password"),
          row.is("has_totp"),
          !admin && row.is("email_recovery"),
          row.is("email_recovery_requires_verification"),
          row.time("key_created"),
          hasPasskey ? List.of(Passkey.read(row)) : List.of());
    }

    private Settings withPasskeys(List<Passkey> all) {
      return new Settings(
          this.isAdmin,
          this.hasPassword,
          this.hasTotp,
          this.emailRecovery,
          this.recoveryEmailUnverified,
          this.recoveryKeyCreated,
          all);
    }
  }

  private final Db db;

  SignInSettings(Db db) {
    this.db = db;
  }

  public Settings of(UserId user) {
    var onePerPasskey =
        this.db.list(
            """
            SELECT EXISTS (SELECT 1 FROM g_admin_user a WHERE a.user_id = u.user_id) AS admin,
                   u.password IS NOT NULL AS has_password,
                   EXISTS (SELECT 1 FROM g_user_totp t WHERE t.user_id = u.user_id) AS has_totp,
                   u.email_recovery AND NOT u.email_recovery_requires_verification
                     AS email_recovery,
                   u.email_recovery_requires_verification, k.created_at AS key_created,
                   c.credential_id, c.label, c.created, c.last_used
            FROM g_user u
            LEFT JOIN g_user_recovery_key k ON k.user_id = u.user_id
            LEFT JOIN user_entities e ON e.name = cast(u.user_id AS varchar)
            LEFT JOIN user_credentials c ON c.user_entity_user_id = e.id
            WHERE u.user_id = ?
            ORDER BY c.created NULLS FIRST, c.credential_id
            """,
            Settings::read,
            user);
    if (onePerPasskey.isEmpty()) throw Person.notFound();
    return onePerPasskey
        .getFirst()
        .withPasskeys(onePerPasskey.stream().flatMap(row -> row.passkeys().stream()).toList());
  }
}
