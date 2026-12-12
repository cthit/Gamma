package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountQueries {
  private final JdbcTemplate db;
  private final ProfileVisibility visibility;

  public AccountQueries(JdbcTemplate db, ProfileVisibility visibility) {
    this.db = db;
    this.visibility = visibility;
  }

  public record Account(
      UUID id,
      String cid,
      String nick,
      String firstName,
      String lastName,
      String email,
      int year,
      Language language,
      boolean locked,
      int version,
      String avatar,
      Instant revokedAt,
      boolean recovery,
      boolean verification) {
    public GammaUser profile(boolean extended) {
      var image = avatar == null ? null : new ImageUri(avatar);
      return new GammaUser(
          new UserId(id),
          new Cid(cid),
          new Nick(nick),
          new FirstName(firstName),
          new LastName(lastName),
          new AcceptanceYear(year),
          language,
          extended ? new UserExtended(new Email(email), version, locked, image) : null,
          extended ? null : ImageUri.userAvatarVersion(image));
    }
  }

  public static final String COLUMNS =
      """
      u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.email,u.acceptance_year,u.language,
      u.locked,u.version as user_version,a.avatar_uri as user_avatar,u.sessions_revoked_at,u.email_recovery,u.email_recovery_requires_verification
      """;
  public static final String FROM =
      " g_user u LEFT JOIN g_user_avatar_uri a ON a.user_id=u.user_id ";
  static final String SELECT = "SELECT " + COLUMNS + " FROM " + FROM;

  private static Account read(ResultSet r, int index) throws SQLException {
    return new Account(
        uuid(r, "user_id"),
        r.getString("cid"),
        r.getString("nick"),
        r.getString("first_name"),
        r.getString("last_name"),
        r.getString("email"),
        r.getInt("acceptance_year"),
        Optional.ofNullable(r.getString("language")).map(Language::valueOf).orElse(null),
        r.getBoolean("locked"),
        r.getInt("user_version"),
        r.getString("user_avatar"),
        instant(r, "sessions_revoked_at"),
        r.getBoolean("email_recovery"),
        r.getBoolean("email_recovery_requires_verification"));
  }

  public Optional<GammaUser> visible(Account account) {
    var id = new UserId(account.id());
    if (!visibility.haveAccessToUser(id, account.locked())) return Optional.empty();
    return Optional.of(account.profile(visibility.accessToExtended(id)));
  }

  public Optional<GammaUser> visible(ResultSet r) throws SQLException {
    return visible(read(r, 0));
  }

  public List<GammaUser> profiles(String suffix, Object... params) {
    return db.query(SELECT + suffix, AccountQueries::read, params).stream()
        .flatMap(account -> visible(account).stream())
        .toList();
  }

  public Optional<Account> findById(UUID id) {
    return one(db, SELECT + " WHERE u.user_id=?", AccountQueries::read, id);
  }

  public Optional<Account> findByCid(String cid) {
    return one(db, SELECT + " WHERE u.cid=?", AccountQueries::read, cid);
  }

  public Optional<Account> findByCidIgnoreCase(String cid) {
    return one(db, SELECT + " WHERE upper(u.cid)=upper(?)", AccountQueries::read, cid);
  }

  public Optional<Account> findByEmailIgnoreCase(String email) {
    return one(db, SELECT + " WHERE upper(u.email)=upper(?)", AccountQueries::read, email);
  }

  public record Credentials(UUID id, String password, boolean locked) {
    @Override
    public String toString() {
      return "Credentials[redacted]";
    }
  }

  public Optional<Credentials> credentials(String identifier) {
    return credentialsBy("upper(cid)=upper(?)", identifier)
        .or(() -> credentialsBy("upper(email)=upper(?)", identifier));
  }

  private Optional<Credentials> credentialsBy(String condition, String identifier) {
    return one(
        db,
        "SELECT user_id,password,locked FROM g_user WHERE " + condition,
        (r, n) ->
            new Credentials(uuid(r, "user_id"), r.getString("password"), r.getBoolean("locked")),
        identifier);
  }
}
