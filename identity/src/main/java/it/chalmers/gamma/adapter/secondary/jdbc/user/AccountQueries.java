package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.signin.SessionAccounts;
import it.chalmers.gamma.app.user.ProfileVisibility.Access;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountQueries implements SessionAccounts {
  static final String BY_EMAIL = "g_email_identity(email)=g_email_identity(?)";
  private static final String COLUMNS =
      """
      u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.email,u.acceptance_year,u.language,
      u.locked,u.version as user_version,a.avatar_uri as user_avatar,u.sessions_revoked_at,u.session_generation
      """;
  private static final String FROM =
      " g_user u LEFT JOIN g_user_avatar_uri a ON a.user_id=u.user_id ";

  private final JdbcTemplate db;

  public AccountQueries(JdbcTemplate db) {
    this.db = db;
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
      SessionState sessions) {
    public GammaUser authenticatedProfile() {
      return profile(Access.EXTENDED);
    }

    Optional<GammaUser> visibleTo(Access access) {
      return access == Access.HIDDEN ? Optional.empty() : Optional.of(profile(access));
    }

    private GammaUser profile(Access access) {
      boolean extended = access == Access.EXTENDED;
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
        new SessionState(r.getLong("session_generation"), instant(r, "sessions_revoked_at")));
  }

  public Optional<Account> findById(UUID id) {
    return one(db, SELECT + " WHERE u.user_id=?", AccountQueries::read, id);
  }

  @Override
  public Optional<Owner> find(UserId user) {
    return findById(user.value())
        .map(account ->
            new Owner(account.authenticatedProfile(), account.locked(), account.sessions()));
  }

  @Override
  public Optional<Credentials> credentials(String identifier) {
    return credentialsBy("upper(cid)=upper(?)", identifier)
        .or(() -> credentialsBy(BY_EMAIL, identifier));
  }

  private Optional<Credentials> credentialsBy(String condition, String identifier) {
    return one(
        db,
        "SELECT user_id,password,locked,session_generation FROM g_user WHERE " + condition,
        (r, n) ->
            new Credentials(
                new UserId(uuid(r, "user_id")),
                r.getString("password"),
                r.getBoolean("locked"),
                r.getLong("session_generation")),
        identifier);
  }
}
